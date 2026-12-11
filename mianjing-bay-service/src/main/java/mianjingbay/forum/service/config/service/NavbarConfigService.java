package mianjingbay.forum.service.config.service;

import mianjingbay.forum.api.model.vo.config.NavbarConfigDTO;
import mianjingbay.forum.api.model.vo.config.NavbarItemDTO;

import java.util.List;

public interface NavbarConfigService {
    NavbarConfigDTO getConfig();

    List<NavbarItemDTO> getEnabledItems();

    void save(NavbarConfigDTO config);
}
