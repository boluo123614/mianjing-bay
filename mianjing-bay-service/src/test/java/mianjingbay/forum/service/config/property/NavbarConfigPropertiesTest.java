package mianjingbay.forum.service.config.property;

import mianjingbay.forum.api.model.vo.config.NavbarConfigDTO;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class NavbarConfigPropertiesTest {
    @Test
    void shouldKeepConfiguredNameForSiteChat() {
        NavbarConfigProperties properties = new NavbarConfigProperties();
        properties.setPaiChatName("本站问答");

        NavbarConfigDTO config = properties.resolve();

        assertThat(config.getItems()).extracting("name").containsExactly("本站问答");
        assertThat(config.getItems()).extracting("url").containsExactly("/chat");
    }

    @Test
    void shouldReadStoredAdminConfiguration() {
        NavbarConfigProperties properties = new NavbarConfigProperties();
        properties.setNavbarItemsConfig("{\"items\":[{\"id\":\"docs\",\"name\":\"文档\",\"url\":\"/docs\",\"enabled\":true,\"openInNewWindow\":false}]}");

        NavbarConfigDTO config = properties.resolve();

        assertThat(config.getItems()).hasSize(1);
        assertThat(config.getItems().get(0).getName()).isEqualTo("文档");
    }

    @Test
    void shouldFallBackSafelyWhenStoredJsonIsBroken() {
        NavbarConfigProperties properties = new NavbarConfigProperties();
        properties.setNavbarItemsConfig("not-json");

        assertThat(properties.resolve().getItems()).extracting("name")
                .containsExactly("AI 聊天");
    }
}
