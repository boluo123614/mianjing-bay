package mianjingbay.forum.service.experience.repository.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import mianjingbay.forum.service.experience.repository.entity.ExperienceSearchOutboxDO;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

public interface ExperienceSearchOutboxMapper extends BaseMapper<ExperienceSearchOutboxDO> {
    @Insert("INSERT INTO experience_search_outbox(article_id, business_version) VALUES (#{articleId}, #{businessVersion})")
    int insertEvent(@Param("articleId") Long articleId, @Param("businessVersion") Long businessVersion);

    @Select("SELECT id FROM experience_search_outbox WHERE processed_at IS NULL AND next_attempt_at IS NOT NULL "
            + "AND next_attempt_at <= CURRENT_TIMESTAMP(3) AND (locked_until IS NULL OR locked_until < CURRENT_TIMESTAMP(3)) "
            + "ORDER BY id LIMIT #{limit}")
    List<Long> selectCandidateIds(@Param("limit") int limit);

    @Update("UPDATE experience_search_outbox SET locked_until = TIMESTAMPADD(SECOND, #{leaseSeconds}, CURRENT_TIMESTAMP(3)), "
            + "attempt_count = attempt_count + 1 WHERE id = #{id} AND processed_at IS NULL "
            + "AND next_attempt_at IS NOT NULL AND next_attempt_at <= CURRENT_TIMESTAMP(3) "
            + "AND (locked_until IS NULL OR locked_until < CURRENT_TIMESTAMP(3))")
    int claim(@Param("id") Long id, @Param("leaseSeconds") int leaseSeconds);

    @Update("UPDATE experience_search_outbox SET processed_at = CURRENT_TIMESTAMP(3), locked_until = NULL, last_error = NULL "
            + "WHERE id = #{id}")
    int markDone(@Param("id") Long id);

    @Update("UPDATE experience_search_outbox SET locked_until = NULL, last_error = #{error}, "
            + "next_attempt_at = CASE WHEN attempt_count >= #{maxAttempts} THEN NULL "
            + "ELSE TIMESTAMPADD(SECOND, #{delaySeconds}, CURRENT_TIMESTAMP(3)) END WHERE id = #{id}")
    int markFailed(@Param("id") Long id, @Param("error") String error,
                   @Param("maxAttempts") int maxAttempts, @Param("delaySeconds") int delaySeconds);

    @Update("UPDATE experience_search_outbox SET next_attempt_at = CURRENT_TIMESTAMP(3), attempt_count = 0, locked_until = NULL "
            + "WHERE processed_at IS NULL AND next_attempt_at IS NULL")
    int retryAllFailed();

    @Update("UPDATE experience_search_outbox SET next_attempt_at = CURRENT_TIMESTAMP(3), attempt_count = 0, locked_until = NULL "
            + "WHERE id = #{id} AND processed_at IS NULL AND next_attempt_at IS NULL")
    int retryFailedById(@Param("id") Long id);

    @Update("UPDATE experience_search_outbox SET processed_at = NULL, attempt_count = 0, "
            + "next_attempt_at = CURRENT_TIMESTAMP(3), locked_until = NULL, last_error = NULL WHERE id > #{lastId}")
    int resetAfter(@Param("lastId") long lastId);

    @Select("SELECT COALESCE(MAX(id), 0) FROM experience_search_outbox")
    long maxId();

    @Select("SELECT COUNT(*) FROM experience_search_outbox WHERE processed_at IS NULL")
    long countPending();

    @Select("SELECT COUNT(*) FROM experience_search_outbox WHERE processed_at IS NULL AND next_attempt_at IS NULL")
    long countFailed();

    @Select("SELECT COUNT(*) FROM experience_search_outbox")
    long countAll();

    @Select("SELECT id, article_id AS articleId, business_version AS businessVersion, processed_at AS processedAt, "
            + "attempt_count AS attemptCount, next_attempt_at AS nextAttemptAt, locked_until AS lockedUntil, "
            + "last_error AS lastError, created_at AS createdAt FROM experience_search_outbox "
            + "WHERE id > #{afterId} ORDER BY id LIMIT #{limit}")
    List<ExperienceSearchOutboxDO> selectAfter(@Param("afterId") long afterId, @Param("limit") int limit);

    @Select("SELECT id, article_id AS articleId, business_version AS businessVersion, processed_at AS processedAt, "
            + "attempt_count AS attemptCount, next_attempt_at AS nextAttemptAt, locked_until AS lockedUntil, "
            + "last_error AS lastError, created_at AS createdAt FROM experience_search_outbox WHERE id = #{id}")
    ExperienceSearchOutboxDO selectDetail(@Param("id") Long id);
}
