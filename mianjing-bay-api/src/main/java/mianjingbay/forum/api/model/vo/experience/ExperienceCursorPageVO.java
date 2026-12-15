package mianjingbay.forum.api.model.vo.experience;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class ExperienceCursorPageVO {
    private List<ExperienceListItemDTO> list;
    private long total;
    private String nextCursor;
    private boolean hasMore;
    private int pageSize;
}
