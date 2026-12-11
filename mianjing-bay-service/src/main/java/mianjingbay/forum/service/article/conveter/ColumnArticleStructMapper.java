package mianjingbay.forum.service.article.conveter;

import mianjingbay.forum.api.model.vo.article.ColumnArticleReq;
import mianjingbay.forum.api.model.vo.article.SearchColumnArticleReq;
import mianjingbay.forum.service.article.repository.entity.ColumnArticleDO;
import mianjingbay.forum.service.article.repository.params.ColumnArticleParams;
import mianjingbay.forum.service.article.repository.params.SearchColumnArticleParams;
import org.mapstruct.Mapper;
import org.mapstruct.factory.Mappers;

@Mapper
public interface ColumnArticleStructMapper {
    ColumnArticleStructMapper INSTANCE = Mappers.getMapper( ColumnArticleStructMapper.class );

    SearchColumnArticleParams toSearchParams(SearchColumnArticleReq req);

    ColumnArticleParams toParams(ColumnArticleReq req);

    ColumnArticleDO reqToDO(ColumnArticleReq req);
}
