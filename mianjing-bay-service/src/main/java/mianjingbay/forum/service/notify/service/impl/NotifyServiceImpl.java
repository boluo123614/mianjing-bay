package mianjingbay.forum.service.notify.service.impl;

import mianjingbay.forum.api.model.context.ReqInfoContext;
import mianjingbay.forum.api.model.enums.NotifyStatEnum;
import mianjingbay.forum.api.model.enums.NotifyTypeEnum;
import mianjingbay.forum.api.model.vo.PageListVo;
import mianjingbay.forum.api.model.vo.PageParam;
import mianjingbay.forum.api.model.vo.notify.dto.NotifyMsgDTO;
import mianjingbay.forum.core.util.NumUtil;
import mianjingbay.forum.core.ws.WebSocketResponseUtil;
import mianjingbay.forum.service.notify.repository.dao.NotifyMsgDao;
import mianjingbay.forum.service.notify.repository.entity.NotifyMsgDO;
import mianjingbay.forum.service.notify.service.NotifyService;
import mianjingbay.forum.service.user.repository.entity.UserFootDO;
import mianjingbay.forum.service.user.service.UserRelationService;
import org.apache.commons.lang3.StringUtils;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;

import javax.annotation.Resource;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.messaging.simp.stomp.StompCommand;
import mianjingbay.forum.core.util.JsonUtil;
import java.util.stream.Collectors;

/**
 * @author YiHui
 * @date 2022/9/4
 */
@Service
public class NotifyServiceImpl implements NotifyService {
    @Resource
    private NotifyMsgDao notifyMsgDao;

    @Resource
    private UserRelationService userRelationService;

    // 同一次登录可打开多个标签页。按 WebSocket 连接移除，按登录会话去重发送。
    private final Map<Long, Map<String, String>> connections = new ConcurrentHashMap<>();

    @Override
    public int queryUserNotifyMsgCount(Long userId) {
        return notifyMsgDao.countByUserIdAndStat(userId, NotifyStatEnum.UNREAD.getStat());
    }

    /**
     * 查询消息通知列表
     *
     * @return
     */
    @Override
    public PageListVo<NotifyMsgDTO> queryUserNotices(Long userId, NotifyTypeEnum type, PageParam page) {
        List<NotifyMsgDTO> list = notifyMsgDao.listNotifyMsgByUserIdAndType(userId, type, page);
        if (CollectionUtils.isEmpty(list)) {
            return PageListVo.emptyVo();
        }

        // 设置消息为已读状态
        notifyMsgDao.updateNotifyMsgToRead(list);
        // 更新全局总的消息数
        ReqInfoContext.getReqInfo().setMsgNum(queryUserNotifyMsgCount(userId));
        // 更新当前登录用户对粉丝的关注状态
        updateFollowStatus(userId, list);
        return PageListVo.newVo(list, page.getPageSize());
    }

    private void updateFollowStatus(Long userId, List<NotifyMsgDTO> list) {
        List<Long> targetUserIds = list.stream().filter(s -> s.getType() == NotifyTypeEnum.FOLLOW.getType()).map(NotifyMsgDTO::getOperateUserId).collect(Collectors.toList());
        if (targetUserIds.isEmpty()) {
            return;
        }

        // 查询userId已经关注过的用户列表；并将对应的msg设置为true，表示已经关注过了；不需要再关注
        Set<Long> followedUserIds = userRelationService.getFollowedUserId(targetUserIds, userId);
        list.forEach(notify -> {
            if (followedUserIds.contains(notify.getOperateUserId())) {
                notify.setMsg("true");
            } else {
                notify.setMsg("false");
            }
        });
    }

    @Override
    public Map<String, Integer> queryUnreadCounts(long userId) {
        Map<Integer, Integer> map = Collections.emptyMap();
        if (ReqInfoContext.getReqInfo() != null && NumUtil.upZero(ReqInfoContext.getReqInfo().getMsgNum())) {
            map = notifyMsgDao.groupCountByUserIdAndStat(userId, NotifyStatEnum.UNREAD.getStat());
        }
        // 指定先后顺序
        Map<String, Integer> ans = new LinkedHashMap<>();
        initCnt(NotifyTypeEnum.COMMENT, map, ans);
        initCnt(NotifyTypeEnum.REPLY, map, ans);
        initCnt(NotifyTypeEnum.PRAISE, map, ans);
        initCnt(NotifyTypeEnum.COLLECT, map, ans);
        initCnt(NotifyTypeEnum.FOLLOW, map, ans);
        initCnt(NotifyTypeEnum.SYSTEM, map, ans);
        return ans;
    }

    private void initCnt(NotifyTypeEnum type, Map<Integer, Integer> map, Map<String, Integer> result) {
        result.put(type.name().toLowerCase(), map.getOrDefault(type.getType(), 0));
    }

    @Override
    public void saveArticleNotify(UserFootDO foot, NotifyTypeEnum notifyTypeEnum) {
        NotifyMsgDO msg = new NotifyMsgDO().setRelatedId(foot.getDocumentId())
                .setNotifyUserId(foot.getDocumentUserId())
                .setOperateUserId(foot.getUserId())
                .setType(notifyTypeEnum.getType() )
                .setState(NotifyStatEnum.UNREAD.getStat())
                .setMsg("");
        NotifyMsgDO record = notifyMsgDao.getByUserIdRelatedIdAndType(msg);
        if (record == null) {
            // 若之前已经有对应的通知，则不重复记录；因为一个用户对一篇文章，可以重复的点赞、取消点赞，但是最终我们只通知一次
            notifyMsgDao.save(msg);
        }
    }

    // -------------------------------------------- 下面是与用户的websocket长连接维护相关实现 -------------------------

    @Override
    public void notifyToUser(Long userId, String msg) {
        Map<String, String> tabs = connections.get(userId);
        if (tabs == null) return;
        for (String session : new HashSet<>(tabs.values())) {
            WebSocketResponseUtil.sendMsgToUser(session, NOTIFY_TOPIC, msg);
        }
    }

    @Override
    public void notifyToUser(Long userId, NotifyTypeEnum type, String msg) {
        Map<String, String> body = new LinkedHashMap<>();
        body.put("type", type.name().toLowerCase(Locale.ROOT));
        body.put("message", msg);
        notifyToUser(userId, JsonUtil.toStr(body));
    }

    @Override
    public void notifyChannelMaintain(StompHeaderAccessor accessor) {
        if (!(accessor.getUser() instanceof ReqInfoContext.ReqInfo)) return;
        ReqInfoContext.ReqInfo user = (ReqInfoContext.ReqInfo) accessor.getUser();
        String connection = accessor.getSessionId();
        if (user.getUserId() == null || StringUtils.isAnyBlank(connection, user.getSession())) return;
        if (accessor.getCommand() == StompCommand.SUBSCRIBE) {
            connections.compute(user.getUserId(), (id, tabs) -> {
                if (tabs == null) tabs = new ConcurrentHashMap<>();
                tabs.put(connection, user.getSession());
                return tabs;
            });
        } else if (accessor.getCommand() == StompCommand.DISCONNECT) {
            connections.computeIfPresent(user.getUserId(), (id, tabs) -> {
                tabs.remove(connection);
                return tabs.isEmpty() ? null : tabs;
            });
        }
    }
}
