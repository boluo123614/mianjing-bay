package mianjingbay.forum.web.front.login.wx.helper;

import mianjingbay.forum.api.model.exception.ForumException;
import mianjingbay.forum.api.model.vo.user.wx.WxTxtMsgResVo;
import mianjingbay.forum.core.config.AliVodProperties;
import mianjingbay.forum.core.config.CommunityFeatures;
import mianjingbay.forum.service.chatai.service.ChatgptService;
import mianjingbay.forum.service.config.service.WxMenuService;
import mianjingbay.forum.service.user.service.LoginService;
import mianjingbay.forum.service.video.service.impl.AliVodServiceImpl;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CommunityFeaturesTest {
    @Test
    void defaultOffAndUploadRequiresBothSwitches() {
        MockEnvironment env = new MockEnvironment();
        AliVodProperties vod = new AliVodProperties();
        CommunityFeatures disabled = new CommunityFeatures(env, vod);
        assertFalse(disabled.isAiEnabled());
        assertFalse(disabled.isVodUploadEnabled());
        env.setProperty(CommunityFeatures.AI, "true");
        env.setProperty(CommunityFeatures.UPLOAD, "true");
        assertFalse(disabled.isAiEnabled());
        assertFalse(new CommunityFeatures(env, vod).isVodUploadEnabled());
        vod.setEnabled(true);
        CommunityFeatures enabled = new CommunityFeatures(env, vod);
        assertTrue(enabled.isAiEnabled());
        assertTrue(enabled.isVodUploadEnabled());
    }

    @Test
    void playbackConfigurationAloneNeverEnablesUploadOrRefresh() {
        AliVodProperties vod = new AliVodProperties();
        vod.setEnabled(true);
        AliVodServiceImpl service = new AliVodServiceImpl();
        ReflectionTestUtils.setField(service, "features", new CommunityFeatures(new MockEnvironment(), vod));
        ReflectionTestUtils.setField(service, "properties", vod);
        assertThrows(ForumException.class, () -> service.createUploadAuth("fixture.mp4", "test"));
        assertThrows(ForumException.class, () -> service.refreshUploadAuth("fixture"));
    }

    @Test
    void disabledAiLeavesWechatLoginAndFallbackIntact() {
        WxAckHelper helper = new WxAckHelper();
        ChatgptService chat = mock(ChatgptService.class);
        LoginService login = mock(LoginService.class);
        WxLoginHelper qr = mock(WxLoginHelper.class);
        WxMenuService menu = mock(WxMenuService.class);
        when(menu.getMessageFallbackStrategy()).thenReturn("ai_reply");
        when(menu.getAiEnable()).thenReturn(true);
        ReflectionTestUtils.setField(helper, "features", new CommunityFeatures(new MockEnvironment(), new AliVodProperties()));
        ReflectionTestUtils.setField(helper, "chatgptService", chat);
        ReflectionTestUtils.setField(helper, "wxMenuService", menu);
        ReflectionTestUtils.setField(helper, "sessionService", login);
        ReflectionTestUtils.setField(helper, "qrLoginHelper", qr);
        WxTxtMsgResVo reply = (WxTxtMsgResVo) helper.buildResponseBody("text", "", "admin", "fixture").getResponse();
        assertTrue(reply.getContent().contains("面经湾"));
        helper.buildResponseBody("text", "", "732", "fixture");
        verify(login).autoRegisterWxUserInfo("fixture");
        verify(qr).login("732");
        verifyNoInteractions(chat);
    }
}
