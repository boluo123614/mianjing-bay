package mianjingbay.forum.service.experience.repository.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import mianjingbay.forum.service.experience.repository.entity.ExperiencePublishEventDO;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

public interface ExperiencePublishEventMapper extends BaseMapper<ExperiencePublishEventDO> {
    @Insert("INSERT IGNORE INTO experience_publish_event(article_id,company_id,job_position_id,author_id,published_at) "
            + "VALUES(#{articleId},#{companyId},#{jobPositionId},#{authorId},#{publishedAt})")
    int insertEvent(@Param("articleId") Long articleId, @Param("companyId") Long companyId,
                    @Param("jobPositionId") Long jobPositionId, @Param("authorId") Long authorId,
                    @Param("publishedAt") java.util.Date publishedAt);

    @Select("SELECT id FROM experience_publish_event WHERE publish_state='PENDING' AND next_attempt_at IS NOT NULL "
            + "AND next_attempt_at <= CURRENT_TIMESTAMP(3) AND (locked_until IS NULL OR locked_until < CURRENT_TIMESTAMP(3)) "
            + "ORDER BY id LIMIT #{limit}")
    List<Long> selectPending(@Param("limit") int limit);

    @Update("UPDATE experience_publish_event SET lease_token=#{token},locked_until=TIMESTAMPADD(SECOND,#{lease},CURRENT_TIMESTAMP(3)), "
            + "attempt_count=attempt_count+1 WHERE id=#{id} AND publish_state='PENDING' "
            + "AND next_attempt_at IS NOT NULL AND next_attempt_at <= CURRENT_TIMESTAMP(3) "
            + "AND (locked_until IS NULL OR locked_until < CURRENT_TIMESTAMP(3))")
    int claim(@Param("id") Long id, @Param("lease") int lease, @Param("token") String token);

    @Update("UPDATE experience_publish_event SET publish_state='PUBLISHED',lease_token=NULL,locked_until=NULL,last_error=NULL "
            + "WHERE id=#{id} AND publish_state='PENDING' AND lease_token=#{token}")
    int markPublished(@Param("id") Long id, @Param("token") String token);

    @Update("UPDATE experience_publish_event SET lease_token=NULL,locked_until=NULL,last_error=#{error}, "
            + "publish_state=CASE WHEN attempt_count>=#{max} THEN 'DEAD' ELSE 'PENDING' END, "
            + "next_attempt_at=CASE WHEN attempt_count>=#{max} THEN NULL ELSE TIMESTAMPADD(SECOND,#{delay},CURRENT_TIMESTAMP(3)) END "
            + "WHERE id=#{id} AND publish_state='PENDING' AND lease_token=#{token}")
    int markPublishFailed(@Param("id") Long id, @Param("token") String token, @Param("error") String error,
                          @Param("max") int maxAttempts, @Param("delay") int delaySeconds);

    @Update("UPDATE experience_publish_event SET publish_state='PENDING',attempt_count=0,next_attempt_at=CURRENT_TIMESTAMP(3),"
            + "locked_until=NULL,last_error=NULL WHERE publish_state='DEAD'")
    int retryAllDead();

    @Select("SELECT * FROM experience_publish_event WHERE id=#{id}")
    ExperiencePublishEventDO selectDetail(@Param("id") Long id);

    @Select("SELECT COUNT(*) FROM experience_publish_event WHERE publish_state='PENDING'")
    long countPending();

    @Select("SELECT COUNT(*) FROM experience_publish_event WHERE publish_state='DEAD'")
    long countDead();

    @Select("SELECT COUNT(*) FROM experience_publish_event WHERE publish_state='PUBLISHED'")
    long countPublished();
}
