package mianjingbay.forum.service.article.repository.mapper;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface ContentSlugMapper {
    @Insert("INSERT INTO content_slug_claim (slug, owner_kind, owner_id) VALUES (#{slug}, #{kind}, #{id})")
    int insertClaim(@Param("slug") String slug, @Param("kind") String kind, @Param("id") Long id);

    @Select("SELECT slug FROM content_slug_claim WHERE slug = #{slug} AND owner_kind = #{kind} AND owner_id = #{id} FOR UPDATE")
    String findOwnedClaim(@Param("slug") String slug, @Param("kind") String kind, @Param("id") Long id);
}
