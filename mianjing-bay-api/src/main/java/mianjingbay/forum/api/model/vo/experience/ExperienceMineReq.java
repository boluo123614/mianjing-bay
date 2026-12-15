package mianjingbay.forum.api.model.vo.experience;

import lombok.Data;

@Data
public class ExperienceMineReq {
    /** all、draft、review、online、offline。 */
    private String bucket;
    private String cursor;
    private Integer size;
}
