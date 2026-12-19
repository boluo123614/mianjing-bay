package mianjingbay.forum.service.experience.repository.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import mianjingbay.forum.api.model.vo.experience.ExperienceSubscriptionDTO;
import mianjingbay.forum.service.experience.repository.entity.ExperienceSubscriptionDO;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.Date;
import java.util.List;

public interface ExperienceSubscriptionMapper extends BaseMapper<ExperienceSubscriptionDO> {
    @Insert("INSERT INTO experience_subscription(user_id,target_type,target_id,active,subscribed_at) "
            + "VALUES(#{userId},#{targetType},#{targetId},1,CURRENT_TIMESTAMP(3)) "
            + "ON DUPLICATE KEY UPDATE subscribed_at=IF(active=1,subscribed_at,CURRENT_TIMESTAMP(3)), active=1, updated_at=CURRENT_TIMESTAMP(3)")
    int activate(@Param("userId") Long userId, @Param("targetType") String targetType, @Param("targetId") Long targetId);

    @Update("UPDATE experience_subscription SET active=0, updated_at=CURRENT_TIMESTAMP(3) "
            + "WHERE user_id=#{userId} AND target_type=#{targetType} AND target_id=#{targetId} AND active=1")
    int deactivate(@Param("userId") Long userId, @Param("targetType") String targetType, @Param("targetId") Long targetId);

    @Select("SELECT s.target_type AS targetType,s.target_id AS targetId,s.subscribed_at AS subscribedAt, "
            + "IF(s.target_type='company',COALESCE(c.company_name,'已删除公司'),COALESCE(j.position_name,'已删除岗位')) AS name, "
            + "COALESCE(c.enabled,j.enabled,0) AS enabled FROM experience_subscription s "
            + "LEFT JOIN company c ON s.target_type='company' AND c.id=s.target_id "
            + "LEFT JOIN job_position j ON s.target_type='job_position' AND j.id=s.target_id "
            + "WHERE s.user_id=#{userId} AND s.active=1 ORDER BY s.target_type,s.target_id")
    List<ExperienceSubscriptionDTO> listActive(@Param("userId") Long userId);

    @Select("SELECT DISTINCT s.user_id FROM experience_subscription s "
            + "WHERE s.active=1 AND s.subscribed_at <= #{publishedAt} AND s.user_id <> #{authorId} "
            + "AND s.user_id > #{cursor} AND ((s.target_type='company' AND s.target_id=#{companyId}) "
            + "OR (s.target_type='job_position' AND s.target_id=#{jobPositionId})) "
            + "ORDER BY s.user_id LIMIT #{limit}")
    List<Long> selectRecipients(@Param("companyId") Long companyId, @Param("jobPositionId") Long jobPositionId,
                                @Param("authorId") Long authorId, @Param("publishedAt") Date publishedAt,
                                @Param("cursor") long cursor, @Param("limit") int limit);
}
