package mianjingbay.forum.service.experience.search;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Data;

import java.util.List;

@Data
@JsonInclude(JsonInclude.Include.NON_NULL)
public class ExperienceSearchDocument {
    private Long articleId;
    private Long businessVersion;
    private Boolean publicVisible;
    private String title;
    private String shortTitle;
    private String summary;
    private String content;
    private String urlSlug;
    private Long authorId;
    private Long firstPublishedAt;
    private Long companyId;
    private String companyName;
    private Long jobPositionId;
    private String jobPositionName;
    private String jobCategoryCode;
    private String recruitType;
    private Integer batchYear;
    private String season;
    private String overallResult;
    private Integer difficulty;
    private List<String> tags;
    private List<Round> rounds;

    @Data
    public static class Round {
        private String stageCode;
        private Integer stageOrder;
        private String roundResult;
    }
}
