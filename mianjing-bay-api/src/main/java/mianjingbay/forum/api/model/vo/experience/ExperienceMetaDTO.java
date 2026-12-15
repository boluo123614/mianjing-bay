package mianjingbay.forum.api.model.vo.experience;

import lombok.Data;

import java.util.Date;

@Data
public class ExperienceMetaDTO {
    private Long articleId;
    private Long companyId;
    private String companyName;
    private Boolean companyEnabled;
    private Long jobPositionId;
    private String jobPositionName;
    private String jobCategoryCode;
    private String jobCategoryLabel;
    private Boolean jobPositionEnabled;
    private String recruitType;
    private String recruitTypeLabel;
    private Integer batchYear;
    private String season;
    private String seasonLabel;
    private String overallResult;
    private String overallResultLabel;
    private Integer difficulty;
    private Date firstPublishedAt;
    private Long version;
}
