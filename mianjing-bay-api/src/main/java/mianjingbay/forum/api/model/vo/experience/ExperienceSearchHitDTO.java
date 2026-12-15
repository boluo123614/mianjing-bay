package mianjingbay.forum.api.model.vo.experience;

import lombok.Data;
import mianjingbay.forum.api.model.vo.article.dto.ArticleSearchSnippetDTO;

import java.util.List;

@Data
public class ExperienceSearchHitDTO {
    private ExperienceListItemDTO article;
    private Float score;
    private List<ArticleSearchSnippetDTO> highlights;
}
