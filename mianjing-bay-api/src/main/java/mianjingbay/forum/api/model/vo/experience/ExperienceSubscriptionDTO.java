package mianjingbay.forum.api.model.vo.experience;

import lombok.Data;

import java.util.Date;

@Data
public class ExperienceSubscriptionDTO {
    private String targetType;
    private Long targetId;
    private String name;
    private Boolean enabled;
    private Date subscribedAt;
}
