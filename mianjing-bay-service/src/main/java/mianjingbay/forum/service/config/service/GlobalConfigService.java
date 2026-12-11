package mianjingbay.forum.service.config.service;

import mianjingbay.forum.api.model.vo.PageVo;
import mianjingbay.forum.api.model.vo.config.GlobalConfigReq;
import mianjingbay.forum.api.model.vo.config.SearchGlobalConfigReq;
import mianjingbay.forum.api.model.vo.config.dto.GlobalConfigDTO;

/**
 * 微信搜索「沉默王二」，回复 Java
 *
 * @author 沉默王二
 * @date 6/30/23
 */
public interface GlobalConfigService {
    PageVo<GlobalConfigDTO> getList(SearchGlobalConfigReq req);

    void save(GlobalConfigReq req);

    void delete(Long id);

    /**
     * 添加敏感词白名单
     *
     * @param word
     */
    void addSensitiveWhiteWord(String word);
}
