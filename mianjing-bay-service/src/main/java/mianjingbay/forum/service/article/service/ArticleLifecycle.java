package mianjingbay.forum.service.article.service;

import mianjingbay.forum.api.model.enums.ArticleEventEnum;
import mianjingbay.forum.api.model.enums.PushStatusEnum;
import mianjingbay.forum.api.model.event.ArticleMsgEvent;
import mianjingbay.forum.core.util.SpringUtil;
import mianjingbay.forum.service.article.repository.entity.ArticleDO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.Objects;

/** 所有写入口在持有文章行锁时决定状态。只有新建时明确记录为未发布的文章才产生首次上线事件。 */
@Slf4j
public final class ArticleLifecycle {
    private ArticleLifecycle() {
    }

    public static boolean requiresReview(ArticleDO stored) {
        return Boolean.TRUE.equals(stored.getReviewRequired())
                || (stored.getReviewRequired() == null && stored.getStatus() != PushStatusEnum.ONLINE.getCode());
    }

    public static ArticleEventEnum transition(ArticleDO article, Integer previous) {
        if (article.getStatus() == PushStatusEnum.ONLINE.getCode()) {
            boolean first = Boolean.FALSE.equals(article.getPublishedOnce());
            article.setPublishedOnce(true);
            article.setReviewRequired(false);
            if (Objects.equals(previous, article.getStatus())) {
                return ArticleEventEnum.UPDATED;
            }
            return first ? ArticleEventEnum.ONLINE : ArticleEventEnum.REPUBLISHED;
        }
        return article.getStatus() == PushStatusEnum.REVIEW.getCode()
                ? ArticleEventEnum.REVIEW : ArticleEventEnum.OFFLINE;
    }

    public static void afterCommit(ArticleEventEnum type, ArticleDO article) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                try {
                    SpringUtil.publishEvent(new ArticleMsgEvent<>(ArticleLifecycle.class, type, article));
                } catch (RuntimeException failure) {
                    // 数据已经提交，派生状态可由站点地图重建及统计刷新恢复。
                    log.error("Article projection failed after commit, id={}, event={}", article.getId(), type, failure);
                }
            }
        });
    }
}
