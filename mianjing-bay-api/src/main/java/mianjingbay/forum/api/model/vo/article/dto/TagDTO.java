package mianjingbay.forum.api.model.vo.article.dto;

import lombok.Data;

import java.io.Serializable;

/**
 * @author YiHui
 * @date 2022/7/24
 */
@Data
public class TagDTO implements Serializable {
    private static final long serialVersionUID = -8614833588325787479L;

    /** 批量装配面经卡片时用于按文章分组。 */
    private Long articleId;

    private Long tagId;

    private String tag;

    private Integer status;

    private Boolean selected;
}
