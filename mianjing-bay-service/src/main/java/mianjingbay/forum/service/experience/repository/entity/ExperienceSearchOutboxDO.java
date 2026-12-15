package mianjingbay.forum.service.experience.repository.entity;

import lombok.Data;

import java.io.Serializable;
import java.util.Date;

@Data
public class ExperienceSearchOutboxDO implements Serializable {
    private Long id;
    private Long articleId;
    private Long businessVersion;
    private Date processedAt;
    private Integer attemptCount;
    private Date nextAttemptAt;
    private Date lockedUntil;
    private String lastError;
    private Date createdAt;
}
