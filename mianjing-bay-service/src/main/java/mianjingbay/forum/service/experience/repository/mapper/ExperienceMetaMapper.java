package mianjingbay.forum.service.experience.repository.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import mianjingbay.forum.api.model.vo.experience.ExperienceListItemDTO;
import mianjingbay.forum.service.experience.repository.entity.ExperienceMetaDO;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.Date;
import java.util.List;
import java.util.Collection;

public interface ExperienceMetaMapper extends BaseMapper<ExperienceMetaDO> {
    @Select("SELECT id FROM category WHERE id=#{id} AND status=1 AND deleted=0 FOR SHARE")
    Long activeCategory(@Param("id") Long id);

    @Select("<script>SELECT id FROM tag WHERE status=1 AND deleted=0 AND id IN "
            + "<foreach collection='ids' item='id' open='(' separator=',' close=')'>#{id}</foreach> FOR SHARE</script>")
    List<Long> activeTags(@Param("ids") Collection<Long> ids);


    @Select("SELECT * FROM experience_meta WHERE article_id = #{articleId} FOR UPDATE")
    ExperienceMetaDO selectForUpdate(@Param("articleId") Long articleId);

    @Update("UPDATE experience_meta SET first_published_at = COALESCE(first_published_at, CURRENT_TIMESTAMP(3)), "
            + "update_time = CURRENT_TIMESTAMP WHERE article_id = #{articleId} AND first_published_at IS NULL")
    int markFirstPublished(@Param("articleId") Long articleId);

    @Update("UPDATE experience_meta SET version = version + 1 WHERE article_id = #{articleId}")
    int incrementVersion(@Param("articleId") Long articleId);

    @Update("UPDATE experience_meta SET company_id = #{companyId}, job_position_id = #{jobPositionId}, "
            + "recruit_type = #{recruitType}, batch_year = #{batchYear}, season = #{season}, "
            + "overall_result = #{overallResult}, difficulty = #{difficulty}, version = version + 1 "
            + "WHERE article_id = #{articleId}")
    int updateFieldsAndIncrementVersion(ExperienceMetaDO meta);

    List<ExperienceListItemDTO> listPublic(@Param("req") mianjingbay.forum.api.model.vo.experience.ExperienceSearchReq req,
                                           @Param("cursorTime") Date cursorTime,
                                           @Param("cursorId") Long cursorId,
                                           @Param("limit") int limit);

    List<mianjingbay.forum.api.model.vo.experience.CompanyDTO> directory(
            @Param("req") mianjingbay.forum.api.model.vo.experience.ExperienceSearchReq req);

    long countPublic(@Param("req") mianjingbay.forum.api.model.vo.experience.ExperienceSearchReq req);

    List<ExperienceListItemDTO> listPublicByIds(@Param("ids") Collection<Long> ids);

    List<ExperienceListItemDTO> listMine(@Param("userId") Long userId,
                                         @Param("bucket") String bucket,
                                         @Param("cursorTime") Date cursorTime,
                                         @Param("cursorId") Long cursorId,
                                         @Param("limit") int limit);

    long countMine(@Param("userId") Long userId, @Param("bucket") String bucket);

    List<ExperienceListItemDTO> listAdmin(@Param("status") Integer status,
                                          @Param("offset") int offset,
                                          @Param("limit") int limit);

    long countAdmin(@Param("status") Integer status);
}
