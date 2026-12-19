package mianjingbay.forum.service.experience.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import mianjingbay.forum.api.model.enums.ArticleEventEnum;
import mianjingbay.forum.api.model.enums.ArticleReadTypeEnum;
import mianjingbay.forum.api.model.enums.ArticleTypeEnum;
import mianjingbay.forum.api.model.enums.PushStatusEnum;
import mianjingbay.forum.api.model.enums.SourceTypeEnum;
import mianjingbay.forum.api.model.enums.YesOrNoEnum;
import mianjingbay.forum.api.model.exception.ExceptionUtil;
import mianjingbay.forum.api.model.vo.constants.StatusEnum;
import mianjingbay.forum.api.model.vo.experience.ExperienceMetaReq;
import mianjingbay.forum.api.model.vo.experience.ExperiencePostReq;
import mianjingbay.forum.api.model.vo.experience.ExperienceReviewReq;
import mianjingbay.forum.api.model.vo.experience.ExperienceRoundReq;
import mianjingbay.forum.service.article.repository.dao.ArticleDao;
import mianjingbay.forum.service.article.repository.dao.ArticleTagDao;
import mianjingbay.forum.service.article.repository.entity.ArticleDO;
import mianjingbay.forum.service.article.repository.entity.ArticleDetailDO;
import mianjingbay.forum.service.article.repository.entity.ArticleTagDO;
import mianjingbay.forum.service.article.service.ArticleLifecycle;
import mianjingbay.forum.service.article.service.ArticleWriteService;
import mianjingbay.forum.service.experience.repository.entity.CompanyDO;
import mianjingbay.forum.service.experience.repository.entity.ExperienceMetaDO;
import mianjingbay.forum.service.experience.repository.entity.ExperienceRoundDO;
import mianjingbay.forum.service.experience.repository.entity.JobPositionDO;
import mianjingbay.forum.service.experience.repository.mapper.CompanyMapper;
import mianjingbay.forum.service.experience.repository.mapper.ExperienceMetaMapper;
import mianjingbay.forum.service.experience.repository.mapper.ExperienceRoundMapper;
import mianjingbay.forum.service.experience.repository.mapper.JobPositionMapper;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 面经写侧统一入口：外层事务同时覆盖文章、元数据、轮次及版本。
 *
 * 锁顺序固定为 article -> experience_meta。文章写入服务不自行提交新事务，
 * 因而任一业务校验或最后一轮写入失败都会回滚整笔面经写入。
 */
@Service
public class ExperienceWriteService {
    private static final int MAX_ROUNDS = 50;

    private final ArticleDao articleDao;
    private final ArticleTagDao articleTagDao;
    private final ArticleWriteService articleWriteService;
    private final ExperienceMetaMapper metaMapper;
    private final ExperienceRoundMapper roundMapper;
    private final CompanyMapper companyMapper;
    private final JobPositionMapper jobPositionMapper;
    private final ExperienceSearchOutboxService searchOutbox;
    private final ExperiencePublishEventService publishEvents;

    public ExperienceWriteService(ArticleDao articleDao, ArticleTagDao articleTagDao,
                                  ArticleWriteService articleWriteService,
                                  ExperienceMetaMapper metaMapper, ExperienceRoundMapper roundMapper,
                                  CompanyMapper companyMapper, JobPositionMapper jobPositionMapper,
                                  ExperienceSearchOutboxService searchOutbox,
                                  ExperiencePublishEventService publishEvents) {
        this.articleDao = articleDao;
        this.articleTagDao = articleTagDao;
        this.articleWriteService = articleWriteService;
        this.metaMapper = metaMapper;
        this.roundMapper = roundMapper;
        this.companyMapper = companyMapper;
        this.jobPositionMapper = jobPositionMapper;
        this.searchOutbox = searchOutbox;
        this.publishEvents = publishEvents;
    }

    public boolean isExperience(Long articleId) {
        return articleId != null && metaMapper.selectById(articleId) != null;
    }

    @Transactional(rollbackFor = Exception.class)
    public Long save(ExperiencePostReq req, Long authorId) {
        if (authorId == null) {
            throw invalid("请先登录后编辑面经");
        }
        if (req == null) {
            throw invalid("面经内容不能为空");
        }
        String action = normalizeAction(req.getActionType());
        boolean creating = req.getArticleId() == null || req.getArticleId() == 0;
        if (creating) {
            req.setArticleId(null);
            req.setExpectedVersion(null);
        } else if (req.getExperience() == null) {
            throw invalid("修改面经时必须提交完整结构化信息");
        }
        normalizeArticle(req, action);
        ExperienceMetaDO meta = normalizeMeta(req.getExperience());
        List<ExperienceRoundDO> rounds = normalizeRounds(req.getRounds());
        if (creating) {
            return create(req, meta, rounds, authorId, action);
        }
        return update(req, meta, rounds, authorId, action);
    }

    private Long create(ExperiencePostReq req, ExperienceMetaDO meta, List<ExperienceRoundDO> rounds,
                        Long authorId, String action) {
        validateAssociations(meta, null);
        validateDictionary(req.getCategoryId(), req.getTagIds());
        if ("post".equals(action)) {
            requireComplete(meta, rounds);
        }
        Long articleId = articleWriteService.saveExperienceArticle(req, authorId);
        meta.setArticleId(articleId);
        meta.setVersion(1L);
        metaMapper.insert(meta);
        insertRounds(articleId, rounds);
        searchOutbox.enqueue(articleId, 1L);
        if (isOnline(articleId)) {
            metaMapper.markFirstPublished(articleId);
            publishEvents.enqueueFirstPublish(articleId);
        }
        return articleId;
    }

    private Long update(ExperiencePostReq req, ExperienceMetaDO meta, List<ExperienceRoundDO> rounds,
                        Long authorId, String action) {
        ArticleDO stored = articleDao.getByIdForUpdate(req.getArticleId());
        if (stored == null || !Objects.equals(stored.getDeleted(), YesOrNoEnum.NO.getCode())) {
            throw ExceptionUtil.of(StatusEnum.EXPERIENCE_NOT_FOUND, req.getArticleId());
        }
        if (!Objects.equals(stored.getUserId(), authorId)) {
            throw ExceptionUtil.of(StatusEnum.FORBID_ERROR_MIXED, "请确认面经是否属于您");
        }
        ExperienceMetaDO existing = metaMapper.selectForUpdate(req.getArticleId());
        if (existing == null) {
            throw invalid("普通文章不能在此转换为面经");
        }
        checkVersion(existing, req.getExpectedVersion());
        validateAssociations(meta, existing);
        validateDictionary(req.getCategoryId(), req.getTagIds());
        if ("post".equals(action)) {
            requireComplete(meta, rounds);
        }

        Long articleId = articleWriteService.saveExperienceArticle(req, authorId);
        meta.setArticleId(articleId);
        if (metaMapper.updateFieldsAndIncrementVersion(meta) != 1) {
            throw new IllegalStateException("面经元数据更新失败");
        }
        roundMapper.delete(Wrappers.<ExperienceRoundDO>lambdaQuery()
                .eq(ExperienceRoundDO::getArticleId, articleId));
        insertRounds(articleId, rounds);
        searchOutbox.enqueue(articleId, existing.getVersion() + 1);
        if (isOnline(articleId)) {
            metaMapper.markFirstPublished(articleId);
            if (!Boolean.TRUE.equals(stored.getPublishedOnce())) {
                publishEvents.enqueueFirstPublish(articleId);
            }
        }
        return articleId;
    }

    /** 后台审核、上下架与退回审核。所有动作都携带客户端看到的业务版本。 */
    @Transactional(rollbackFor = Exception.class)
    public void decide(ExperienceReviewReq req) {
        if (req == null || req.getArticleId() == null) {
            throw invalid("面经文章ID不能为空");
        }
        String action = StringUtils.trimToEmpty(req.getAction()).toLowerCase();
        int target;
        if ("approve".equals(action)) {
            target = PushStatusEnum.ONLINE.getCode();
        } else if ("offline".equals(action)) {
            target = PushStatusEnum.OFFLINE.getCode();
        } else if ("review".equals(action)) {
            target = PushStatusEnum.REVIEW.getCode();
        } else {
            throw invalid("审核动作无效");
        }

        ArticleDO article = articleDao.getByIdForUpdate(req.getArticleId());
        ExperienceMetaDO meta = metaMapper.selectForUpdate(req.getArticleId());
        if (article == null || !Objects.equals(article.getDeleted(), YesOrNoEnum.NO.getCode()) || meta == null) {
            throw ExceptionUtil.of(StatusEnum.EXPERIENCE_NOT_FOUND, req.getArticleId());
        }
        checkVersion(meta, req.getExpectedVersion());
        if (target == PushStatusEnum.ONLINE.getCode()) {
            requireComplete(meta, listRounds(req.getArticleId()));
            Set<Long> tags = new HashSet<>();
            for (ArticleTagDO tag : articleTagDao.listArticleTags(article.getId())) tags.add(tag.getTagId());
            validateDictionary(article.getCategoryId(), tags);
            if (Objects.equals(article.getStatus(), target)) {
                // 重复通过同一已上线版本不应重复触发首次上线或产生新版本。
                return;
            }
        }

        Integer previous = article.getStatus();
        article.setStatus(target);
        if (target != PushStatusEnum.ONLINE.getCode()) {
            article.setReviewRequired(true);
        }
        ArticleEventEnum event = ArticleLifecycle.transition(article, previous);
        articleDao.updateById(article);
        if (target == PushStatusEnum.ONLINE.getCode()) {
            metaMapper.markFirstPublished(article.getId());
            if (event == ArticleEventEnum.ONLINE) {
                publishEvents.enqueueFirstPublish(article.getId());
            }
        }
        metaMapper.incrementVersion(article.getId());
        searchOutbox.enqueue(article.getId(), meta.getVersion() + 1);
        ArticleLifecycle.afterCommit(event, article);
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteByAuthor(Long articleId, Long expectedVersion, Long authorId) {
        delete(articleId, expectedVersion, authorId, false);
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteByAdmin(Long articleId, Long expectedVersion) {
        delete(articleId, expectedVersion, null, true);
    }

    private void delete(Long articleId, Long expectedVersion, Long actorId, boolean admin) {
        if (articleId == null) {
            throw invalid("面经文章ID不能为空");
        }
        ArticleDO article = articleDao.getByIdForUpdate(articleId);
        ExperienceMetaDO meta = metaMapper.selectForUpdate(articleId);
        if (article == null || !Objects.equals(article.getDeleted(), YesOrNoEnum.NO.getCode()) || meta == null) {
            throw ExceptionUtil.of(StatusEnum.EXPERIENCE_NOT_FOUND, articleId);
        }
        checkVersion(meta, expectedVersion);
        if (!admin && !Objects.equals(article.getUserId(), actorId)) {
            throw ExceptionUtil.of(StatusEnum.FORBID_ERROR_MIXED, "请确认面经是否属于您");
        }
        article.setDeleted(YesOrNoEnum.YES.getCode());
        articleDao.updateById(article);
        metaMapper.incrementVersion(articleId);
        searchOutbox.enqueue(articleId, meta.getVersion() + 1);
        ArticleLifecycle.afterCommit(ArticleEventEnum.DELETE, article);
    }

    /**
     * 小程序“发布草稿”入口：不伪造空元数据，使用当前已保存的结构化版本送审。
     */
    @Transactional(rollbackFor = Exception.class)
    public void submitExistingDraft(Long articleId, Long authorId) {
        ArticleDO stored = articleDao.getByIdForUpdate(articleId);
        ExperienceMetaDO meta = metaMapper.selectForUpdate(articleId);
        if (authorId == null || stored == null || meta == null
                || !Objects.equals(stored.getDeleted(), YesOrNoEnum.NO.getCode())) {
            throw ExceptionUtil.of(StatusEnum.EXPERIENCE_NOT_FOUND, articleId);
        }
        if (!Objects.equals(stored.getUserId(), authorId)) {
            throw ExceptionUtil.of(StatusEnum.FORBID_ERROR_MIXED, "请确认面经是否属于您");
        }
        if (!Objects.equals(stored.getStatus(), PushStatusEnum.OFFLINE.getCode())) {
            throw ExceptionUtil.of(StatusEnum.EXPERIENCE_INVALID_STATE, "只有草稿可以发布");
        }
        ArticleDetailDO detail = articleDao.findLatestDetail(articleId);
        List<ArticleTagDO> tagRows = articleTagDao.listArticleTags(articleId);
        Set<Long> tagIds = new HashSet<>();
        for (ArticleTagDO tag : tagRows) {
            tagIds.add(tag.getTagId());
        }
        ExperiencePostReq req = new ExperiencePostReq();
        req.setArticleId(articleId);
        req.setExpectedVersion(meta.getVersion());
        req.setTitle(stored.getTitle());
        req.setShortTitle(stored.getShortTitle());
        req.setSummary(stored.getSummary());
        req.setCover(stored.getPicture());
        req.setSourceUrl(stored.getSourceUrl());
        req.setUrlSlug(stored.getUrlSlug());
        req.setCategoryId(stored.getCategoryId());
        req.setTagIds(tagIds);
        req.setContent(detail.getContent());
        req.setSource(stored.getSource());
        req.setArticleType(ArticleTypeEnum.BLOG.name());
        req.setReadType(ArticleReadTypeEnum.NORMAL.getType());
        req.setActionType("post");
        req.setExperience(toMetaReq(meta));
        List<ExperienceRoundReq> roundReqs = new ArrayList<>();
        for (ExperienceRoundDO round : listRounds(articleId)) {
            ExperienceRoundReq roundReq = new ExperienceRoundReq();
            roundReq.setStageCode(round.getStageCode());
            roundReq.setRoundResult(round.getRoundResult());
            roundReqs.add(roundReq);
        }
        req.setRounds(roundReqs);
        // 已在事务和数据行锁中，版本由服务端从当前记录取得。
        saveExisting(req, authorId, "post");
    }

    private Long saveExisting(ExperiencePostReq req, Long authorId, String action) {
        normalizeArticle(req, action);
        ExperienceMetaDO meta = normalizeMeta(req.getExperience());
        List<ExperienceRoundDO> rounds = normalizeRounds(req.getRounds());
        return update(req, meta, rounds, authorId, action);
    }

    private ExperienceMetaReq toMetaReq(ExperienceMetaDO meta) {
        ExperienceMetaReq req = new ExperienceMetaReq();
        req.setCompanyId(meta.getCompanyId());
        req.setJobPositionId(meta.getJobPositionId());
        req.setRecruitType(meta.getRecruitType());
        req.setBatchYear(meta.getBatchYear());
        req.setSeason(meta.getSeason());
        req.setOverallResult(meta.getOverallResult());
        req.setDifficulty(meta.getDifficulty());
        return req;
    }

    private String normalizeAction(String action) {
        String normalized = StringUtils.trimToEmpty(action).toLowerCase();
        if (!"save".equals(normalized) && !"post".equals(normalized)) {
            throw invalid("操作只能是保存草稿或提交发布");
        }
        return normalized;
    }

    private void normalizeArticle(ExperiencePostReq req, String action) {
        if (req.getTitle() == null || req.getTitle().trim().isEmpty() || req.getTitle().trim().length() > 120) {
            throw invalid("标题不能为空且不能超过 120 个字符");
        }
        req.setTitle(req.getTitle().trim());
        if (req.getShortTitle() == null) {
            req.setShortTitle("");
        } else if (req.getShortTitle().length() > 120) {
            throw invalid("短标题不能超过 120 个字符");
        }
        if (req.getSummary() == null) {
            req.setSummary("");
        } else if (req.getSummary().length() > 300) {
            throw invalid("摘要不能超过 300 个字符");
        }
        if (StringUtils.isBlank(req.getContent())) {
            throw invalid("面经正文不能为空");
        }
        if (req.getCategoryId() == null || req.getCategoryId() <= 0) {
            throw invalid("请选择文章分类");
        }
        if (req.getTagIds() == null || req.getTagIds().isEmpty()
                || req.getTagIds().size() > 3 || req.getTagIds().contains(null)) {
            throw invalid("请选择 1 到 3 个技术标签");
        }
        if (req.getColumnId() != null) {
            throw invalid("结构化面经首版不挂载专栏");
        }
        req.setCover(req.getCover() == null ? "" : req.getCover());
        req.setSourceUrl(req.getSourceUrl() == null ? "" : req.getSourceUrl());
        req.setUrlSlug(req.getUrlSlug() == null ? "" : req.getUrlSlug());
        req.setArticleType(ArticleTypeEnum.BLOG.name());
        req.setSource(req.getSource() == null ? SourceTypeEnum.ORIGINAL.getCode() : req.getSource());
        req.setReadType(ArticleReadTypeEnum.NORMAL.getType());
        req.setPayAmount(null);
        req.setPayWay(null);
        req.setStatus("post".equals(action) ? PushStatusEnum.ONLINE.getCode() : PushStatusEnum.OFFLINE.getCode());
    }

    private ExperienceMetaDO normalizeMeta(ExperienceMetaReq input) {
        ExperienceMetaDO meta = new ExperienceMetaDO();
        if (input == null) {
            return meta;
        }
        meta.setCompanyId(input.getCompanyId());
        meta.setJobPositionId(input.getJobPositionId());
        meta.setRecruitType(ExperienceReadService.EnumChecks.recruitType(input.getRecruitType()));
        meta.setBatchYear(input.getBatchYear());
        meta.setSeason(ExperienceReadService.EnumChecks.season(input.getSeason()));
        meta.setOverallResult(ExperienceReadService.EnumChecks.result(input.getOverallResult()));
        meta.setDifficulty(input.getDifficulty());
        if (meta.getCompanyId() != null && meta.getCompanyId() <= 0
                || meta.getJobPositionId() != null && meta.getJobPositionId() <= 0) {
            throw invalid("公司和岗位选择无效");
        }
        if (meta.getBatchYear() != null && (meta.getBatchYear() < 2000 || meta.getBatchYear() > 2100)) {
            throw invalid("批次年份须在 2000 到 2100 之间");
        }
        if (meta.getDifficulty() != null && (meta.getDifficulty() < 1 || meta.getDifficulty() > 5)) {
            throw invalid("难度须为 1 到 5");
        }
        return meta;
    }

    private List<ExperienceRoundDO> normalizeRounds(List<ExperienceRoundReq> input) {
        List<ExperienceRoundDO> result = new ArrayList<>();
        if (input == null) {
            return result;
        }
        if (input.size() > MAX_ROUNDS) {
            throw invalid("面试轮次不能超过 " + MAX_ROUNDS + " 轮");
        }
        Map<String, Integer> stageOrders = new HashMap<>();
        for (int i = 0; i < input.size(); i++) {
            ExperienceRoundReq req = input.get(i);
            if (req == null) {
                throw invalid("面试轮次不能为空");
            }
            String stage = ExperienceReadService.EnumChecks.stage(req.getStageCode());
            if (stage == null) {
                throw invalid("每轮面试都必须选择阶段");
            }
            String roundResult = ExperienceReadService.EnumChecks.result(req.getRoundResult());
            int stageOrder = stageOrders.getOrDefault(stage, 0) + 1;
            stageOrders.put(stage, stageOrder);
            ExperienceRoundDO row = new ExperienceRoundDO();
            row.setDisplayOrder(i + 1);
            row.setStageCode(stage);
            row.setStageOrder(stageOrder);
            row.setRoundResult(roundResult);
            result.add(row);
        }
        return result;
    }

    private void requireComplete(ExperienceMetaDO meta, List<ExperienceRoundDO> rounds) {
        boolean complete = meta.getCompanyId() != null && meta.getJobPositionId() != null
                && meta.getRecruitType() != null && meta.getBatchYear() != null
                && meta.getSeason() != null && meta.getOverallResult() != null
                && meta.getDifficulty() != null && rounds != null && !rounds.isEmpty();
        if (!complete) {
            throw invalid("提交审核前请补全公司、岗位、招聘类型、批次、结果、难度和至少一轮面试");
        }
    }

    private void validateDictionary(Long category, Set<Long> tags) {
        if (category == null || !category.equals(metaMapper.activeCategory(category))) {
            throw invalid("分类不存在或已停用，请重新选择");
        }
        if (tags == null || tags.isEmpty() || tags.size() > 3 || metaMapper.activeTags(tags).size() != tags.size()) {
            throw invalid("请选择 1 到 3 个有效的技术标签");
        }
    }

    private void validateAssociations(ExperienceMetaDO meta, ExperienceMetaDO existing) {
        if (meta.getCompanyId() != null) {
            CompanyDO company = companyMapper.selectById(meta.getCompanyId());
            if (company == null) {
                throw invalid("所选公司不存在");
            }
            boolean unchanged = existing != null && Objects.equals(existing.getCompanyId(), meta.getCompanyId());
            if (!unchanged && !Objects.equals(company.getEnabled(), 1)) {
                throw invalid("所选公司已停用，请选择其他公司");
            }
        }
        if (meta.getJobPositionId() != null) {
            JobPositionDO position = jobPositionMapper.selectById(meta.getJobPositionId());
            if (position == null) {
                throw invalid("所选岗位不存在");
            }
            boolean unchanged = existing != null && Objects.equals(existing.getJobPositionId(), meta.getJobPositionId());
            if (!unchanged && !Objects.equals(position.getEnabled(), 1)) {
                throw invalid("所选岗位已停用，请选择其他岗位");
            }
        }
    }

    private void insertRounds(Long articleId, List<ExperienceRoundDO> rounds) {
        for (ExperienceRoundDO round : rounds) {
            round.setId(null);
            round.setArticleId(articleId);
            roundMapper.insert(round);
        }
    }

    private List<ExperienceRoundDO> listRounds(Long articleId) {
        return roundMapper.selectList(Wrappers.<ExperienceRoundDO>lambdaQuery()
                .eq(ExperienceRoundDO::getArticleId, articleId)
                .orderByAsc(ExperienceRoundDO::getDisplayOrder));
    }

    private boolean isOnline(Long articleId) {
        ArticleDO current = articleDao.getById(articleId);
        return current != null && Objects.equals(current.getStatus(), PushStatusEnum.ONLINE.getCode());
    }

    private void checkVersion(ExperienceMetaDO meta, Long expectedVersion) {
        if (expectedVersion == null) {
            throw invalid("缺少面经版本号，请刷新页面后重试");
        }
        if (!Objects.equals(meta.getVersion(), expectedVersion)) {
            throw ExceptionUtil.of(StatusEnum.EXPERIENCE_VERSION_CONFLICT);
        }
    }

    private RuntimeException invalid(String message) {
        return ExceptionUtil.of(StatusEnum.ILLEGAL_ARGUMENTS_MIXED, message);
    }
}
