package mianjingbay.forum.api.model.vo.experience;

import lombok.Data;

import java.util.List;
import java.util.Map;

@Data
public class ExperienceFullTextResultVO {
    /** elasticsearch 或 mysql。 */
    private String source;
    private boolean degraded;
    private boolean keywordApplied;
    private boolean partial;
    private String message;
    private String keyword;
    private long total;
    private int page;
    private int pageSize;
    private boolean hasMore;
    private List<ExperienceSearchHitDTO> list;
    private Map<String, List<ExperienceAggregationBucketDTO>> aggregations;
}
