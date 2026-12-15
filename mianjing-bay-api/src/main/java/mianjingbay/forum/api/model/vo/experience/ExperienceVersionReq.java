package mianjingbay.forum.api.model.vo.experience;

import lombok.Data;

@Data
public class ExperienceVersionReq {
    private Long articleId;
    private Long expectedVersion;
}
