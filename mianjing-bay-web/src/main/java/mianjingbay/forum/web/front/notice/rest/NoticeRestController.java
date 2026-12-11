package mianjingbay.forum.web.front.notice.rest;

import mianjingbay.forum.api.model.context.ReqInfoContext;
import mianjingbay.forum.api.model.enums.NotifyTypeEnum;
import mianjingbay.forum.api.model.exception.ExceptionUtil;
import mianjingbay.forum.api.model.vo.NextPageHtmlVo;
import mianjingbay.forum.api.model.vo.PageListVo;
import mianjingbay.forum.api.model.vo.PageParam;
import mianjingbay.forum.api.model.vo.ResVo;
import mianjingbay.forum.api.model.vo.constants.StatusEnum;
import mianjingbay.forum.api.model.vo.notify.dto.NotifyMsgDTO;
import mianjingbay.forum.api.model.vo.user.dto.BaseUserInfoDTO;
import mianjingbay.forum.core.permission.Permission;
import mianjingbay.forum.core.permission.UserRole;
import mianjingbay.forum.core.ws.WebSocketResponseUtil;
import mianjingbay.forum.service.notify.service.NotifyService;
import mianjingbay.forum.web.component.TemplateEngineHelper;
import mianjingbay.forum.web.front.notice.vo.NoticeResVo;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;


/**
 * 消息通知
 *
 * @author louzai
 * @date : 2022/9/4 10:56
 **/
@Permission(role = UserRole.LOGIN)
@RestController
@RequestMapping(path = "notice/api")
public class NoticeRestController {
    @Autowired
    private TemplateEngineHelper templateEngineHelper;

    private NotifyService notifyService;

    public NoticeRestController(NotifyService notifyService) {
        this.notifyService = notifyService;
    }

    private PageListVo<NotifyMsgDTO> listItems(String type, Long page, Long pageSize) {
        NotifyTypeEnum typeEnum = NotifyTypeEnum.typeOf(type);
        if (typeEnum == null) {
            throw ExceptionUtil.of(StatusEnum.ILLEGAL_ARGUMENTS_MIXED, "type" + type + "非法");
        }
        if (pageSize == null) {
            pageSize = PageParam.DEFAULT_PAGE_SIZE;
        }
        return notifyService.queryUserNotices(ReqInfoContext.getReqInfo().getUserId(),
                typeEnum, PageParam.newPageInstance(page, pageSize));

    }

    /**
     * 消息通知列表，用于前后端分离的场景
     *
     * @param type     @link NotifyTypeEnum
     * @param page
     * @param pageSize
     * @return
     */
    @RequestMapping(path = "list")
    public ResVo<PageListVo<NotifyMsgDTO>> list(@RequestParam(name = "type") String type,
                                                @RequestParam("page") Long page,
                                                @RequestParam(name = "pageSize", required = false) Long pageSize) {
        return ResVo.ok(listItems(type, page, pageSize));
    }

    /**
     * 返回渲染好的分页信息
     *
     * @param type
     * @param page
     * @param pageSize
     * @return
     */
    @RequestMapping(path = "items")
    public ResVo<NextPageHtmlVo> listForView(@RequestParam(name = "type") String type,
                                             @RequestParam("page") Long page,
                                             @RequestParam(name = "pageSize", required = false) Long pageSize) {
        type = type.toLowerCase().trim();
        PageListVo<NotifyMsgDTO> list = listItems(type, page, pageSize);
        NoticeResVo vo = new NoticeResVo();
        vo.setList(list);
        vo.setSelectType(type);
        String html = templateEngineHelper.render("views/notice/tab/notify-" + type, vo);
        return ResVo.ok(new NextPageHtmlVo(html, list.getHasMore()));
    }


    /**
     * 消息通知的检测
     *
     * @param content 发送的内容
     */
    @MessageMapping("/msg/health")
    public void health(String content, SimpMessageHeaderAccessor headerAccessor) {
        ReqInfoContext.ReqInfo user = (ReqInfoContext.ReqInfo) headerAccessor.getUser();
        if (user != null) {
            String response = "ping".equalsIgnoreCase(content) ? "pong" : content;
            notifyService.notifyToUser(user.getUserId(), response);
        }
    }

    /**
     * 给自己发送通知消息 -- 用于测试消息通知
     *
     * @param content
     * @return
     */
    @RequestMapping(path = "notifyToSelf")
    public ResVo<Boolean> notifyToSelf(String content) {
        notifyService.notifyToUser(ReqInfoContext.getReqInfo().getUserId(), content);
        return ResVo.ok(true);
    }

    /**
     * 发送广播消息
     *
     * @param content
     * @return
     */
    @RequestMapping(path = "notifyToAll")
    public ResVo<Boolean> notifyToAll(String content) {
        BaseUserInfoDTO user = ReqInfoContext.getReqInfo().getUser();
        WebSocketResponseUtil.broadcastMsg(NotifyService.NOTIFY_TOPIC, String.format("【%s】发送了一条广播消息: %s", user.getUserName(), content));
        return ResVo.ok(true);
    }
}
