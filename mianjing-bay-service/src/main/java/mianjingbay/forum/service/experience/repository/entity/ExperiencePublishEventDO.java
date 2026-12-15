package mianjingbay.forum.service.experience.repository.entity;

import lombok.Data;
import java.util.Date;

@Data
public class ExperiencePublishEventDO {
    private Long id;
    private Long articleId;
    private Long companyId;
    private Long jobPositionId;
    private Long authorId;
    private Date publishedAt;
    private String publishState;
    private Integer attemptCount;
    private Date nextAttemptAt;
    private Date lockedUntil;
    private String lastError;
    private Date createdAt;
}
