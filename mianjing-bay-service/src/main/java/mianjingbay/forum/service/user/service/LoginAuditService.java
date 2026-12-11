package mianjingbay.forum.service.user.service;

import mianjingbay.forum.api.model.vo.PageVo;
import mianjingbay.forum.api.model.vo.user.SearchUserLoginAuditReq;
import mianjingbay.forum.api.model.vo.user.SearchUserShareRiskReq;
import mianjingbay.forum.api.model.vo.user.SearchUserSessionReq;
import mianjingbay.forum.api.model.vo.user.dto.UserActiveSessionDTO;
import mianjingbay.forum.api.model.vo.user.dto.UserLoginAuditDTO;
import mianjingbay.forum.api.model.vo.user.dto.UserShareRiskDTO;
import mianjingbay.forum.service.user.repository.entity.UserDO;
import mianjingbay.forum.service.user.service.audit.UserShareRiskPolicy.HandleAction;
import mianjingbay.forum.service.user.service.help.UserSessionHelper;

import java.util.Set;

/**
 * 登录审计与会话巡检
 *
 * @author Codex
 * @date 2026/4/23
 */
public interface LoginAuditService {
    void recordLoginSuccess(UserSessionHelper.SessionDeviceMeta sessionMeta, String sessionHash, String riskTag);

    void recordLoginFail(String loginName, Integer loginType, String reason, UserSessionHelper.SessionDeviceMeta sessionMeta);

    Set<String> getActiveSessionHashes(Long userId);

    void recordSessionOffline(String sessionHash, String reason, UserSessionHelper.SessionDeviceMeta sessionMeta, boolean kickout);

    void upsertActiveSession(UserSessionHelper.SessionDeviceMeta sessionMeta, String sessionHash);

    void touchActiveSession(String sessionHash, UserSessionHelper.SessionDeviceMeta sessionMeta);

    void recordAccountForbid(UserDO user, String reason, HandleAction action);

    void recordAccountUnforbid(UserDO user, String reason, HandleAction action);

    PageVo<UserLoginAuditDTO> getLoginAuditPage(SearchUserLoginAuditReq req);

    PageVo<UserActiveSessionDTO> getSessionPage(SearchUserSessionReq req);

    PageVo<UserShareRiskDTO> getShareRiskPage(SearchUserShareRiskReq req);

    int clearAllAuditData();
}
