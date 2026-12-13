package mianjingbay.forum.service.config.service.impl;

import mianjingbay.forum.core.config.CommunityFeatures;
import mianjingbay.forum.core.config.AliVodProperties;
import org.springframework.mock.env.MockEnvironment;
import org.junit.jupiter.api.BeforeEach;
import mianjingbay.forum.api.model.exception.ForumException;
import mianjingbay.forum.api.model.vo.config.NavbarConfigDTO;
import mianjingbay.forum.api.model.vo.config.NavbarItemDTO;
import mianjingbay.forum.core.util.JsonUtil;
import mianjingbay.forum.service.config.property.NavbarConfigProperties;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

class NavbarConfigServiceImplTest {
    private final NavbarConfigServiceImpl service = new NavbarConfigServiceImpl();

    @BeforeEach
    void enableChatForExistingConfigTests() {
        ReflectionTestUtils.setField(service, "features", new CommunityFeatures(
                new MockEnvironment().withProperty(CommunityFeatures.AI, "true"), new AliVodProperties()));
    }

    @Test
    void hidesDisabledChatWithoutOverwritingSettings() {
        ReflectionTestUtils.setField(service, "features",
                new CommunityFeatures(new MockEnvironment(), new AliVodProperties()));
        ReflectionTestUtils.setField(service, "properties", new NavbarConfigProperties());
        assertThat(service.getEnabledItems()).isEmpty();
        assertThat(service.getConfig().getItems()).extracting("url").containsExactly("/chat");
    }

    @Test
    void shouldNormalizeFlagsAndKeepConfiguredOrder() {
        NavbarConfigDTO request = new NavbarConfigDTO();
        request.setItems(Arrays.asList(
                item("one", " 派聪明 ", " https://smart.paicoding.com/ ", null, true),
                item("two", "派简历", "https://resume.paicoding.com/", false, null)
        ));

        NavbarConfigDTO normalized = service.normalizeAndValidate(request);

        assertThat(normalized.getItems()).extracting("name").containsExactly("派聪明", "派简历");
        assertThat(normalized.getItems().get(0).getEnabled()).isTrue();
        assertThat(normalized.getItems().get(1).getEnabled()).isFalse();
        assertThat(normalized.getItems().get(1).getOpenInNewWindow()).isFalse();
        assertThat(JsonUtil.toStr(normalized)).doesNotContain("activeDomain");
    }

    @Test
    void shouldRejectUnsafeAndFixedUrls() {
        assertThrows(ForumException.class, () -> normalize(item("one", "脚本", "javascript:alert(1)", true, false)));
        assertThrows(ForumException.class, () -> normalize(item("one", "重复教程", "/column", true, false)));
    }

    @Test
    void shouldRejectDuplicateNames() {
        NavbarConfigDTO request = new NavbarConfigDTO();
        request.setItems(Arrays.asList(
                item("one", "派简历", "https://resume.paicoding.com/", true, true),
                item("two", "派简历", "https://resume.example.com/", true, true)
        ));

        assertThrows(ForumException.class, () -> service.normalizeAndValidate(request));
    }

    @Test
    void shouldOnlyRenderSiteChatWhenNavbarConfigIsMissingOrInvalid() {
        NavbarConfigProperties properties = new NavbarConfigProperties();
        ReflectionTestUtils.setField(service, "properties", properties);

        assertThat(service.getEnabledItems()).extracting("url").containsExactly("/chat");
        properties.setNavbarItemsConfig("invalid");
        assertThat(service.getEnabledItems()).extracting("url").containsExactly("/chat");
        properties.setNavbarItemsConfig("{\"items\":[]}");
        assertThat(service.getEnabledItems()).isEmpty();
    }

    @Test
    void shouldSkipStoredUpstreamPromotionsAndKeepCustomLinks() {
        NavbarConfigDTO stored = new NavbarConfigDTO();
        stored.setItems(Arrays.asList(
                item("one", "旧推广", "https://SMART.PAICODING.COM/", true, true),
                item("two", "旧简历", "https://resume.paicoding.com/", true, true),
                item("three", "站内聊天", "/chat", true, false),
                item("four", "自定义", "https://example.com/resources", true, true)
        ));
        NavbarConfigProperties properties = new NavbarConfigProperties();
        properties.setNavbarItemsConfig(JsonUtil.toStr(stored));
        ReflectionTestUtils.setField(service, "properties", properties);

        assertThat(service.getEnabledItems()).extracting("url").containsExactly("/chat", "https://example.com/resources");
        assertThat(service.getConfig().getItems()).hasSize(4);
    }

    private NavbarConfigDTO normalize(NavbarItemDTO item) {
        NavbarConfigDTO request = new NavbarConfigDTO();
        request.setItems(Arrays.asList(item));
        return service.normalizeAndValidate(request);
    }

    private NavbarItemDTO item(String id, String name, String url, Boolean enabled, Boolean newWindow) {
        NavbarItemDTO item = new NavbarItemDTO();
        item.setId(id);
        item.setName(name);
        item.setUrl(url);
        item.setEnabled(enabled);
        item.setOpenInNewWindow(newWindow);
        return item;
    }
}
