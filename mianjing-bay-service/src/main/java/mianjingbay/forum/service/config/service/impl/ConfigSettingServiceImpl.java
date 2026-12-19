package mianjingbay.forum.service.config.service.impl;

import mianjingbay.forum.api.model.enums.YesOrNoEnum;
import mianjingbay.forum.api.model.vo.PageParam;
import mianjingbay.forum.api.model.vo.PageVo;
import mianjingbay.forum.api.model.vo.banner.ConfigReq;
import mianjingbay.forum.api.model.vo.banner.SearchConfigReq;
import mianjingbay.forum.api.model.vo.banner.dto.ConfigDTO;
import mianjingbay.forum.core.util.NumUtil;
import mianjingbay.forum.service.config.converter.ConfigStructMapper;
import mianjingbay.forum.service.config.repository.dao.ConfigDao;
import mianjingbay.forum.service.config.repository.entity.ConfigDO;
import mianjingbay.forum.service.config.repository.params.SearchConfigParams;
import mianjingbay.forum.service.config.service.ConfigSettingService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.annotation.CacheConfig;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * Banner后台接口
 *
 * @author louzai
 * @date 2022-07-24
 */
@Service
@CacheConfig(cacheNames = {"article", "column"})
public class ConfigSettingServiceImpl implements ConfigSettingService {

    @Autowired
    private ConfigDao configDao;

    @Override
    @CacheEvict(allEntries = true)
    public void saveConfig(ConfigReq configReq) {
        ConfigDO configDO = ConfigStructMapper.INSTANCE.toDO(configReq);
        if (NumUtil.nullOrZero(configReq.getConfigId())) {
            configDao.save(configDO);
        } else {
            configDO.setId(configReq.getConfigId());
            configDao.updateById(configDO);
        }
    }

    @Override
    @CacheEvict(allEntries = true)
    public void deleteConfig(Integer configId) {
        ConfigDO configDO = configDao.getById(configId);
        if (configDO != null){
            configDO.setDeleted(YesOrNoEnum.YES.getCode());
            configDao.updateById(configDO);
        }
    }

    @Override
    @CacheEvict(allEntries = true)
    public void operateConfig(Integer configId, Integer pushStatus) {
        ConfigDO configDO = configDao.getById(configId);
        if (configDO != null){
            configDO.setStatus(pushStatus);
            configDao.updateById(configDO);
        }
    }

    @Override
    public PageVo<ConfigDTO> getConfigList(SearchConfigReq req) {
        // 转换
        SearchConfigParams params = ConfigStructMapper.INSTANCE.toSearchParams(req);
        // 查询
        List<ConfigDTO> configDTOS = configDao.listBanner(params);
        Long totalCount = configDao.countConfig(params);
        return PageVo.build(configDTOS, params.getPageSize(), params.getPageNum(), totalCount);
    }

    @Override
    public PageVo<ConfigDTO> getNoticeList(PageParam pageParam) {
        List<ConfigDTO> configDTOS = configDao.listNotice(pageParam);
        Integer totalCount = configDao.countNotice();
        return PageVo.build(configDTOS, pageParam.getPageSize(), pageParam.getPageNum(), totalCount);
    }
}
