package mianjingbay.forum.service.config.property;

import mianjingbay.forum.api.model.vo.config.NavbarConfigDTO;
import mianjingbay.forum.api.model.vo.config.NavbarItemDTO;
import mianjingbay.forum.core.util.JsonUtil;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.Collections;

/**
 * 顶部导航动态配置。
 *
 * <p>管理员未保存配置时，仅显示站内聊天入口。</p>
 */
@Data
@Slf4j
@Component
@ConfigurationProperties(prefix = "view.site")
public class NavbarConfigProperties {
    private String navbarItemsConfig;
    private String paiChatName;

    public NavbarConfigDTO resolve() {
        if (StringUtils.isNotBlank(navbarItemsConfig)) {
            try {
                NavbarConfigDTO config = JsonUtil.toObj(navbarItemsConfig, NavbarConfigDTO.class);
                if (config != null && config.getItems() != null) {
                    return config;
                }
            } catch (RuntimeException e) {
                log.error("顶部导航配置无法解析，使用安全默认值: {}", e.getMessage());
            }
        }
        return defaultConfig();
    }

    private NavbarConfigDTO defaultConfig() {
        NavbarConfigDTO config = new NavbarConfigDTO();
        NavbarItemDTO chat = new NavbarItemDTO();
        chat.setId("pai-chat");
        chat.setName(StringUtils.defaultIfBlank(paiChatName, "AI 聊天"));
        chat.setUrl("/chat");
        chat.setEnabled(true);
        chat.setOpenInNewWindow(false);
        config.setItems(Collections.singletonList(chat));
        return config;
    }
}
