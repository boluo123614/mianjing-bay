package mianjingbay.forum.api.model.vo.experience;

import lombok.Data;

@Data
public class ExperienceSubscriptionReq {
    /** company 或 job_position。 */
    private String targetType;
    private Long targetId;
}
