package mianjingbay.forum.api.model.vo.experience;

import lombok.Data;
import mianjingbay.forum.api.model.vo.article.dto.TagDTO;

import java.util.Date;
import java.util.List;

/** 面经列表卡片；公开列表使用游标，我的面经与管理端使用各自状态字段。 */
@Data
public class ExperienceListItemDTO {
    private Long articleId;
    private String title;
    private String shortTitle;
    private String urlSlug;
    private String summary;
    private String cover;
    private Long authorId;
    private String authorName;
    private String authorAvatar;
    private Date firstPublishedAt;
    private Date updatedAt;
    private Integer status;
    private Boolean reviewRequired;
    private Integer readType;
    private Long companyId;
    private String companyName;
    private Boolean companyEnabled;
    private Long jobPositionId;
    private String jobPositionName;
    private String jobCategoryCode;
    private Boolean jobPositionEnabled;
    private String recruitType;
    private String recruitTypeLabel;
    private Integer batchYear;
    private String season;
    private String seasonLabel;
    private String overallResult;
    private String overallResultLabel;
    private Integer difficulty;
    private Long version;
    private List<TagDTO> tags;
    private List<ExperienceRoundDTO> rounds;
}
