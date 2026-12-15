package mianjingbay.forum.api.model.vo.experience;

import lombok.Data;

@Data
public class CompanySaveReq {
    private Long id;
    private String name;
    private Boolean enabled;
}
