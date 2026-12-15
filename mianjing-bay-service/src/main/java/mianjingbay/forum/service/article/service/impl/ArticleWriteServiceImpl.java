package mianjingbay.forum.service.article.service.impl;

import mianjingbay.forum.service.article.service.ArticleAccess;
import mianjingbay.forum.api.model.context.ReqInfoContext;
import mianjingbay.forum.api.model.enums.*;
import mianjingbay.forum.service.article.service.ArticleLifecycle;
import mianjingbay.forum.api.model.exception.ExceptionUtil;
import mianjingbay.forum.api.model.vo.article.ArticlePostReq;
import mianjingbay.forum.api.model.vo.constants.StatusEnum;
import mianjingbay.forum.api.model.vo.user.dto.BaseUserInfoDTO;
import mianjingbay.forum.core.permission.UserRole;
import mianjingbay.forum.core.senstive.SensitiveService;
import mianjingbay.forum.core.util.NumUtil;
import org.springframework.transaction.annotation.Transactional;
import mianjingbay.forum.service.article.conveter.ArticleConverter;
import mianjingbay.forum.service.article.repository.dao.ArticleDao;
import mianjingbay.forum.service.article.repository.dao.ArticleTagDao;
import mianjingbay.forum.service.article.repository.entity.ArticleDO;
import mianjingbay.forum.service.article.service.ArticleWriteService;
import mianjingbay.forum.service.article.service.ColumnSettingService;
import mianjingbay.forum.service.article.service.ContentSlugService;
import mianjingbay.forum.service.image.service.ImageService;
import mianjingbay.forum.service.experience.repository.mapper.ExperienceMetaMapper;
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

    @Autowired
    private ExperienceMetaMapper experienceMetaMapper;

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
        if (!NumUtil.nullOrZero(req.getArticleId())
                && experienceMetaMapper.selectById(req.getArticleId()) != null) {
            throw ExceptionUtil.of(StatusEnum.ILLEGAL_ARGUMENTS_MIXED, "该文章是结构化面经，请使用面经编辑入口");
        }
        return saveArticleInternal(req, author);
    }

    @Override
    public Long saveExperienceArticle(ArticlePostReq req, Long author) {
        return saveArticleInternal(req, author);
    }

    private Long saveArticleInternal(ArticlePostReq req, Long author) {
        if (req.deleted() || (req.getStatus() != null && PushStatusEnum.formCode(req.getStatus()).getCode() != req.getStatus())
                || (req.getReadType() != null && ArticleReadTypeEnum.typeOf(req.getReadType()) == null)) {
            throw ExceptionUtil.of(StatusEnum.ILLEGAL_ARGUMENTS_MIXED, "文章状态或阅读方式无效");
        }
        ArticleDO article = ArticleConverter.toArticleDo(req, author);
        if (author != null && !ArticleAccess.isManager()) {
            // 前台只表达保存或提交意图，不能以后台 status 覆盖状态流转。
            article.setStatus(req.pushStatus().getCode());
        }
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
                    ArticleDO stored = keepArticleIdentity(article, req, author);
                    articleId = updateArticle(stored, article, content, req.getTagIds());
                    log.info("文章更新成功！ title={}", article.getTitle());
                }
                if (!NumUtil.nullOrZero(req.getColumnId())) {
                    // 更新文章对应的专栏信息
                    columnSettingService.saveColumnArticle(articleId, req.getColumnId());
                }
                return articleId;
            }
        });
    }

    private ArticleDO keepArticleIdentity(ArticleDO article, ArticlePostReq req, Long author) {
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
        article.setPublishedOnce(stored.getPublishedOnce());
        article.setReviewRequired(ArticleLifecycle.requiresReview(stored));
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
        return stored;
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
        article.setPublishedOnce(false);
        article.setReviewRequired(false);
        ArticleEventEnum event = ArticleLifecycle.transition(article, null);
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

        // 发布文章创建事件
        ArticleLifecycle.afterCommit(ArticleEventEnum.CREATE, article);
        ArticleLifecycle.afterCommit(event, article);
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
    private Long updateArticle(ArticleDO stored, ArticleDO article, String content, Set<Long> tags) {
        boolean editingReview = stored.getStatus() == PushStatusEnum.REVIEW.getCode();
        if (needToReview(article) || (article.getStatus() == PushStatusEnum.ONLINE.getCode()
                && Boolean.TRUE.equals(article.getReviewRequired()))) {
            article.setStatus(PushStatusEnum.REVIEW.getCode());
        }
        ArticleEventEnum event = ArticleLifecycle.transition(article, stored.getStatus());
        // 更新文章
        article.setUpdateTime(new Date());
        articleDao.updateById(article);

        // 更新内容
        articleDao.updateArticleContent(article.getId(), content, editingReview);

        // 标签更新
        if (tags != null && !tags.isEmpty()) {
            articleTagDao.updateTags(article.getId(), tags);
        }

        ArticleLifecycle.afterCommit(event, article);
        return article.getId();
    }


    /**
     * 删除文章
     *
     * @param articleId
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteArticle(Long articleId, Long loginUserId) {
        ArticleDO dto = articleDao.getByIdForUpdate(articleId);
        if (dto != null && experienceMetaMapper.selectById(articleId) != null) {
            throw ExceptionUtil.of(StatusEnum.ILLEGAL_ARGUMENTS_MIXED, "结构化面经请在面经管理入口删除");
        }
        if (dto != null && !Objects.equals(dto.getUserId(), loginUserId)) {
            // 没有权限
            throw ExceptionUtil.of(StatusEnum.FORBID_ERROR_MIXED, "请确认文章是否属于您!");
        }

        if (dto != null && dto.getDeleted() != YesOrNoEnum.YES.getCode()) {
            dto.setDeleted(YesOrNoEnum.YES.getCode());
            articleDao.updateById(dto);

            // 发布文章删除事件
            ArticleLifecycle.afterCommit(ArticleEventEnum.DELETE, dto);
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
