package mianjingbay.forum.service.experience.repository.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.util.Date;

@Data
@TableName("experience_search_index_history")
public class ExperienceSearchIndexHistoryDO implements Serializable {
    @TableId(value = "index_name", type = IdType.INPUT)
    private String indexName;
    private String state;
    private Integer docCount;
    private Long builtThroughOutboxId;
    private String lastError;
    private Date createdAt;
    private Date activatedAt;
}
