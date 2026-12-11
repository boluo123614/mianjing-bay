package mianjingbay.forum.service.article.service;

import mianjingbay.forum.api.model.vo.PageParam;
import mianjingbay.forum.api.model.vo.PageVo;
import mianjingbay.forum.api.model.vo.article.dto.TagDTO;

/**
 * 标签Service
 *
 * @author louzai
 * @date 2022-07-20
 */
public interface TagService {

    PageVo<TagDTO> queryTags(String key, PageParam pageParam);

    Long queryTagId(String tag);
}
