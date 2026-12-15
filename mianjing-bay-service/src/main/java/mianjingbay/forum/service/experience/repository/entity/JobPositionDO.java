package mianjingbay.forum.service.experience.repository.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import mianjingbay.forum.api.model.entity.BaseDO;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("job_position")
public class JobPositionDO extends BaseDO {
    private String positionName;
    private String normalizedName;
    private String categoryCode;
    private Integer enabled;
}
