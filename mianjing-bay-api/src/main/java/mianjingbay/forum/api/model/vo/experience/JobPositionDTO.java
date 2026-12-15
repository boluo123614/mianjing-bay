package mianjingbay.forum.api.model.vo.experience;

import lombok.Data;

@Data
public class JobPositionDTO {
    private Long id;
    private String name;
    private String categoryCode;
    private String categoryLabel;
    private Boolean enabled;
}
