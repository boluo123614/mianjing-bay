package mianjingbay.forum.api.model.vo.experience;

import lombok.Data;

@Data
public class ExperienceRoundDTO {
    private Long id;
    private Integer displayOrder;
    private String stageCode;
    private String stageLabel;
    private Integer stageOrder;
    private String roundResult;
    private String roundResultLabel;
    private String roundLabel;
}
