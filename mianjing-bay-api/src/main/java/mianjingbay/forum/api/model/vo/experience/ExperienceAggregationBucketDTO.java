package mianjingbay.forum.api.model.vo.experience;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class ExperienceAggregationBucketDTO {
    private String key;
    private String label;
    private long count;
}
