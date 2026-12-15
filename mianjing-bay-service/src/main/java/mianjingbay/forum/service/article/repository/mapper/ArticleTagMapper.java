package mianjingbay.forum.service.article.repository.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import mianjingbay.forum.api.model.vo.article.dto.TagDTO;
import mianjingbay.forum.service.article.repository.entity.ArticleTagDO;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.Collection;

/**
 * 文章标签映mapper接口
 *
 * @author louzai
 * @date 2022-07-18
 */
public interface ArticleTagMapper extends BaseMapper<ArticleTagDO> {

    /**
     * 查询文章标签
     *
     * @param articleId
     * @return
     */
    List<TagDTO> listArticleTagDetails(@Param("articleId") Long articleId);

    List<TagDTO> listArticleTagDetailsByArticleIds(@Param("articleIds") Collection<Long> articleIds);

}
