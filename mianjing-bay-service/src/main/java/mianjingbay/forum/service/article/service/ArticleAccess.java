package mianjingbay.forum.service.article.service;

import java.util.ArrayList;
import java.util.List;
import mianjingbay.forum.api.model.context.ReqInfoContext;
import mianjingbay.forum.api.model.enums.ArticleReadTypeEnum;
import mianjingbay.forum.api.model.enums.PushStatusEnum;
import mianjingbay.forum.api.model.enums.column.ColumnArticleReadEnum;
import mianjingbay.forum.api.model.enums.column.ColumnStatusEnum;
import mianjingbay.forum.api.model.enums.column.ColumnTypeEnum;
import mianjingbay.forum.api.model.enums.user.UserAIStatEnum;
import mianjingbay.forum.api.model.exception.ExceptionUtil;
import mianjingbay.forum.api.model.vo.article.dto.ArticleDTO;
import mianjingbay.forum.api.model.vo.constants.StatusEnum;
import mianjingbay.forum.api.model.vo.user.dto.BaseUserInfoDTO;
import mianjingbay.forum.core.permission.UserRole;
import mianjingbay.forum.core.util.StrUtil;
import mianjingbay.forum.service.article.repository.dao.ColumnArticleDao;
import mianjingbay.forum.service.article.repository.dao.ColumnDao;
import mianjingbay.forum.service.article.repository.entity.ArticleDO;
import mianjingbay.forum.service.article.repository.entity.ColumnArticleDO;
import mianjingbay.forum.service.article.repository.entity.ColumnInfoDO;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import java.util.Objects;

/** 先决定能否访问，再对原文应用文章和章节两层限制。预览、路由解析不产生阅读副作用。 */
@Service
public class ArticleAccess {
    public interface PreviewSettings {
        String getZsxqArticleReadCount();
        String getNeedLoginArticleReadCount();
        String getNeedPayArticleReadCount();
    }

    private final ColumnArticleDao chapters;
    private final ColumnDao columns;
    private final ArticlePayService payments;
    private final PreviewSettings settings;

    public ArticleAccess(ColumnArticleDao chapters, ColumnDao columns, @Lazy ArticlePayService payments,
                         PreviewSettings settings) {
        this.chapters = chapters;
        this.columns = columns;
        this.payments = payments;
        this.settings = settings;
    }

    public static boolean isManager() {
        ReqInfoContext.ReqInfo request = ReqInfoContext.getReqInfo();
        return request != null && request.getUser() != null
                && UserRole.hasAdminPermission(request.getUser().getRole());
    }

    public static Long viewerId() {
        ReqInfoContext.ReqInfo request = ReqInfoContext.getReqInfo();
        return request == null ? null : request.getUserId();
    }

    public static boolean owner(Long author) {
        return author != null && author.equals(viewerId());
    }

    public static boolean online(ArticleDO article) {
        return article != null && Objects.equals(article.getDeleted(), 0)
                && Objects.equals(article.getStatus(), PushStatusEnum.ONLINE.getCode());
    }

    /** 公开请求不能通过变换路由绕过未上线的专栏或文章。 */
    public Decision decide(ArticleDO article, boolean publicOnly) {
        if (article == null || !Objects.equals(article.getDeleted(), 0)) {
            return null;
        }
        boolean author = !publicOnly && owner(article.getUserId());
        if (!online(article) && !author) {
            return null;
        }
        List<ColumnArticleDO> relations = chapters.listByArticleId(article.getId());
        Decision result = new Decision();
        Long viewer = publicOnly ? null : viewerId();
        BaseUserInfoDTO user = viewer == null ? null : ReqInfoContext.getReqInfo().getUser();
        boolean member = user != null && user.getStarStatus() == UserAIStatEnum.FORMAL;
        Integer type = article.getReadType();
        boolean paidArticle = Objects.equals(type, ArticleReadTypeEnum.PAY_READ.getType());
        for (ColumnArticleDO chapter : relations) {
            ColumnInfoDO column = columns.getById(chapter.getColumnId());
            if (column == null || (column.getState() == ColumnStatusEnum.OFFLINE.getCode()
                    && (publicOnly || !owner(column.getUserId())))) {
                return null;
            }
            int rule = chapterRule(column, chapter);
            if (rule == ColumnTypeEnum.STAR_READ.getType() && !member) {
                result.restrict(preview(chapter, settings.getZsxqArticleReadCount()), rule);
            } else if (rule == ColumnTypeEnum.LOGIN.getType() && viewer == null) {
                result.restrict(preview(chapter, settings.getNeedLoginArticleReadCount()), rule);
            }
        }
        if (author || (viewer != null && (paidArticle || !result.full()) && payments.hasPayed(article.getId(), viewer))) {
            return new Decision();
        }
        if (paidArticle) {
            result.restrict(settings.getNeedPayArticleReadCount(), type);
        } else if (Objects.equals(type, ArticleReadTypeEnum.STAR_READ.getType()) && !member) {
            result.restrict(settings.getZsxqArticleReadCount(), type);
        } else if (Objects.equals(type, ArticleReadTypeEnum.LOGIN.getType()) && viewer == null) {
            result.restrict(settings.getNeedLoginArticleReadCount(), type);
        }
        return result;
    }

    private int chapterRule(ColumnInfoDO column, ColumnArticleDO chapter) {
        if (chapter.getReadType() != null && chapter.getReadType() != ColumnArticleReadEnum.COLUMN_TYPE.getRead()) {
            return chapter.getReadType();
        }
        if (column.getType() == ColumnTypeEnum.TIME_FREE.getType()) {
            long now = System.currentTimeMillis();
            boolean free = column.getFreeStartTime() != null && column.getFreeEndTime() != null
                    && now >= column.getFreeStartTime().getTime() && now <= column.getFreeEndTime().getTime();
            return free ? ColumnTypeEnum.FREE.getType() : ColumnTypeEnum.LOGIN.getType();
        }
        return column.getType();
    }

    private String preview(ColumnArticleDO chapter, String fallback) {
        Integer percent = chapter.getPreviewPercent();
        return percent == null || percent <= 0 ? fallback : Math.min(percent, 100) + "%";
    }

    public Decision require(ArticleDO article, Long id) {
        Decision decision = decide(article, false);
        if (decision == null) {
            throw ExceptionUtil.of(StatusEnum.ARTICLE_NOT_EXISTS, id);
        }
        return decision;
    }

    public static final class Decision {
        private final List<String> limits = new ArrayList<>();
        private int readType;

        private void restrict(String limit, int type) {
            // 配置缺失或解析失败时，不能回退成全文。
            String value = limit == null ? "" : limit.trim();
            limits.add(value.matches("[0-9]{1,9}|[0-9]{1,3}(\\.[0-9]+)?%") ? value : "0");
            readType = Math.max(readType, type);
        }

        public boolean full() {
            return limits.isEmpty();
        }

        public void apply(ArticleDTO article) {
            article.setCanRead(full());
            if (full()) {
                return;
            }
            String body = article.getContent();
            String visible = null;
            // 每条规则相对于原文计算，多个章节也不能靠选择路由绕过限制。
            for (String limit : limits) {
                String sample = StrUtil.safeSubstringHtml(body, limit);
                if (visible == null || sample.length() < visible.length()) {
                    visible = sample;
                }
            }
            article.setReadType(readType);
            article.setContent(visible);
            article.setSummary(null);
        }
    }
}
