package mianjingbay.forum.api.model.vo.experience;

import lombok.Data;

@Data
public class JobPositionSaveReq {
    private Long id;
    private String name;
    private String categoryCode;
    private Boolean enabled;
}
