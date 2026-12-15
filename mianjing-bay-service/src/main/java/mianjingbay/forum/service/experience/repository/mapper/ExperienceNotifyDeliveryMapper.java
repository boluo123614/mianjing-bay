package mianjingbay.forum.service.experience.repository.mapper;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

public interface ExperienceNotifyDeliveryMapper {
    @Insert("INSERT IGNORE INTO experience_notify_delivery(event_id,article_id,user_id) VALUES(#{eventId},#{articleId},#{userId})")
    int insertIgnore(@Param("eventId") Long eventId, @Param("articleId") Long articleId, @Param("userId") Long userId);

    @Select("SELECT id FROM experience_notify_delivery WHERE article_id=#{articleId} AND user_id=#{userId}")
    Long selectId(@Param("articleId") Long articleId, @Param("userId") Long userId);

    @Update("UPDATE experience_notify_delivery SET notify_msg_id=#{msgId} WHERE id=#{id}")
    int attachMessage(@Param("id") Long id, @Param("msgId") Long msgId);

    @Select("SELECT COUNT(*) FROM experience_notify_delivery WHERE article_id=#{articleId};")
    long countByArticle(@Param("articleId") Long articleId);

    @Select("SELECT COUNT(*) FROM experience_notify_delivery WHERE article_id=#{articleId} AND user_id=#{userId};")
    long countByArticleAndUser(@Param("articleId") Long articleId, @Param("userId") Long userId);
}
