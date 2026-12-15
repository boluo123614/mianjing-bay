package mianjingbay.forum.service.experience.repository.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import mianjingbay.forum.api.model.entity.BaseDO;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("company")
public class CompanyDO extends BaseDO {
    private String companyName;
    private String normalizedName;
    private Integer enabled;
}
