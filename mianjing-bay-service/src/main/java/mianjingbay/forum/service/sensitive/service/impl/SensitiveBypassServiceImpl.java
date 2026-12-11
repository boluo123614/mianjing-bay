package mianjingbay.forum.service.sensitive.service.impl;

import mianjingbay.forum.api.model.vo.user.dto.BaseUserInfoDTO;
import mianjingbay.forum.core.permission.UserRole;
import mianjingbay.forum.service.chatai.bot.AiBots;
import mianjingbay.forum.service.sensitive.service.SensitiveBypassService;
import mianjingbay.forum.service.user.service.AuthorWhiteListService;
import mianjingbay.forum.service.user.service.UserService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * 敏感词处理豁免服务实现
 *
 * @author Codex
 * @date 2026/3/25
 */
@Service
public class SensitiveBypassServiceImpl implements SensitiveBypassService {

    @Autowired
    private AuthorWhiteListService authorWhiteListService;

    @Autowired
    private AiBots aiBots;

    @Autowired
    private UserService userService;

    @Override
    public boolean shouldBypassByUserId(Long userId) {
        if (userId == null) {
            return false;
        }
        if (aiBots.aiBots(userId)) {
            return true;
        }
        if (authorWhiteListService.authorInArticleWhiteList(userId)) {
            return true;
        }
        BaseUserInfoDTO user = userService.queryBasicUserInfo(userId);
        return user != null && UserRole.hasAdminPermission(user.getRole());
    }
}
