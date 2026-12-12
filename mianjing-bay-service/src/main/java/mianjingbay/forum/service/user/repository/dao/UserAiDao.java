package mianjingbay.forum.service.user.repository.dao;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.toolkit.StringUtils;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import mianjingbay.forum.api.model.enums.YesOrNoEnum;
import mianjingbay.forum.api.model.enums.user.StarSourceEnum;
import mianjingbay.forum.api.model.enums.user.UserAiStrategyEnum;
import mianjingbay.forum.api.model.exception.ExceptionUtil;
import mianjingbay.forum.api.model.vo.PageParam;
import mianjingbay.forum.api.model.vo.constants.StatusEnum;
import mianjingbay.forum.api.model.vo.user.dto.ZsxqUserInfoDTO;
import mianjingbay.forum.service.user.converter.UserAiConverter;
import mianjingbay.forum.service.user.repository.entity.UserAiDO;
import mianjingbay.forum.service.user.repository.entity.UserDO;
import mianjingbay.forum.service.user.repository.mapper.UserAiMapper;
import mianjingbay.forum.service.user.repository.params.SearchZsxqWhiteParams;
import mianjingbay.forum.service.user.service.help.InviteCodeGenerator;
import mianjingbay.forum.service.user.service.help.InviteRedemptionPolicy;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * @author YiHui
 * @date 2022/9/2
 */
@Repository
public class UserAiDao extends ServiceImpl<UserAiMapper, UserAiDO> {
    private static final String INVITE_CODE_UNIQUE_KEY = "uk_user_ai_invite_code";
    private static final int INVITE_CODE_ATTEMPTS = 5;

    @Resource
    private UserAiMapper userAiMapper;

    @Resource
    private UserDao userDao;

    @Resource
    private InviteCodeGenerator inviteCodeGenerator;

    @Resource
    private InviteRedemptionPolicy inviteRedemptionPolicy;

    /**
     * 根据星球编号反查用户
     *
     * @param starNumber
     * @return
     */
    public UserAiDO getByStarNumber(String starNumber) {
        LambdaQueryWrapper<UserAiDO> queryUserAi = Wrappers.lambdaQuery();

        queryUserAi.eq(UserAiDO::getStarNumber, starNumber)
                .eq(UserAiDO::getDeleted, YesOrNoEnum.NO.getCode())
                .last("limit 1");
        return userAiMapper.selectOne(queryUserAi);
    }

    public UserAiDO getByUserId(Long userId) {
        return userAiMapper.selectOne(activeAccountQuery(userId));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public UserAiDO getByUserIdForUpdate(Long userId) {
        // user_ai 可能尚无记录，以 user 主键行串行化同一账号的首次初始化。
        userDao.lockUserAccount(userId);
        return userAiMapper.selectOne(activeAccountQuery(userId).last("FOR UPDATE"));
    }

    private LambdaQueryWrapper<UserAiDO> activeAccountQuery(Long userId) {
        return Wrappers.<UserAiDO>lambdaQuery()
                .eq(UserAiDO::getUserId, userId)
                .eq(UserAiDO::getDeleted, YesOrNoEnum.NO.getCode());
    }

    public List<UserAiDO> getByUserIds(Collection<Long> userIds) {
        if (userIds == null || userIds.isEmpty()) {
            return Collections.emptyList();
        }
        LambdaQueryWrapper<UserAiDO> queryUserAi = Wrappers.lambdaQuery();
        queryUserAi.in(UserAiDO::getUserId, userIds)
                .eq(UserAiDO::getDeleted, YesOrNoEnum.NO.getCode());
        return userAiMapper.selectList(queryUserAi);
    }

    public List<Long> listUserIdsByStarNumber(String starNumber) {
        if (StringUtils.isBlank(starNumber)) {
            return Collections.emptyList();
        }
        LambdaQueryWrapper<UserAiDO> queryUserAi = Wrappers.lambdaQuery();
        queryUserAi.select(UserAiDO::getUserId)
                .like(UserAiDO::getStarNumber, starNumber)
                .eq(UserAiDO::getDeleted, YesOrNoEnum.NO.getCode());
        return userAiMapper.selectList(queryUserAi).stream()
                .map(UserAiDO::getUserId)
                .collect(Collectors.toList());
    }


    /**
     * 查询用户的ai信息，若不存在，则初始化一个，主要用于存量的账号已存在的场景
     *
     * @param userId
     */
    @Transactional(rollbackFor = Exception.class)
    public UserAiDO getOrInitAiInfo(Long userId) {
        UserAiDO ai = getByUserId(userId);
        if (ai != null) {
            return ai;
        }

        ai = getByUserIdForUpdate(userId);
        if (ai != null) {
            return ai;
        }
        // 当不存在时，初始化一个
        ai = UserAiConverter.initAi(userId);
        saveOrUpdateAiBindInfo(ai);
        return ai;
    }

    public void checkInvitationCode(String code) {
        findRedeemableInviter(code, false);
    }

    private UserAiDO findRedeemableInviter(String code, boolean lock) {
        if (code == null || code.isEmpty()) {
            return null;
        }
        if (!inviteRedemptionPolicy.isEnabled()) {
            throw ExceptionUtil.of(StatusEnum.ILLEGAL_ARGUMENTS_MIXED, "邀请码兑换暂不可用");
        }
        if (!InviteCodeGenerator.hasRandomFormat(code)) {
            throw ExceptionUtil.of(StatusEnum.ILLEGAL_ARGUMENTS_MIXED, "邀请码已失效或格式无效");
        }

        LambdaQueryWrapper<UserAiDO> query = Wrappers.<UserAiDO>lambdaQuery()
                .eq(UserAiDO::getInviteCode, code)
                .eq(UserAiDO::getDeleted, YesOrNoEnum.NO.getCode())
                .exists("SELECT 1 FROM user_ai_invite_issuance AS issued "
                        + "WHERE issued.user_ai_id = user_ai.id "
                        + "AND issued.code_digest = UNHEX(SHA2(user_ai.invite_code, 256))")
                .last(lock, "FOR UPDATE");
        UserAiDO inviter = userAiMapper.selectOne(query);
        // MySQL 的索引排序规则可能忽略大小写，兑换必须与库中的字节完全一致。
        if (inviter == null || !code.equals(inviter.getInviteCode())) {
            throw ExceptionUtil.of(StatusEnum.ILLEGAL_ARGUMENTS_MIXED, "邀请码无效或已失效");
        }
        return inviter;
    }

    @Transactional(rollbackFor = Exception.class)
    public void saveOrUpdateAiBindInfo(UserAiDO ai) {
        saveOrUpdateAiBindInfo(ai, null);
    }

    @Transactional(rollbackFor = Exception.class)
    public void saveOrUpdateAiBindInfo(UserAiDO ai, String inviteCode) {
        // 对已有账号以当前数据库行作为依据，防止过期 ORM 对象覆盖邀请关系和策略。
        UserAiDO current = ai.getId() == null ? null : getByUserIdForUpdate(ai.getUserId());
        if (ai.getId() != null && (current == null || !ai.getId().equals(current.getId()))) {
            throw new IllegalStateException("Active AI account changed before binding");
        }

        UserAiDO inviter = findRedeemableInviter(inviteCode, true);
        long boundInviter = current == null ? 0L : current.getInviterUserId();
        boolean firstBinding = false;
        int strategy = current == null ? ai.getStrategy() : current.getStrategy();
        if (inviter != null) {
            if (Objects.equals(ai.getUserId(), inviter.getUserId())) {
                throw ExceptionUtil.of(StatusEnum.ILLEGAL_ARGUMENTS_MIXED, "不能使用自己的邀请码");
            }
            if (boundInviter != 0 && boundInviter != inviter.getUserId()) {
                throw ExceptionUtil.of(StatusEnum.ILLEGAL_ARGUMENTS_MIXED, "已绑定邀请人，不能更换");
            }
            firstBinding = boundInviter == 0;
            if (firstBinding) {
                boundInviter = inviter.getUserId();
                strategy = UserAiStrategyEnum.INVITE_USER.updateCondition(strategy);
            }
        }

        // 这里有点问题
        // 用户名密码注册的时候，还没有审核通过，所以即使有星球编号，也无法绑定 AI 策略
        // 去掉用户审核通过的判断，如果用户绑定了星球，就直接更新策略，默认为进阶之路
        // 后面获取册数的时候会根据用户的审核状态，计算次数
        if (StringUtils.isNotBlank(ai.getStarNumber())) {
            // 绑定了星球，且审核通过
            if (ai.getStarType() == StarSourceEnum.TECH_PAI.getSource()) {
                strategy = UserAiStrategyEnum.STAR_TECH_PAI.updateCondition(strategy);
            } else {
                strategy = UserAiStrategyEnum.STAR_JAVA_GUIDE.updateCondition(strategy);
            }
        } else {
            // 有星球编号就直接走上面的判断，不走这里公众号的判断了
            // 如果绑定了微信公众号
            UserDO user = userDao.getUserByUserId(ai.getUserId());
            if (StringUtils.isNotBlank(user.getThirdAccountId())) {
                strategy = UserAiStrategyEnum.WECHAT.updateCondition(strategy);
            }
        }

        ai.setStrategy(strategy).setInviterUserId(boundInviter);
        if (current == null) {
            insertWithInviteCode(ai);
        } else {
            LambdaUpdateWrapper<UserAiDO> update = Wrappers.<UserAiDO>lambdaUpdate()
                    .eq(UserAiDO::getId, current.getId())
                    .eq(UserAiDO::getDeleted, YesOrNoEnum.NO.getCode())
                    .eq(firstBinding, UserAiDO::getInviterUserId, 0L)
                    .set(firstBinding, UserAiDO::getInviterUserId, boundInviter)
                    .set(UserAiDO::getStrategy, strategy);
            int changed = userAiMapper.update(ai, update);
            if (firstBinding && changed != 1) {
                throw new IllegalStateException("Invitation binding was not persisted");
            }
        }
        if (firstBinding) {
            int credited = userAiMapper.update(null, Wrappers.<UserAiDO>lambdaUpdate()
                    .eq(UserAiDO::getId, inviter.getId())
                    .eq(UserAiDO::getDeleted, YesOrNoEnum.NO.getCode())
                    .setSql("invite_num = invite_num + 1"));
            if (credited != 1) {
                throw new IllegalStateException("Invitation credit was not persisted");
            }
        }
    }

    private void insertWithInviteCode(UserAiDO ai) {
        for (int attempt = 0; attempt < INVITE_CODE_ATTEMPTS; attempt++) {
            ai.setInviteCode(inviteCodeGenerator.generate());
            try {
                if (userAiMapper.insert(ai) != 1) {
                    throw new IllegalStateException("AI account was not inserted");
                }
            } catch (DuplicateKeyException conflict) {
                String detail = conflict.getMostSpecificCause().getMessage();
                if (detail == null || !detail.contains(INVITE_CODE_UNIQUE_KEY)) {
                    throw conflict;
                }
                continue;
            }
            if (userAiMapper.recordInviteIssuance(ai.getId(), ai.getInviteCode()) != 1) {
                throw new IllegalStateException("Invitation issuance was not persisted");
            }
            return;
        }
        throw new IllegalStateException("Could not allocate a unique invitation code");
    }

    public void resetMembershipKeepingInvitations(UserAiDO ai) {
        userAiMapper.update(ai, Wrappers.<UserAiDO>lambdaUpdate()
                .eq(UserAiDO::getId, ai.getId())
                .setSql("strategy = strategy & " + UserAiStrategyEnum.INVITE_USER.getCondition()));
    }

    public List<ZsxqUserInfoDTO> listZsxqUsersByParams(SearchZsxqWhiteParams params) {
        return userAiMapper.listZsxqUsersByParams(params,
                PageParam.newPageInstance(params.getPageNum(), params.getPageSize()));
    }

    public Long countZsxqUserByParams(SearchZsxqWhiteParams params) {
        return userAiMapper.countZsxqUsersByParams(params);
    }

    public void batchUpdateState(List<Long> ids, Integer code) {
        LambdaUpdateWrapper<UserAiDO> updateWrapper = new LambdaUpdateWrapper<>();
        updateWrapper.in(UserAiDO::getId, ids).set(UserAiDO::getState, code);
        userAiMapper.update(null, updateWrapper);
    }

    /**
     * 更新用户的星球状态
     * @param userId 用户id
     * @param code 状态码
     */
    public void updateUserStarState(Long userId, Integer code) {
        LambdaUpdateWrapper<UserAiDO> updateWrapper = new LambdaUpdateWrapper<>();
        updateWrapper.eq(UserAiDO::getUserId, userId).set(UserAiDO::getState, code);
        userAiMapper.update(null, updateWrapper);
    }
}
