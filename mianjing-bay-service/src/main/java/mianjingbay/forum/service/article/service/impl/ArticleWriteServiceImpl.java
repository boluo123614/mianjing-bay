package mianjingbay.forum.service.article.service.impl;

import mianjingbay.forum.api.model.context.ReqInfoContext;
import mianjingbay.forum.api.model.enums.*;
import mianjingbay.forum.api.model.event.ArticleMsgEvent;
import mianjingbay.forum.api.model.exception.ExceptionUtil;
import mianjingbay.forum.api.model.vo.article.ArticlePostReq;
import mianjingbay.forum.api.model.vo.constants.StatusEnum;
import mianjingbay.forum.api.model.vo.user.dto.BaseUserInfoDTO;
import mianjingbay.forum.core.permission.UserRole;
import mianjingbay.forum.core.senstive.SensitiveService;
import mianjingbay.forum.core.util.NumUtil;
import mianjingbay.forum.core.util.SpringUtil;
import mianjingbay.forum.service.article.conveter.ArticleConverter;
import mianjingbay.forum.service.article.repository.dao.ArticleDao;
import mianjingbay.forum.service.article.repository.dao.ArticleTagDao;
import mianjingbay.forum.service.article.repository.entity.ArticleDO;
import mianjingbay.forum.service.article.service.ArticleWriteService;
import mianjingbay.forum.service.article.service.ColumnSettingService;
import mianjingbay.forum.service.article.service.ContentSlugService;
import mianjingbay.forum.service.image.service.ImageService;
import mianjingbay.forum.service.user.service.AuthorWhiteListService;
import mianjingbay.forum.service.user.service.UserFootService;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import javax.annotation.Resource;
import java.util.Date;
import java.util.Objects;
import java.util.Set;

/**
 * 文章操作相关服务类
 *
 * @author louzai
 * @date 2022-07-20
 */
@Slf4j
@Service
public class ArticleWriteServiceImpl implements ArticleWriteService {

    private final ArticleDao articleDao;

    private final ArticleTagDao articleTagDao;

    @Autowired
    private ColumnSettingService columnSettingService;

    @Autowired
    private ContentSlugService contentSlugService;

    @Autowired
    private UserFootService userFootService;

    @Autowired
    private ImageService imageService;

    @Resource
    private TransactionTemplate transactionTemplate;

    @Autowired
    private AuthorWhiteListService articleWhiteListService;

    @Autowired
    private SensitiveService sensitiveService;

    // 构造方法的注入方式
    public ArticleWriteServiceImpl(ArticleDao articleDao, ArticleTagDao articleTagDao) {
        this.articleDao = articleDao;
        this.articleTagDao = articleTagDao;
    }

    /**
     * 保存文章，当articleId存在时，表示更新记录； 不存在时，表示插入
     *
     * @param req
     * @return
     */
    @Override
    public Long saveArticle(ArticlePostReq req, Long author) {
        ArticleDO article = ArticleConverter.toArticleDo(req, author);
        String content = imageService.mdImgReplace(req.getContent());
        if (!canBypassArticlePublishModeration(author)) {
            recordSensitiveHits(req.getTitle(), req.getSummary(), content);
        }
        return transactionTemplate.execute(new TransactionCallback<Long>() {
            @Override
            public Long doInTransaction(TransactionStatus status) {
                Long articleId;
                if (NumUtil.nullOrZero(req.getArticleId())) {
                    articleId = insertArticle(article, req.getUrlSlug(), content, req.getTagIds());
                    log.info("文章发布成功! title={}", req.getTitle());
                } else {
                    keepArticleIdentity(article, req, author);
                    articleId = updateArticle(article, content, req.getTagIds());
                    log.info("文章更新成功！ title={}", article.getTitle());
                }
                if (req.getColumnId() != null) {
                    // 更新文章对应的专栏信息
                    columnSettingService.saveColumnArticle(articleId, req.getColumnId());
                }
                return articleId;
            }
        });
    }

    private void keepArticleIdentity(ArticleDO article, ArticlePostReq req, Long author) {
        ArticleDO stored = articleDao.getByIdForUpdate(article.getId());
        if (stored == null || Objects.equals(stored.getDeleted(), YesOrNoEnum.YES.getCode())) {
            throw ExceptionUtil.of(StatusEnum.ARTICLE_NOT_EXISTS, article.getId());
        }
        // 后台管理入口以 null 传入作者，普通 Web 和小程序入口只允许作者保存。
        if (author != null && !Objects.equals(stored.getUserId(), author)) {
            throw ExceptionUtil.of(StatusEnum.FORBID_ERROR_MIXED, "请确认文章是否属于您!");
        }
        contentSlugService.requireUnchangedArticleSlug(stored.getUrlSlug(), req.getUrlSlug());
        article.setUrlSlug(stored.getUrlSlug());
        article.setUserId(stored.getUserId());
        if (req.getReadType() == null) {
            article.setReadType(stored.getReadType());
        }
        if (Objects.equals(stored.getReadType(), ArticleReadTypeEnum.PAY_READ.getType())
                && Objects.equals(article.getReadType(), stored.getReadType())) {
            if (req.getPayAmount() == null) {
                article.setPayAmount(stored.getPayAmount());
            }
            if (StringUtils.isBlank(req.getPayWay())) {
                article.setPayWay(stored.getPayWay());
            }
        }
    }

    /**
     * 新建文章
     *
     * @param article
     * @param content
     * @param tags
     * @return
     */
    private Long insertArticle(ArticleDO article, String suppliedSlug, String content, Set<Long> tags) {
        // article + article_detail + tag  三张表的数据变更
        if (needToReview(article)) {
            // 非白名单中的作者发布文章需要进行审核
            article.setStatus(PushStatusEnum.REVIEW.getCode());
        }

        // 让现有 AUTO_INCREMENT 主键分配 ID，Slug 与文章同事务提交。
        article.setId(null);
        article.setUrlSlug("");
        if (!articleDao.save(article) || article.getId() == null) {
            throw new IllegalStateException("Could not insert article");
        }
        Long articleId = article.getId();
        contentSlugService.assignArticleSlug(article, suppliedSlug);

        // 2. 保存文章内容
        articleDao.saveArticleContent(articleId, content);

        // 3. 保存文章标签
        articleTagDao.batchSave(articleId, tags);

        // 发布文章，阅读计数+1
        userFootService.saveOrUpdateUserFoot(DocumentTypeEnum.ARTICLE, articleId, article.getUserId(), article.getUserId(), OperateTypeEnum.READ);

        // todo 事件发布这里可以进行优化，一次发送多个事件？ 或者借助bit知识点来表示多种事件状态
        // 发布文章创建事件
        SpringUtil.publishEvent(new ArticleMsgEvent<>(this, ArticleEventEnum.CREATE, article));
        // 文章直接上线时，发布上线事件
        if (Objects.equals(article.getStatus(), PushStatusEnum.ONLINE.getCode())) {
            SpringUtil.publishEvent(new ArticleMsgEvent<>(this, ArticleEventEnum.ONLINE, article));
        } else if (Objects.equals(article.getStatus(), PushStatusEnum.REVIEW.getCode())) {
            SpringUtil.publishEvent(new ArticleMsgEvent<>(this, ArticleEventEnum.REVIEW, article));
        }
        return articleId;
    }

    /**
     * 更新文章
     *
     * @param article
     * @param content
     * @param tags
     * @return
     */
    private Long updateArticle(ArticleDO article, String content, Set<Long> tags) {
        // fixme 待补充文章的历史版本支持：若文章处于审核状态，则直接更新上一条记录；否则新插入一条记录
        boolean review = article.getStatus().equals(PushStatusEnum.REVIEW.getCode());
        if (needToReview(article)) {
            article.setStatus(PushStatusEnum.REVIEW.getCode());
        }
        // 更新文章
        article.setUpdateTime(new Date());
        articleDao.updateById(article);

        // 更新内容
        articleDao.updateArticleContent(article.getId(), content, review);

        // 标签更新
        if (tags != null && !tags.isEmpty()) {
            articleTagDao.updateTags(article.getId(), tags);
        }

        // 发布文章待审核事件
        if (article.getStatus() == PushStatusEnum.ONLINE.getCode()) {
            // 修改之后依然直接上线 （对于白名单作者而言）
            SpringUtil.publishEvent(new ArticleMsgEvent<>(this, ArticleEventEnum.ONLINE, article));
        } else if (review) {
            // 非白名单作者，修改再审核中的文章，依然是待审核状态
            SpringUtil.publishEvent(new ArticleMsgEvent<>(this, ArticleEventEnum.REVIEW, article));
        }
        return article.getId();
    }


    /**
     * 删除文章
     *
     * @param articleId
     */
    @Override
    public void deleteArticle(Long articleId, Long loginUserId) {
        ArticleDO dto = articleDao.getById(articleId);
        if (dto != null && !Objects.equals(dto.getUserId(), loginUserId)) {
            // 没有权限
            throw ExceptionUtil.of(StatusEnum.FORBID_ERROR_MIXED, "请确认文章是否属于您!");
        }

        if (dto != null && dto.getDeleted() != YesOrNoEnum.YES.getCode()) {
            dto.setDeleted(YesOrNoEnum.YES.getCode());
            articleDao.updateById(dto);

            // 发布文章删除事件
            SpringUtil.publishEvent(new ArticleMsgEvent<>(this, ArticleEventEnum.DELETE, dto));
        }
    }


    /**
     * 非白名单的用户，发布的文章需要先进行审核
     *
     * @param article
     * @return
     */
    private boolean needToReview(ArticleDO article) {
        return article.getStatus() == PushStatusEnum.ONLINE.getCode() && !canBypassArticlePublishModeration(article.getUserId());
    }

    private void recordSensitiveHits(String title, String summary, String content) {
        StringBuilder builder = new StringBuilder();
        appendIfPresent(builder, title);
        appendIfPresent(builder, summary);
        appendIfPresent(builder, content);
        if (builder.length() > 0) {
            sensitiveService.contains(builder.toString());
        }
    }

    private void appendIfPresent(StringBuilder builder, String text) {
        if (text == null || text.isEmpty()) {
            return;
        }
        if (builder.length() > 0) {
            builder.append('\n');
        }
        builder.append(text);
    }

    /**
     * 管理员、运营和文章发布白名单作者，统一豁免发布审核与敏感词拦截。
     *
     * @param authorId 作者id
     * @return true 表示可直接发布
     */
    private boolean canBypassArticlePublishModeration(Long authorId) {
        ReqInfoContext.ReqInfo reqInfo = ReqInfoContext.getReqInfo();
        BaseUserInfoDTO user = reqInfo == null ? null : reqInfo.getUser();
        if (user != null && UserRole.hasAdminPermission(user.getRole())) {
            return true;
        }
        return authorId != null && articleWhiteListService.authorInArticleWhiteList(authorId);
    }
}
