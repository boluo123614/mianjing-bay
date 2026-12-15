package mianjingbay.forum.service.experience.repository.entity;

import lombok.Data;
import java.util.Date;

@Data
public class ExperienceSubscriptionDO {
    private Long id;
    private Long userId;
    private String targetType;
    private Long targetId;
    private Integer active;
    private Date subscribedAt;
    private Date createdAt;
    private Date updatedAt;
}
