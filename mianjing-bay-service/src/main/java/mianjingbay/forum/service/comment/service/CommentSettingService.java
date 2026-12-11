package mianjingbay.forum.service.comment.service;

import mianjingbay.forum.api.model.vo.PageVo;
import mianjingbay.forum.api.model.vo.comment.CommentSaveReq;
import mianjingbay.forum.api.model.vo.comment.SearchCommentReq;
import mianjingbay.forum.api.model.vo.comment.dto.CommentAdminDTO;

public interface CommentSettingService {

    PageVo<CommentAdminDTO> getCommentList(SearchCommentReq req);

    CommentAdminDTO getCommentDetail(Long commentId);

    Long saveComment(CommentSaveReq req, Long operateUserId);

    void deleteComment(Long commentId);
}
