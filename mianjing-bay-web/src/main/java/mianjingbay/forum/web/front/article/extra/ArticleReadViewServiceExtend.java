package mianjingbay.forum.web.front.article.extra;

import mianjingbay.forum.api.model.context.ReqInfoContext;
import mianjingbay.forum.api.model.enums.ArticleReadTypeEnum;
import mianjingbay.forum.api.model.enums.user.UserAIStatEnum;
import mianjingbay.forum.api.model.vo.article.dto.ArticleDTO;
import mianjingbay.forum.api.model.vo.user.dto.BaseUserInfoDTO;
import mianjingbay.forum.core.util.StrUtil;
import mianjingbay.forum.service.article.service.ArticlePayService;
import mianjingbay.forum.web.config.GlobalViewConfig;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.function.Supplier;

/**
 * 文章阅读的扩展服务支撑
 * - 用于控制文章阅读模式
 *
 * @author YiHui
 * @date 2024/10/29
 */
@Service
public class ArticleReadViewServiceExtend {
    @Autowired
    private GlobalViewConfig globalViewConfig;
    @Autowired
    private ArticlePayService articlePayService;


    public String formatArticleReadType(ArticleDTO article) {
        ArticleReadTypeEnum readType = ArticleReadTypeEnum.typeOf(article.getReadType());
        if (readType != null && readType != ArticleReadTypeEnum.NORMAL) {
            BaseUserInfoDTO user = ReqInfoContext.getReqInfo().getUser();
            if (readType == ArticleReadTypeEnum.STAR_READ) {
                // 星球用户阅读
                return mark(article, () -> user != null && (user.getUserId().equals(article.getAuthor())
                                || user.getStarStatus() == UserAIStatEnum.FORMAL),
                        globalViewConfig::getZsxqArticleReadCount);
            } else if (readType == ArticleReadTypeEnum.PAY_READ) {
                // 付费阅读
                return mark(article, () -> user != null && (user.getUserId().equals(article.getAuthor())
                                || articlePayService.hasPayed(article.getArticleId(), user.getUserId())),
                        globalViewConfig::getNeedPayArticleReadCount);
            } else if (readType == ArticleReadTypeEnum.LOGIN) {
                // 登录阅读
                return mark(article, () -> user != null, globalViewConfig::getNeedLoginArticleReadCount);
            }
        }

        article.setCanRead(true);
        return article.getContent();
    }

    private String mark(ArticleDTO article, Supplier<Boolean> condition, Supplier<String> previewLength) {
        if (condition.get()) {
            // 可以阅读
            article.setCanRead(true);
            return article.getContent();
        } else {
            // 不能阅读
            article.setCanRead(false);
            return StrUtil.safeSubstringHtml(article.getContent(), previewLength.get());
        }
    }
}
