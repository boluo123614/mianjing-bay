package mianjingbay.forum.service.user.repository.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import mianjingbay.forum.api.model.vo.PageParam;
import mianjingbay.forum.api.model.vo.user.dto.ZsxqUserInfoDTO;
import mianjingbay.forum.service.user.repository.entity.UserAiDO;
import mianjingbay.forum.service.user.repository.params.SearchZsxqWhiteParams;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * ai用户登录mapper接口
 *
 * @author ygl
 * @date 2022-07-18
 */
public interface UserAiMapper extends BaseMapper<UserAiDO> {

    @Insert("INSERT INTO user_ai_invite_issuance (user_ai_id, code_digest) "
            + "VALUES (#{id}, UNHEX(SHA2(#{code}, 256)))")
    int recordInviteIssuance(@Param("id") Long id, @Param("code") String code);

    Long countZsxqUsersByParams(@Param("searchParams") SearchZsxqWhiteParams params);

    List<ZsxqUserInfoDTO> listZsxqUsersByParams(@Param("searchParams") SearchZsxqWhiteParams params,
                                                @Param("pageParam") PageParam newPageInstance);
}
