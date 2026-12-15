package mianjingbay.forum.api.model.vo.experience;

import lombok.Data;

@Data
public class ExperienceReviewReq {
    private Long articleId;
    private Long expectedVersion;
    /** approve、offline 或 review。 */
    private String action;
}
