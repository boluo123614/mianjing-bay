package mianjingbay.forum.api.model.vo.experience;

import lombok.Data;

import java.util.List;

@Data
public class ExperienceDetailDTO {
    private ExperienceMetaDTO meta;
    private List<ExperienceRoundDTO> rounds;
}
