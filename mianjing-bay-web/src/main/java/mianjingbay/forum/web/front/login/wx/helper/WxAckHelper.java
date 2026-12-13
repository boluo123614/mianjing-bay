package mianjingbay.forum.web.front.login.wx.helper;

import mianjingbay.forum.core.config.CommunityFeatures;
import mianjingbay.forum.api.model.vo.user.wx.BaseWxMsgResVo;
import mianjingbay.forum.api.model.vo.user.wx.WxImgTxtItemVo;
import mianjingbay.forum.api.model.vo.user.wx.WxImgTxtMsgResVo;
import mianjingbay.forum.api.model.vo.user.wx.WxTxtMsgResVo;
import mianjingbay.forum.api.model.vo.wx.menu.WxMenuPreviewAiReq;
import mianjingbay.forum.api.model.vo.wx.menu.WxMenuReplyArticleDTO;
import mianjingbay.forum.api.model.vo.wx.menu.WxMenuReplyDTO;
import mianjingbay.forum.api.model.context.ReqInfoContext;
import mianjingbay.forum.core.async.AsyncUtil;
import mianjingbay.forum.core.util.CodeGenerateUtil;
import mianjingbay.forum.service.chatai.service.ChatgptService;
import mianjingbay.forum.service.config.service.WxMenuService;
import mianjingbay.forum.service.user.service.LoginService;
import mianjingbay.forum.service.user.service.audit.UserShareRiskControlService;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * @author YiHui
 * @date 2022/9/5
 */
@Slf4j
@Component
public class WxAckHelper {
    @Autowired
    private CommunityFeatures features;

    @Autowired
    private LoginService sessionService;
    @Autowired
    private WxLoginHelper qrLoginHelper;
    @Autowired
    private UserShareRiskControlService userShareRiskControlService;

    @Autowired
    private ChatgptService chatgptService;

    @Autowired
    private WxMenuService wxMenuService;
    @Autowired
    private WxAsyncReplyHelper wxAsyncReplyHelper;

    /**
     * 返回自动响应的文本
     *
     * @return
     */
    public WxAckResult buildResponseBody(String eventType, String eventKey, String content, String fromUser) {
        String textRes = null;
        if (("subscribe".equalsIgnoreCase(eventType) || "scan".equalsIgnoreCase(eventType))
                && !CodeGenerateUtil.isVerifyCode(content)) {
            BaseWxMsgResVo configuredReply = buildConfiguredReply(wxMenuService.getSubscribeReply());
            if (configuredReply != null) {
                return WxAckResult.reply(configuredReply);
            }
            textRes = "欢迎关注面经湾。请按网站登录提示完成验证。";
        }

        BaseWxMsgResVo configuredRuleReply = buildConfiguredReply(wxMenuService.matchKeywordReply(eventType, eventKey, content));
        if (configuredRuleReply != null) {
            return WxAckResult.reply(configuredRuleReply);
        }

        // 下面是关键词回复
        if (features.isAiEnabled() && chatgptService.inChat(fromUser, content)) {
            try {
                textRes = chatgptService.chat(fromUser, content);
            } catch (Exception e) {
                log.warn("微信 AI 回复失败，类型 {}", e.getClass().getSimpleName());
                textRes = "暂时无法回复，请稍后再试。";
            }
        } else if (CodeGenerateUtil.isVerifyCode(content)) {
            sessionService.autoRegisterWxUserInfo(fromUser);
            if (qrLoginHelper.login(content)) {
                textRes = "登录成功，欢迎来到面经湾！";
                String riskTip = userShareRiskControlService.getHighRiskLoginTip(ReqInfoContext.getReqInfo().getUserId());
                if (StringUtils.isNotBlank(riskTip)) {
                    textRes += "\n\n风险提醒：" + riskTip;
                }
            } else {
                textRes = "验证码过期了，刷新登录页面重试一下吧";
            }
        } else {
            WxAckResult aiReply = buildAiFallbackReply(content, fromUser);
            if (aiReply != null) {
                return aiReply;
            }
            BaseWxMsgResVo configuredReply = buildFallbackReply();
            if (configuredReply != null) {
                return WxAckResult.reply(configuredReply);
            }
            if (textRes == null) {
                textRes = "请在面经湾查看面经、分享经验或参与讨论。";
            }
        }

        WxTxtMsgResVo vo = new WxTxtMsgResVo();
        vo.setContent(textRes);
        return WxAckResult.reply(vo);
    }

    private BaseWxMsgResVo buildFallbackReply() {
        String strategy = StringUtils.defaultIfBlank(wxMenuService.getMessageFallbackStrategy(), "fixed_reply");
        if ("fixed_reply".equalsIgnoreCase(strategy)) {
            return buildConfiguredReply(wxMenuService.getDefaultReply());
        }
        return null;
    }

    private WxAckResult buildAiFallbackReply(String content, String fromUser) {
        if (!features.isAiEnabled()) {
            return null;
        }
        String strategy = StringUtils.defaultIfBlank(wxMenuService.getMessageFallbackStrategy(), "fixed_reply");
        if (!"ai_reply".equalsIgnoreCase(strategy) || !Boolean.TRUE.equals(wxMenuService.getAiEnable())) {
            return null;
        }

        WxMenuPreviewAiReq req = new WxMenuPreviewAiReq();
        req.setContent(content);
        req.setAiEnable(Boolean.TRUE);
        req.setAiPrompt(wxMenuService.getAiPrompt());
        req.setAiProvider(wxMenuService.getAiProvider());

        try {
            // 被动回复只做快速确认，真正的AI结果通过客服消息异步补发给用户。
            AsyncUtil.callWithTimeLimit(300, TimeUnit.MILLISECONDS, () -> {
                wxAsyncReplyHelper.sendAiReply(fromUser, req);
                return Boolean.TRUE;
            });
            return WxAckResult.ackOnly();
        } catch (Exception e) {
            log.warn("触发微信 AI 异步回复失败，类型 {}", e.getClass().getSimpleName());
            return null;
        }
    }

    private BaseWxMsgResVo buildConfiguredReply(WxMenuReplyDTO reply) {
        if (reply == null || StringUtils.isBlank(reply.getReplyType())) {
            return null;
        }

        if ("text".equalsIgnoreCase(reply.getReplyType())) {
            if (StringUtils.isBlank(reply.getContent())) {
                return null;
            }
            WxTxtMsgResVo vo = new WxTxtMsgResVo();
            vo.setContent(reply.getContent());
            return vo;
        }

        if ("news".equalsIgnoreCase(reply.getReplyType()) && reply.getArticles() != null && !reply.getArticles().isEmpty()) {
            WxImgTxtMsgResVo vo = new WxImgTxtMsgResVo();
            List<WxImgTxtItemVo> articles = reply.getArticles().stream()
                    .filter(item -> item != null && StringUtils.isNotBlank(item.getTitle()))
                    .map(this::toImgTxtItem)
                    .collect(Collectors.toList());
            if (articles.isEmpty()) {
                return null;
            }
            vo.setArticles(articles);
            vo.setArticleCount(articles.size());
            return vo;
        }

        return null;
    }

    private WxImgTxtItemVo toImgTxtItem(WxMenuReplyArticleDTO article) {
        WxImgTxtItemVo item = new WxImgTxtItemVo();
        item.setTitle(article.getTitle());
        item.setDescription(article.getDescription());
        item.setPicUrl(article.getPicUrl());
        item.setUrl(article.getUrl());
        return item;
    }

    @Data
    @AllArgsConstructor
    public static class WxAckResult {
        private BaseWxMsgResVo response;
        private boolean ackOnly;

        public static WxAckResult reply(BaseWxMsgResVo response) {
            return new WxAckResult(response, false);
        }

        public static WxAckResult ackOnly() {
            return new WxAckResult(null, true);
        }
    }
}
