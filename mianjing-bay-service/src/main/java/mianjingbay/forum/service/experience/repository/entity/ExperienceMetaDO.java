package mianjingbay.forum.service.experience.repository.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.util.Date;

@Data
@TableName("experience_meta")
public class ExperienceMetaDO implements Serializable {
    private static final long serialVersionUID = 1L;
    @TableId(value = "article_id", type = IdType.INPUT)
    private Long articleId;
    private Long companyId;
    private Long jobPositionId;
    private String recruitType;
    private Integer batchYear;
    private String season;
    private String overallResult;
    private Integer difficulty;
    private Date firstPublishedAt;
    private Long version;
    private Date createTime;
    private Date updateTime;
}
