package mianjingbay.forum.service.user.service.user;

import mianjingbay.forum.api.model.context.ReqInfoContext;
import mianjingbay.forum.api.model.enums.user.LoginTypeEnum;
import mianjingbay.forum.api.model.enums.user.UserAIStatEnum;
import mianjingbay.forum.api.model.exception.ExceptionUtil;
import mianjingbay.forum.api.model.vo.constants.StatusEnum;
import mianjingbay.forum.api.model.vo.user.UserPwdLoginReq;
import mianjingbay.forum.api.model.vo.user.UserSaveReq;
import mianjingbay.forum.api.model.vo.user.UserZsxqLoginReq;
import mianjingbay.forum.core.util.StarNumberUtil;
import mianjingbay.forum.service.image.service.ImageService;
import mianjingbay.forum.service.user.repository.dao.UserAiDao;
import mianjingbay.forum.service.user.repository.dao.UserDao;
import mianjingbay.forum.service.user.repository.entity.UserAiDO;
import mianjingbay.forum.service.user.repository.entity.UserDO;
import mianjingbay.forum.service.user.service.LoginService;
import mianjingbay.forum.service.user.service.LoginAuditService;
import mianjingbay.forum.service.user.service.RegisterService;
import mianjingbay.forum.service.user.service.UserAiService;
import mianjingbay.forum.service.user.service.UserService;
import mianjingbay.forum.service.user.service.audit.UserShareRiskControlService;
import mianjingbay.forum.service.user.service.help.StarNumberHelper;
import mianjingbay.forum.service.user.service.help.UserPwdEncoder;
import mianjingbay.forum.service.user.service.help.UserSessionHelper;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.Date;
import java.util.Objects;

/**
 * 基于验证码、用户名密码的登录方式
 *
 * @author YiHui
 * @date 2022/8/15
 */
@Service
@Slf4j
public class LoginServiceImpl implements LoginService {
    @Autowired
    private UserDao userDao;

    @Autowired
    private UserAiDao userAiDao;

    @Autowired
    private UserSessionHelper userSessionHelper;
    @Autowired
    private StarNumberHelper starNumberHelper;

    @Autowired
    private RegisterService registerService;

    @Autowired
    private UserPwdEncoder userPwdEncoder;

    @Autowired
    private UserService userService;

    @Autowired
    private UserAiService userAiService;
    @Autowired
    private ImageService imageService;
    @Autowired
    private LoginAuditService loginAuditService;
    @Autowired
    private UserShareRiskControlService userShareRiskControlService;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long autoRegisterWxUserInfo(String uuid) {
        UserSaveReq req = new UserSaveReq().setLoginType(0).setThirdAccountId(uuid);
        Long userId = registerOrGetUserInfo(req);
        ReqInfoContext.getReqInfo().setUserId(userId);
        return userId;
    }

    /**
     * 没有注册时，先注册一个用户；若已经有，则登录
     *
     * @param req
     */
    private Long registerOrGetUserInfo(UserSaveReq req) {
        UserDO user = userDao.getByThirdAccountId(req.getThirdAccountId());
        if (user == null) {
            return registerService.registerByWechat(req.getThirdAccountId());
        }
        return user.getId();
    }

    @Override
    public void logout(String session) {
        userSessionHelper.logout(session);
    }

    /**
     * 给微信公众号的用户生成一个用于登录的会话
     *
     * @param userId 用户id
     * @return
     */
    @Override
    public String loginByWx(Long userId) {
        return userSessionHelper.genSession(userId, null, LoginTypeEnum.WECHAT.getType());
    }

    @Override
    public String loginByWx(Long userId, UserSessionHelper.SessionDeviceMeta sessionMeta) {
        return userSessionHelper.genSession(userId, null, LoginTypeEnum.WECHAT.getType(), sessionMeta);
    }

    /**
     * 用户名密码方式登录
     *
     * @param username 用户名
     * @param password 密码
     * @return
     */
    @Override
    public String loginByUserPwd(String username, String password) {
        UserDO user = userDao.getUserByUserName(username);
        if (user == null) {
            loginAuditService.recordLoginFail(username, LoginTypeEnum.USER_PWD.getType(), "用户不存在", buildCurrentSessionMeta());
            throw ExceptionUtil.of(StatusEnum.USER_NOT_EXISTS, "userName=" + username);
        }

        if (!verifyPassword(user, password)) {
            UserSessionHelper.SessionDeviceMeta sessionMeta = buildCurrentSessionMeta();
            sessionMeta.setUserId(user.getId());
            loginAuditService.recordLoginFail(username, LoginTypeEnum.USER_PWD.getType(), "密码错误", sessionMeta);
            throw ExceptionUtil.of(StatusEnum.USER_PWD_ERROR);
        }

        Long userId = user.getId();
        // 1. 为了兼容历史数据，对于首次登录成功的用户，初始化ai信息
        userAiService.initOrUpdateAiInfo(new UserPwdLoginReq().setUserId(userId).setUsername(username).setPassword(password));

        // 登录成功，返回对应的session
        ReqInfoContext.getReqInfo().setUserId(userId);
        return userSessionHelper.genSession(userId, username, LoginTypeEnum.USER_PWD.getType());
    }


    /**
     * 注册普通账号，或沿用原有的知识星球注册和绑定流程。
     *
     * @param loginReq 登录信息
     * @return
     */
    @Override
    public String registerByUserPwd(UserPwdLoginReq loginReq) {
        if (StringUtils.isBlank(loginReq.getUsername()) || StringUtils.isBlank(loginReq.getPassword())) {
            throw ExceptionUtil.of(StatusEnum.USER_PWD_ERROR);
        }
        userAiDao.checkInvitationCode(loginReq.getInvitationCode());
        if (StringUtils.isBlank(loginReq.getStarNumber())) {
            return registerOrdinaryUser(loginReq);
        }
        checkStarBinding(loginReq);

        // 2. 判断当前用户是否登录，若已经登录，则直接走绑定流程
        Long userId = ReqInfoContext.getReqInfo().getUserId();
        loginReq.setUserId(userId);
        if (userId != null) {
            // 如果星球编号已经绑定，且已经登录，应该跳转到个人中心页面
            // 2.1 如果用户已经登录，则走绑定用户信息流程
            userService.bindUserInfo(loginReq);
            return ReqInfoContext.getReqInfo().getSession();
        }


        // 3. 尝试使用用户名进行登录，若成功，则依然走绑定流程
        UserDO user = userDao.getUserByUserName(loginReq.getUsername());
        if (user != null) {
            if (!verifyPassword(user, loginReq.getPassword())) {
                // 3.1 用户名已经存在
                throw ExceptionUtil.of(StatusEnum.USER_LOGIN_NAME_REPEAT, loginReq.getUsername());
            }

            // 3.2 用户存在，尝试走绑定流程
            userId = user.getId();
            loginReq.setUserId(userId);
            userAiService.initOrUpdateAiInfo(loginReq);
        } else {
            //4. 走用户注册流程
            userId = registerService.registerByUserNameAndPassword(loginReq);
        }
        ReqInfoContext.getReqInfo().setUserId(userId);
        Integer loginType = loginReq.getLoginType() == null ? LoginTypeEnum.USER_PWD.getType() : loginReq.getLoginType();
        return userSessionHelper.genSession(userId, loginReq.getUsername(), loginType);
    }


    private boolean verifyPassword(UserDO user, String password) {
        String stored = user.getPassword();
        if (userPwdEncoder.disabledDefault(user, password) || !userPwdEncoder.match(password, stored)) {
            return false;
        }
        if (!userPwdEncoder.legacy(stored)) return true;
        if (userDao.upgradePassword(user.getId(), stored, userPwdEncoder.encPwd(password))) return true;
        // 另一个登录线程可能已完成升级，也可能有人刚改过密码。
        UserDO current = userDao.getUserByUserId(user.getId());
        return current != null && Integer.valueOf(0).equals(current.getDeleted())
                && !userPwdEncoder.legacy(current.getPassword()) && userPwdEncoder.match(password, current.getPassword());
    }

    private String registerOrdinaryUser(UserPwdLoginReq request) {
        ReqInfoContext.ReqInfo reqInfo = ReqInfoContext.getReqInfo();
        if (reqInfo.getUserId() != null) {
            throw ExceptionUtil.of(StatusEnum.ILLEGAL_ARGUMENTS_MIXED, "请退出当前账号后再注册");
        }

        String username = request.getUsername();
        if (username.codePointCount(0, username.length()) > 50) {
            throw ExceptionUtil.of(StatusEnum.ILLEGAL_ARGUMENTS_MIXED, "用户名最多 50 个字符");
        }

        // 普通注册只接受凭据和邀请码，第三方身份由对应的登录流程设置。
        UserPwdLoginReq registration = new UserPwdLoginReq()
                .setUsername(username)
                .setPassword(request.getPassword())
                .setInvitationCode(request.getInvitationCode());
        Long userId = registerService.registerByUserNameAndPassword(registration);
        reqInfo.setUserId(userId);
        return userSessionHelper.genSession(userId, username, LoginTypeEnum.USER_PWD.getType());
    }

    private void checkStarBinding(UserPwdLoginReq loginReq) {
        String starNumber = StarNumberUtil.formatStarNumber(loginReq.getStarNumber());
        loginReq.setStarNumber(starNumber);
        if (Boolean.FALSE.equals(starNumberHelper.checkStarNumber(starNumber))) {
            throw ExceptionUtil.of(StatusEnum.USER_STAR_NOT_EXISTS, "星球编号=" + starNumber);
        }
        UserAiDO userAi = userAiDao.getByStarNumber(starNumber);
        if (userAi != null) {
            Long currentUserId = ReqInfoContext.getReqInfo().getUserId();
            
            if (currentUserId != null && userAi.getUserId().equals(currentUserId)) {
                return;
            }
            
            throw ExceptionUtil.of(StatusEnum.USER_STAR_REPEAT, loginReq.getStarNumber());
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public String loginByZsxq(UserZsxqLoginReq req) {
        Long userId;
        // 1 若是全新的用户，则自动进行注册
        UserAiDO aiDO = userAiDao.getByStarNumber(req.getStarNumber());
        if (aiDO == null) {
            UserPwdLoginReq loginReq = new UserPwdLoginReq()
                    // 星球编号
                    .setStarNumber(req.getStarNumber())
                    // 使用知识星球的starNumber作为登录用户名，前缀为zsq_
                    .setUsername("zsxq_" + req.getStarNumber())
                    // 第三方授权不自动开通密码登录。
                    // 使用知识星球的用户作为当前用户
                    .setDisplayName(StringUtils.isBlank(req.getDisplayName()) ? req.getUsername() : req.getDisplayName())
                    // 用户头像
                    .setAvatar(imageService.saveImg(req.getAvatar()))
                    // 过期时间
                    .setStarExpireTime(req.getExpireTime())
                    // 设置登录类型为知识星球登录
                    .setLoginType(LoginTypeEnum.ZSXQ.getType())
                    // 设置thirdAccountId为星球用户ID
                    .setThirdAccountId(String.valueOf(req.getStarUserId()));
            userId = registerService.registerByUserNameAndPassword(loginReq);

            if (System.currentTimeMillis() < req.getExpireTime()) {
                // 对于知识星球授权登录的情况，无需审核，直接成功
                userAiDao.updateUserStarState(userId, UserAIStatEnum.FORMAL.getCode());
            }
        } else {
            userId = aiDO.getUserId();
            // 2 若是已经存在的用户，则尝试更新对应的星球账号信息
            boolean needToUpdate = false;

            // 1. 更新过期时间（如果有变化）
            if (aiDO.getStarExpireTime() == null ||
                    Math.abs(req.getExpireTime() - aiDO.getStarExpireTime().getTime()) > 1000) { // 允许1秒误差
                aiDO.setStarExpireTime(new Date(req.getExpireTime()));
                needToUpdate = true;
            }

            // 2. 根据当前时间判断应该设置的状态
            long currentTime = System.currentTimeMillis();
            int expectedState = currentTime < req.getExpireTime() ?
                    UserAIStatEnum.FORMAL.getCode() :
                    UserAIStatEnum.EXPIRED.getCode(); // 假设有过期状态

            if (!Objects.equals(aiDO.getState(), expectedState)) {
                aiDO.setState(expectedState);
                needToUpdate = true;
            }

            if (needToUpdate) {
                aiDO.setUpdateTime(new Date());
                userAiDao.updateById(aiDO);
            }
        }

        ReqInfoContext.getReqInfo().setUserId(userId);
        // 解禁动作要写另一组表 + Redis 事件，放在事务提交后执行，避免 session 生成失败时把解禁/审计一起回滚导致状态分裂
        scheduleZsxqReleaseAfterCommit(userId);
        UserDO user = userDao.getUserByUserId(userId);
        return userSessionHelper.genSession(userId, user == null ? null : user.getUserName(), LoginTypeEnum.ZSXQ.getType());
    }

    private void scheduleZsxqReleaseAfterCommit(Long userId) {
        if (userId == null) {
            return;
        }
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            userShareRiskControlService.releaseForbiddenByZsxqAuth(userId);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                try {
                    userShareRiskControlService.releaseForbiddenByZsxqAuth(userId);
                } catch (Exception e) {
                    log.warn("releaseForbiddenByZsxqAuth after commit failed, userId={}", userId, e);
                }
            }
        });
    }

    private UserSessionHelper.SessionDeviceMeta buildCurrentSessionMeta() {
        UserSessionHelper.SessionDeviceMeta sessionMeta = new UserSessionHelper.SessionDeviceMeta();
        if (ReqInfoContext.getReqInfo() == null) {
            return sessionMeta;
        }
        sessionMeta.setDeviceId(ReqInfoContext.getReqInfo().getDeviceId());
        sessionMeta.setIp(ReqInfoContext.getReqInfo().getClientIp());
        sessionMeta.setUserAgent(ReqInfoContext.getReqInfo().getUserAgent());
        return sessionMeta;
    }
}
