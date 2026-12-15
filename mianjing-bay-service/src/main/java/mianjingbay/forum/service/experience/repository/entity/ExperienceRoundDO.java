package mianjingbay.forum.service.experience.repository.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import mianjingbay.forum.api.model.entity.BaseDO;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("experience_round")
public class ExperienceRoundDO extends BaseDO {
    private Long articleId;
    private Integer displayOrder;
    private String stageCode;
    private Integer stageOrder;
    private String roundResult;
}
