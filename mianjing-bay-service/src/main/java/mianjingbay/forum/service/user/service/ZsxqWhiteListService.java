package mianjingbay.forum.service.user.service;

import mianjingbay.forum.api.model.enums.user.UserAIStatEnum;
import mianjingbay.forum.api.model.vo.PageVo;
import mianjingbay.forum.api.model.vo.user.SearchZsxqUserReq;
import mianjingbay.forum.api.model.vo.user.ZsxqUserPostReq;
import mianjingbay.forum.api.model.vo.user.dto.ZsxqUserInfoDTO;

import java.util.List;

/**
 * 微信搜索「沉默王二」，回复 Java
 *
 * @author 沉默王二
 * @date 6/29/23
 */
public interface ZsxqWhiteListService {
    PageVo<ZsxqUserInfoDTO> getList(SearchZsxqUserReq req);

    void operate(Long id, UserAIStatEnum operate);

    void update(ZsxqUserPostReq req);

    void batchOperate(List<Long> ids, UserAIStatEnum operate);

    void reset(Integer authorId);
}
