package mianjingbay.forum.service.experience.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import mianjingbay.forum.api.model.enums.experience.ExperienceRecruitTypeEnum;
import mianjingbay.forum.api.model.enums.experience.ExperienceResultEnum;
import mianjingbay.forum.api.model.enums.experience.ExperienceRoundStageEnum;
import mianjingbay.forum.api.model.enums.experience.ExperienceSeasonEnum;
import mianjingbay.forum.api.model.enums.experience.JobCategoryEnum;
import mianjingbay.forum.api.model.exception.ExceptionUtil;
import mianjingbay.forum.api.model.vo.PageVo;
import mianjingbay.forum.api.model.vo.article.dto.TagDTO;
import mianjingbay.forum.api.model.vo.constants.StatusEnum;
import mianjingbay.forum.api.model.vo.experience.CompanyDTO;
import mianjingbay.forum.api.model.vo.experience.ExperienceAdminSearchReq;
import mianjingbay.forum.api.model.vo.experience.ExperienceCursorPageVO;
import mianjingbay.forum.api.model.vo.experience.ExperienceDetailDTO;
import mianjingbay.forum.api.model.vo.experience.ExperienceListItemDTO;
import mianjingbay.forum.api.model.vo.experience.ExperienceMetaDTO;
import mianjingbay.forum.api.model.vo.experience.ExperienceMineReq;
import mianjingbay.forum.api.model.vo.experience.ExperienceOptionDTO;
import mianjingbay.forum.api.model.vo.experience.ExperienceOptionsDTO;
import mianjingbay.forum.api.model.vo.experience.ExperienceRoundDTO;
import mianjingbay.forum.api.model.vo.experience.ExperienceSearchReq;
import mianjingbay.forum.api.model.vo.experience.JobPositionDTO;
import mianjingbay.forum.api.model.vo.user.dto.BaseUserInfoDTO;
import mianjingbay.forum.core.senstive.SensitiveService;
import mianjingbay.forum.service.article.repository.dao.ArticleTagDao;
import mianjingbay.forum.service.experience.repository.entity.CompanyDO;
import mianjingbay.forum.service.experience.repository.entity.ExperienceMetaDO;
import mianjingbay.forum.service.experience.repository.entity.ExperienceRoundDO;
import mianjingbay.forum.service.experience.repository.entity.JobPositionDO;
import mianjingbay.forum.service.experience.repository.mapper.CompanyMapper;
import mianjingbay.forum.service.experience.repository.mapper.ExperienceMetaMapper;
import mianjingbay.forum.service.experience.repository.mapper.ExperienceRoundMapper;
import mianjingbay.forum.service.experience.repository.mapper.JobPositionMapper;
import mianjingbay.forum.service.experience.support.ExperienceCursorCodec;
import mianjingbay.forum.service.sensitive.service.SensitiveBypassService;
import mianjingbay.forum.service.user.service.UserService;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

@Service
public class ExperienceReadService {
    private static final int DEFAULT_PAGE_SIZE = 10;
    private static final int MAX_PAGE_SIZE = 50;

    private final ExperienceMetaMapper metaMapper;
    private final ExperienceRoundMapper roundMapper;
    private final CompanyMapper companyMapper;
    private final JobPositionMapper jobPositionMapper;
    private final CompanyService companyService;
    private final JobPositionService jobPositionService;
    private final ArticleTagDao articleTagDao;
    private final UserService userService;
    private final SensitiveService sensitiveService;
    private final SensitiveBypassService sensitiveBypassService;

    public ExperienceReadService(ExperienceMetaMapper metaMapper, ExperienceRoundMapper roundMapper,
                                 CompanyMapper companyMapper, JobPositionMapper jobPositionMapper,
                                 CompanyService companyService, JobPositionService jobPositionService,
                                 ArticleTagDao articleTagDao, UserService userService,
                                 SensitiveService sensitiveService, SensitiveBypassService sensitiveBypassService) {
        this.metaMapper = metaMapper;
        this.roundMapper = roundMapper;
        this.companyMapper = companyMapper;
        this.jobPositionMapper = jobPositionMapper;
        this.companyService = companyService;
        this.jobPositionService = jobPositionService;
        this.articleTagDao = articleTagDao;
        this.userService = userService;
        this.sensitiveService = sensitiveService;
        this.sensitiveBypassService = sensitiveBypassService;
    }

    @Transactional(readOnly = true)
    public ExperienceCursorPageVO search(ExperienceSearchReq req) {
        ExperienceSearchReq query = normalizeSearch(req);
        int size = pageSize(query.getSize());
        ExperienceCursorCodec.Cursor cursor = StringUtils.isBlank(query.getCursor())
                ? null : ExperienceCursorCodec.decode(query.getCursor());
        List<ExperienceListItemDTO> rows = metaMapper.listPublic(query,
                cursor == null ? null : cursor.getTime(), cursor == null ? null : cursor.getId(), size + 1);
        boolean hasMore = rows.size() > size;
        if (hasMore) {
            rows = new ArrayList<>(rows.subList(0, size));
        }
        long total = metaMapper.countPublic(query);
        fillCards(rows);
        String next = hasMore && !rows.isEmpty()
                ? ExperienceCursorCodec.encode(rows.get(rows.size() - 1).getFirstPublishedAt(),
                rows.get(rows.size() - 1).getArticleId()) : null;
        return new ExperienceCursorPageVO(rows, total, next, hasMore, size);
    }

    @Transactional(readOnly = true)
    public ExperienceCursorPageVO listMine(Long userId, ExperienceMineReq req) {
        String bucket = req == null || StringUtils.isBlank(req.getBucket())
                ? "all" : req.getBucket().trim().toLowerCase();
        if (!Arrays.asList("all", "draft", "review", "online", "offline").contains(bucket)) {
            throw invalid("我的面经筛选状态无效");
        }
        int size = pageSize(req == null ? null : req.getSize());
        ExperienceCursorCodec.Cursor cursor = req == null || StringUtils.isBlank(req.getCursor())
                ? null : ExperienceCursorCodec.decode(req.getCursor());
        List<ExperienceListItemDTO> rows = metaMapper.listMine(userId, bucket,
                cursor == null ? null : cursor.getTime(), cursor == null ? null : cursor.getId(), size + 1);
        boolean hasMore = rows.size() > size;
        if (hasMore) {
            rows = new ArrayList<>(rows.subList(0, size));
        }
        long total = metaMapper.countMine(userId, bucket);
        fillCards(rows);
        String next = hasMore && !rows.isEmpty()
                ? ExperienceCursorCodec.encode(rows.get(rows.size() - 1).getUpdatedAt(),
                rows.get(rows.size() - 1).getArticleId()) : null;
        return new ExperienceCursorPageVO(rows, total, next, hasMore, size);
    }

    @Transactional(readOnly = true)
    public PageVo<ExperienceListItemDTO> listAdmin(ExperienceAdminSearchReq req) {
        if (req == null) {
            req = new ExperienceAdminSearchReq();
        }
        Integer status = req.getStatus();
        if (status != null && (status < 0 || status > 2)) {
            throw invalid("面经状态无效");
        }
        int page = req.getPage() == null || req.getPage() < 1 ? 1 : req.getPage();
        int size = req.getSize() == null ? 20 : req.getSize();
        if (size < 1 || size > 100) {
            throw invalid("每页数量须为 1 到 100");
        }
        List<ExperienceListItemDTO> rows = metaMapper.listAdmin(status, (page - 1) * size, size);
        long total = metaMapper.countAdmin(status);
        fillCards(rows);
        return PageVo.build(rows, size, page, total);
    }

    public List<CompanyDTO> directory() {
        return metaMapper.directory(new ExperienceSearchReq());
    }

    public ExperienceOptionsDTO options() {
        ExperienceOptionsDTO options = new ExperienceOptionsDTO();
        options.setCompanies(companyService.list(true));
        options.setPositions(jobPositionService.list(true));
        options.setRecruitTypes(recruitOptions());
        options.setSeasons(seasonOptions());
        options.setResults(resultOptions());
        options.setJobCategories(jobCategoryOptions());
        List<ExperienceOptionDTO> stages = new ArrayList<>();
        for (ExperienceRoundStageEnum stage : ExperienceRoundStageEnum.values()) {
            stages.add(new ExperienceOptionDTO(stage.getCode(), stage.getLabel()));
        }
        options.setStages(stages);
        return options;
    }

    public ExperienceDetailDTO queryDetail(Long articleId) {
        if (articleId == null) {
            return null;
        }
        ExperienceMetaDO meta = metaMapper.selectById(articleId);
        if (meta == null) {
            return null;
        }
        CompanyDO company = meta.getCompanyId() == null ? null : companyMapper.selectById(meta.getCompanyId());
        JobPositionDO position = meta.getJobPositionId() == null ? null : jobPositionMapper.selectById(meta.getJobPositionId());
        ExperienceMetaDTO dto = new ExperienceMetaDTO();
        dto.setArticleId(articleId);
        dto.setRecruitType(meta.getRecruitType());
        ExperienceRecruitTypeEnum recruit = ExperienceRecruitTypeEnum.fromCode(meta.getRecruitType());
        dto.setRecruitTypeLabel(recruit == null ? null : recruit.getLabel());
        dto.setBatchYear(meta.getBatchYear());
        dto.setSeason(meta.getSeason());
        ExperienceSeasonEnum season = ExperienceSeasonEnum.fromCode(meta.getSeason());
        dto.setSeasonLabel(season == null ? null : season.getLabel());
        dto.setOverallResult(meta.getOverallResult());
        ExperienceResultEnum result = ExperienceResultEnum.fromCode(meta.getOverallResult());
        dto.setOverallResultLabel(result == null ? null : result.getLabel());
        dto.setDifficulty(meta.getDifficulty());
        dto.setFirstPublishedAt(meta.getFirstPublishedAt());
        dto.setVersion(meta.getVersion());
        dto.setCompanyId(meta.getCompanyId());
        if (company != null) {
            dto.setCompanyName(company.getCompanyName());
            dto.setCompanyEnabled(company.getEnabled() != null && company.getEnabled() == 1);
        }
        dto.setJobPositionId(meta.getJobPositionId());
        if (position != null) {
            dto.setJobPositionName(position.getPositionName());
            dto.setJobCategoryCode(position.getCategoryCode());
            JobCategoryEnum category = JobCategoryEnum.fromCode(position.getCategoryCode());
            dto.setJobCategoryLabel(category == null ? position.getCategoryCode() : category.getLabel());
            dto.setJobPositionEnabled(position.getEnabled() != null && position.getEnabled() == 1);
        }
        ExperienceDetailDTO detail = new ExperienceDetailDTO();
        detail.setMeta(dto);
        detail.setRounds(toRoundDtos(listRounds(articleId)));
        return detail;
    }

    /** Rechecks the current public rows for an ES candidate list in bounded chunks. */
    @Transactional(readOnly = true)
    public List<ExperienceListItemDTO> listPublicByIds(java.util.Collection<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return new ArrayList<>();
        }
        List<ExperienceListItemDTO> rows = new ArrayList<>();
        List<Long> all = new ArrayList<>(new LinkedHashSet<>(ids));
        for (int from = 0; from < all.size(); from += 500) {
            List<ExperienceListItemDTO> chunk = metaMapper.listPublicByIds(all.subList(from, Math.min(all.size(), from + 500)));
            fillCards(chunk);
            rows.addAll(chunk);
        }
        return rows;
    }

    private ExperienceSearchReq normalizeSearch(ExperienceSearchReq req) {
        ExperienceSearchReq query = req == null ? new ExperienceSearchReq() : req;
        query.setRecruitType(EnumChecks.recruitType(query.getRecruitType()));
        query.setSeason(EnumChecks.season(query.getSeason()));
        query.setOverallResult(EnumChecks.result(query.getOverallResult()));
        query.setRoundStage(EnumChecks.stage(query.getRoundStage()));
        query.setRoundResult(EnumChecks.result(query.getRoundResult()));
        query.setCursor(StringUtils.trimToNull(query.getCursor()));
        if (query.getCompanyId() != null && query.getCompanyId() <= 0
                || query.getJobPositionId() != null && query.getJobPositionId() <= 0) {
            throw invalid("公司和岗位筛选值无效");
        }
        if (query.getDifficulty() != null && (query.getDifficulty() < 1 || query.getDifficulty() > 5)) {
            throw invalid("难度须为 1 到 5");
        }
        if (query.getBatchYear() != null && (query.getBatchYear() < 2000 || query.getBatchYear() > 2100)) {
            throw invalid("批次年份无效");
        }
        if ((query.getRoundStage() == null) != (query.getRoundOrder() == null)) {
            throw invalid("轮次阶段和阶段内序号必须同时提供");
        }
        if (query.getRoundOrder() != null && (query.getRoundOrder() < 1 || query.getRoundOrder() > 99)) {
            throw invalid("轮次阶段内序号无效");
        }
        if (query.getRoundResult() != null && query.getRoundStage() == null) {
            throw invalid("本轮结果必须与轮次条件一起使用");
        }
        return query;
    }

    private int pageSize(Integer size) {
        int value = size == null ? DEFAULT_PAGE_SIZE : size;
        if (value < 1 || value > MAX_PAGE_SIZE) {
            throw invalid("每页数量须为 1 到 " + MAX_PAGE_SIZE);
        }
        return value;
    }

    private void fillCards(List<ExperienceListItemDTO> rows) {
        if (rows == null || rows.isEmpty()) {
            return;
        }
        Set<Long> articleIds = new LinkedHashSet<>();
        Set<Long> authorIds = new LinkedHashSet<>();
        for (ExperienceListItemDTO row : rows) {
            articleIds.add(row.getArticleId());
            authorIds.add(row.getAuthorId());
            row.setRecruitTypeLabel(recruitLabel(ExperienceRecruitTypeEnum.fromCode(row.getRecruitType())));
            row.setSeasonLabel(seasonLabel(ExperienceSeasonEnum.fromCode(row.getSeason())));
            row.setOverallResultLabel(resultLabel(ExperienceResultEnum.fromCode(row.getOverallResult())));
            row.setTags(new ArrayList<TagDTO>());
            row.setRounds(new ArrayList<ExperienceRoundDTO>());
            if (!Objects.equals(row.getReadType(), 0)) {
                row.setSummary(null);
            }
        }

        Map<Long, BaseUserInfoDTO> users = new HashMap<>();
        List<BaseUserInfoDTO> loadedUsers = userService.batchQueryBasicUserInfo(authorIds);
        if (loadedUsers != null) {
            for (BaseUserInfoDTO user : loadedUsers) {
                users.put(user.getUserId(), user);
            }
        }
        List<TagDTO> tags = articleTagDao.queryArticleTagDetails(articleIds);
        Map<Long, List<TagDTO>> tagsByArticle = new LinkedHashMap<>();
        for (TagDTO tag : tags) {
            if (tag.getArticleId() != null) {
                tagsByArticle.computeIfAbsent(tag.getArticleId(), key -> new ArrayList<>()).add(tag);
            }
        }
        List<ExperienceRoundDO> roundRows = roundMapper.selectList(Wrappers.<ExperienceRoundDO>lambdaQuery()
                .in(ExperienceRoundDO::getArticleId, articleIds)
                .orderByAsc(ExperienceRoundDO::getArticleId)
                .orderByAsc(ExperienceRoundDO::getDisplayOrder));
        Map<Long, List<ExperienceRoundDTO>> roundsByArticle = new LinkedHashMap<>();
        for (ExperienceRoundDO round : roundRows) {
            roundsByArticle.computeIfAbsent(round.getArticleId(), key -> new ArrayList<>()).add(toRoundDto(round));
        }
        for (ExperienceListItemDTO row : rows) {
            BaseUserInfoDTO author = users.get(row.getAuthorId());
            if (author != null) {
                row.setAuthorName(author.getUserName());
                row.setAuthorAvatar(author.getPhoto());
            }
            row.setTags(tagsByArticle.getOrDefault(row.getArticleId(), new ArrayList<>()));
            row.setRounds(roundsByArticle.getOrDefault(row.getArticleId(), new ArrayList<>()));
            if (!sensitiveBypassService.shouldBypassByUserId(row.getAuthorId())) {
                row.setTitle(sanitize(row.getTitle()));
                row.setShortTitle(sanitize(row.getShortTitle()));
                row.setSummary(sanitize(row.getSummary()));
            }
        }
    }

    private String sanitize(String text) {
        return text == null ? null : sensitiveService.replace(text);
    }

    private List<ExperienceRoundDO> listRounds(Long articleId) {
        return roundMapper.selectList(Wrappers.<ExperienceRoundDO>lambdaQuery()
                .eq(ExperienceRoundDO::getArticleId, articleId)
                .orderByAsc(ExperienceRoundDO::getDisplayOrder));
    }

    private List<ExperienceRoundDTO> toRoundDtos(List<ExperienceRoundDO> rows) {
        List<ExperienceRoundDTO> result = new ArrayList<>(rows.size());
        for (ExperienceRoundDO row : rows) {
            result.add(toRoundDto(row));
        }
        return result;
    }

    private ExperienceRoundDTO toRoundDto(ExperienceRoundDO row) {
        ExperienceRoundDTO dto = new ExperienceRoundDTO();
        dto.setId(row.getId());
        dto.setDisplayOrder(row.getDisplayOrder());
        dto.setStageCode(row.getStageCode());
        ExperienceRoundStageEnum stage = ExperienceRoundStageEnum.fromCode(row.getStageCode());
        dto.setStageLabel(stage == null ? row.getStageCode() : stage.getLabel());
        dto.setStageOrder(row.getStageOrder());
        dto.setRoundLabel(stage == null ? row.getStageCode() : stage.roundLabel(row.getStageOrder()));
        dto.setRoundResult(row.getRoundResult());
        ExperienceResultEnum result = ExperienceResultEnum.fromCode(row.getRoundResult());
        dto.setRoundResultLabel(result == null ? null : result.getLabel());
        return dto;
    }

    private List<ExperienceOptionDTO> recruitOptions() {
        List<ExperienceOptionDTO> result = new ArrayList<>();
        for (ExperienceRecruitTypeEnum value : ExperienceRecruitTypeEnum.values()) {
            result.add(new ExperienceOptionDTO(value.getCode(), value.getLabel()));
        }
        return result;
    }

    private List<ExperienceOptionDTO> seasonOptions() {
        List<ExperienceOptionDTO> result = new ArrayList<>();
        for (ExperienceSeasonEnum value : ExperienceSeasonEnum.values()) {
            result.add(new ExperienceOptionDTO(value.getCode(), value.getLabel()));
        }
        return result;
    }

    private List<ExperienceOptionDTO> resultOptions() {
        List<ExperienceOptionDTO> result = new ArrayList<>();
        for (ExperienceResultEnum value : ExperienceResultEnum.values()) {
            result.add(new ExperienceOptionDTO(value.getCode(), value.getLabel()));
        }
        return result;
    }

    private List<ExperienceOptionDTO> jobCategoryOptions() {
        List<ExperienceOptionDTO> result = new ArrayList<>();
        for (JobCategoryEnum value : JobCategoryEnum.values()) {
            result.add(new ExperienceOptionDTO(value.getCode(), value.getLabel()));
        }
        return result;
    }

    private String recruitLabel(ExperienceRecruitTypeEnum value) { return value == null ? null : value.getLabel(); }
    private String seasonLabel(ExperienceSeasonEnum value) { return value == null ? null : value.getLabel(); }
    private String resultLabel(ExperienceResultEnum value) { return value == null ? null : value.getLabel(); }

    private RuntimeException invalid(String message) {
        return ExceptionUtil.of(StatusEnum.ILLEGAL_ARGUMENTS_MIXED, message);
    }

    /** 集中把外部字符串转换为枚举，非法值不静默当成空值。 */
    public static final class EnumChecks {
        private EnumChecks() {
        }

        public static String recruitType(String value) {
            String code = StringUtils.trimToNull(value);
            ExperienceRecruitTypeEnum found = ExperienceRecruitTypeEnum.fromCode(code);
            if (code != null && found == null) throw invalid("招聘类型无效");
            return found == null ? null : found.getCode();
        }

        public static String season(String value) {
            String code = StringUtils.trimToNull(value);
            ExperienceSeasonEnum found = ExperienceSeasonEnum.fromCode(code);
            if (code != null && found == null) throw invalid("招聘季节无效");
            return found == null ? null : found.getCode();
        }

        public static String result(String value) {
            String code = StringUtils.trimToNull(value);
            ExperienceResultEnum found = ExperienceResultEnum.fromCode(code);
            if (code != null && found == null) throw invalid("面经结果无效");
            return found == null ? null : found.getCode();
        }

        public static String stage(String value) {
            String code = StringUtils.trimToNull(value);
            ExperienceRoundStageEnum found = ExperienceRoundStageEnum.fromCode(code);
            if (code != null && found == null) throw invalid("面试阶段无效");
            return found == null ? null : found.getCode();
        }

        public static String jobCategory(String value) {
            String code = StringUtils.trimToNull(value);
            JobCategoryEnum found = JobCategoryEnum.fromCode(code);
            if (code != null && found == null) throw invalid("岗位大类无效");
            return found == null ? null : found.getCode();
        }

        private static RuntimeException invalid(String message) {
            return ExceptionUtil.of(StatusEnum.ILLEGAL_ARGUMENTS_MIXED, message);
        }
    }
}
