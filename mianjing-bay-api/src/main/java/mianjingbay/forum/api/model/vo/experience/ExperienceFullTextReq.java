package mianjingbay.forum.api.model.vo.experience;

import lombok.Data;

@Data
public class ExperienceFullTextReq {
    private String keyword;
    private Long companyId;
    private Long jobPositionId;
    private String recruitType;
    private Integer batchYear;
    private String season;
    private String overallResult;
    private Integer difficulty;
    private String roundStage;
    private Integer roundOrder;
    private String roundResult;
    private Integer page;
    private Integer size;
}
