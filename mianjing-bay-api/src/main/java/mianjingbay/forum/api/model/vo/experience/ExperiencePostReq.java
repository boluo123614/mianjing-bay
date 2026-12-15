package mianjingbay.forum.api.model.vo.experience;

import lombok.Data;
import lombok.EqualsAndHashCode;
import mianjingbay.forum.api.model.vo.article.ArticlePostReq;

import java.util.List;

@Data
@EqualsAndHashCode(callSuper = true)
public class ExperiencePostReq extends ArticlePostReq {
    /** 修改已有面经时必须携带；新建时忽略。 */
    private Long expectedVersion;
    private ExperienceMetaReq experience;
    private List<ExperienceRoundReq> rounds;
}
