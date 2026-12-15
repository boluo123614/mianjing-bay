package mianjingbay.forum.service.experience.search;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import mianjingbay.forum.api.model.vo.article.dto.ArticleSearchSnippetDTO;
import mianjingbay.forum.api.model.vo.experience.ExperienceAggregationBucketDTO;
import mianjingbay.forum.api.model.vo.experience.ExperienceCursorPageVO;
import mianjingbay.forum.api.model.vo.experience.ExperienceFullTextReq;
import mianjingbay.forum.api.model.vo.experience.ExperienceFullTextResultVO;
import mianjingbay.forum.api.model.vo.experience.ExperienceListItemDTO;
import mianjingbay.forum.api.model.vo.experience.ExperienceSearchHitDTO;
import mianjingbay.forum.api.model.vo.experience.ExperienceSearchReq;
import mianjingbay.forum.service.experience.service.ExperienceReadService;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Full-text recall comes from the dedicated experience alias; display rows, visibility and highlights are
 * checked against MySQL at the current business version before returning.
 */
@Slf4j
@Service
public class ExperienceFullTextSearchService {
    private static final int VERIFY_WINDOW = 2000;
    private static final int MAX_PAGE_SIZE = 50;
    private static final int FALLBACK_MAX = 50;
    private static final TypeReference<Map<String, Object>> MAP = new TypeReference<Map<String, Object>>() { };

    private final ExperienceSearchEsGateway gateway;
    private final ExperienceReadService readService;
    private final ObjectMapper objectMapper;

    public ExperienceFullTextSearchService(ExperienceSearchEsGateway gateway, ExperienceReadService readService,
                                           ObjectMapper objectMapper) {
        this.gateway = gateway;
        this.readService = readService;
        this.objectMapper = objectMapper;
    }

    public ExperienceFullTextResultVO search(ExperienceFullTextReq request) {
        ExperienceFullTextReq req = normalize(request);
        if (StringUtils.isBlank(req.getKeyword())) {
            return fallback(req, false, "未输入关键词，已按结构化条件查询");
        }
        if (!gateway.enabled()) {
            return fallback(req, true, "全文检索未启用，已降级为 MySQL 结构化筛选；关键词未生效");
        }
        try {
            Map<String, Object> response = gateway.search(objectMapper.writeValueAsString(buildEsBody(req)));
            return verified(req, response);
        } catch (Exception failure) {
            log.warn("experience full-text search unavailable, using structured MySQL fallback: {}",
                    failure.getClass().getSimpleName());
            return fallback(req, true, "全文检索暂不可用，已降级为 MySQL 结构化筛选；关键词未生效");
        }
    }

    private ExperienceFullTextResultVO verified(ExperienceFullTextReq req, Map<String, Object> response) {
        Map<String, Object> hitsNode = castMap(response.get("hits"));
        List<Map<String, Object>> rawHits = castList(hitsNode.get("hits"));
        long esTotal = total(hitsNode.get("total"));
        List<Candidate> candidates = new ArrayList<>();
        Set<Long> ids = new LinkedHashSet<>();
        for (Map<String, Object> raw : rawHits) {
            Map<String, Object> source = castMap(raw.get("_source"));
            Long id = asLong(source.get("articleId"));
            Long version = asLong(source.get("businessVersion"));
            if (id == null || version == null) continue;
            Candidate candidate = new Candidate();
            candidate.id = id;
            candidate.version = version;
            candidate.score = asFloat(raw.get("_score"));
            candidate.highlights = highlightSnippets(castMap(raw.get("highlight")));
            candidates.add(candidate);
            ids.add(id);
        }
        Map<Long, ExperienceListItemDTO> current = new HashMap<>();
        for (ExperienceListItemDTO card : readService.listPublicByIds(ids)) {
            current.put(card.getArticleId(), card);
        }
        List<ExperienceSearchHitDTO> verified = new ArrayList<>();
        for (Candidate candidate : candidates) {
            ExperienceListItemDTO card = current.get(candidate.id);
            if (card == null || !Objects.equals(card.getVersion(), candidate.version)) {
                continue;
            }
            ExperienceSearchHitDTO hit = new ExperienceSearchHitDTO();
            hit.setArticle(card);
            hit.setScore(candidate.score);
            List<ArticleSearchSnippetDTO> snippets = new ArrayList<>();
            for (ArticleSearchSnippetDTO snippet : candidate.highlights) {
                if (StringUtils.isNotBlank(snippet.getFragment())) snippets.add(snippet);
            }
            hit.setHighlights(snippets);
            verified.add(hit);
        }
        verified.sort(Comparator.comparing((ExperienceSearchHitDTO h) -> h.getScore() == null ? 0F : h.getScore()).reversed()
                .thenComparing(h -> h.getArticle().getArticleId(), Comparator.reverseOrder()));

        int offset = (req.getPage() - 1) * req.getSize();
        int end = Math.min(verified.size(), offset + req.getSize());
        List<ExperienceSearchHitDTO> page = offset >= verified.size()
                ? new ArrayList<>() : new ArrayList<>(verified.subList(offset, end));
        ExperienceFullTextResultVO result = new ExperienceFullTextResultVO();
        result.setSource("elasticsearch");
        result.setDegraded(false);
        result.setKeywordApplied(true);
        result.setKeyword(req.getKeyword());
        result.setTotal(verified.size());
        result.setPage(req.getPage());
        result.setPageSize(req.getSize());
        result.setHasMore(end < verified.size());
        result.setPartial(esTotal > rawHits.size());
        result.setMessage(esTotal > rawHits.size() ? "匹配超过安全复核窗口，仅返回已逐一核验的前 " + VERIFY_WINDOW + " 条" : null);
        result.setList(page);
        result.setAggregations(aggregations(verified));
        return result;
    }

    private Map<String, List<ExperienceAggregationBucketDTO>> aggregations(List<ExperienceSearchHitDTO> verified) {
        Map<String, Long> companies = new LinkedHashMap<>();
        Map<String, Long> positions = new LinkedHashMap<>();
        Map<String, Long> difficulties = new LinkedHashMap<>();
        Map<String, Long> results = new LinkedHashMap<>();
        Map<String, String> labels = new HashMap<>();
        for (ExperienceSearchHitDTO hit : verified) {
            ExperienceListItemDTO a = hit.getArticle();
            if (a.getCompanyId() != null) {
                String key = String.valueOf(a.getCompanyId());
                companies.merge(key, 1L, Long::sum);
                labels.put("company:" + key, a.getCompanyName());
            }
            if (a.getJobPositionId() != null) {
                String key = String.valueOf(a.getJobPositionId());
                positions.merge(key, 1L, Long::sum);
                labels.put("position:" + key, a.getJobPositionName());
            }
            if (a.getDifficulty() != null) difficulties.merge(String.valueOf(a.getDifficulty()), 1L, Long::sum);
            if (a.getOverallResult() != null) {
                results.merge(a.getOverallResult(), 1L, Long::sum);
                labels.put("result:" + a.getOverallResult(), a.getOverallResultLabel());
            }
        }
        Map<String, List<ExperienceAggregationBucketDTO>> out = new LinkedHashMap<>();
        out.put("companies", buckets(companies, labels, "company:"));
        out.put("jobPositions", buckets(positions, labels, "position:"));
        out.put("difficulties", buckets(difficulties, labels, "difficulty:"));
        out.put("results", buckets(results, labels, "result:"));
        return out;
    }

    private List<ExperienceAggregationBucketDTO> buckets(Map<String, Long> counts, Map<String, String> labels, String prefix) {
        List<ExperienceAggregationBucketDTO> result = new ArrayList<>();
        for (Map.Entry<String, Long> entry : counts.entrySet()) {
            String label = labels.get(prefix + entry.getKey());
            if (label == null) label = entry.getKey();
            result.add(new ExperienceAggregationBucketDTO(entry.getKey(), label, entry.getValue()));
        }
        result.sort((a, b) -> Long.compare(b.getCount(), a.getCount()));
        return result;
    }

    /** Keyword is deliberately not applied here. The response says so explicitly. */
    private ExperienceFullTextResultVO fallback(ExperienceFullTextReq req, boolean degraded, String message) {
        ExperienceSearchReq query = new ExperienceSearchReq();
        query.setCompanyId(req.getCompanyId());
        query.setJobPositionId(req.getJobPositionId());
        query.setRecruitType(req.getRecruitType());
        query.setBatchYear(req.getBatchYear());
        query.setSeason(req.getSeason());
        query.setOverallResult(req.getOverallResult());
        query.setDifficulty(req.getDifficulty());
        query.setRoundStage(req.getRoundStage());
        query.setRoundOrder(req.getRoundOrder());
        query.setRoundResult(req.getRoundResult());
        int offset = (req.getPage() - 1) * req.getSize();
        int fetch = Math.min(FALLBACK_MAX, offset + req.getSize());
        query.setSize(fetch);
        ExperienceCursorPageVO page = readService.search(query);
        List<ExperienceSearchHitDTO> hits = new ArrayList<>();
        if (offset < page.getList().size()) {
            for (ExperienceListItemDTO article : page.getList().subList(offset, page.getList().size())) {
                if (hits.size() >= req.getSize()) break;
                ExperienceSearchHitDTO hit = new ExperienceSearchHitDTO();
                hit.setArticle(article);
                hit.setHighlights(Collections.emptyList());
                hits.add(hit);
            }
        }
        ExperienceFullTextResultVO result = new ExperienceFullTextResultVO();
        result.setSource("mysql");
        result.setDegraded(degraded);
        result.setKeywordApplied(StringUtils.isBlank(req.getKeyword()));
        result.setPartial((req.getPage() - 1) * req.getSize() + req.getSize() > FALLBACK_MAX && page.getTotal() > FALLBACK_MAX);
        result.setMessage(degraded ? message : (StringUtils.isBlank(req.getKeyword()) ? "未输入关键词，使用结构化筛选" : message));
        result.setKeyword(req.getKeyword());
        result.setTotal(page.getTotal());
        result.setPage(req.getPage());
        result.setPageSize(req.getSize());
        result.setHasMore(offset + hits.size() < Math.min(FALLBACK_MAX, page.getTotal()));
        result.setList(hits);
        result.setAggregations(Collections.emptyMap());
        return result;
    }

    private ExperienceFullTextReq normalize(ExperienceFullTextReq request) {
        ExperienceFullTextReq req = request == null ? new ExperienceFullTextReq() : request;
        req.setKeyword(StringUtils.trimToNull(req.getKeyword()));
        if (req.getKeyword() != null && req.getKeyword().length() > 100) {
            throw invalid("检索关键词不能超过 100 个字符");
        }
        req.setRecruitType(ExperienceReadService.EnumChecks.recruitType(req.getRecruitType()));
        req.setSeason(ExperienceReadService.EnumChecks.season(req.getSeason()));
        req.setOverallResult(ExperienceReadService.EnumChecks.result(req.getOverallResult()));
        req.setRoundStage(ExperienceReadService.EnumChecks.stage(req.getRoundStage()));
        req.setRoundResult(ExperienceReadService.EnumChecks.result(req.getRoundResult()));
        req.setPage(req.getPage() == null ? 1 : req.getPage());
        req.setSize(req.getSize() == null ? 10 : req.getSize());
        if (req.getPage() < 1 || req.getSize() < 1 || req.getSize() > MAX_PAGE_SIZE) {
            throw invalid("页码须大于 0，每页数量须为 1 到 " + MAX_PAGE_SIZE);
        }
        if (req.getDifficulty() != null && (req.getDifficulty() < 1 || req.getDifficulty() > 5)) {
            throw invalid("难度须为 1 到 5");
        }
        if (req.getBatchYear() != null && (req.getBatchYear() < 2000 || req.getBatchYear() > 2100)) {
            throw invalid("批次年份无效");
        }
        if ((req.getRoundStage() == null) != (req.getRoundOrder() == null)
                || req.getRoundOrder() != null && (req.getRoundOrder() < 1 || req.getRoundOrder() > 99)) {
            throw invalid("轮次阶段和阶段内序号必须同时合法提供");
        }
        if (req.getRoundResult() != null && req.getRoundStage() == null) {
            throw invalid("本轮结果必须与轮次条件一起使用");
        }
        return req;
    }

    private Map<String, Object> buildEsBody(ExperienceFullTextReq req) {
        Map<String, Object> body = new LinkedHashMap<>();
        List<Object> filters = new ArrayList<>();
        filters.add(term("publicVisible", true));
        addTerm(filters, "companyId", req.getCompanyId());
        addTerm(filters, "jobPositionId", req.getJobPositionId());
        addTerm(filters, "recruitType", req.getRecruitType());
        addTerm(filters, "batchYear", req.getBatchYear());
        addTerm(filters, "season", req.getSeason());
        addTerm(filters, "overallResult", req.getOverallResult());
        addTerm(filters, "difficulty", req.getDifficulty());
        if (req.getRoundStage() != null) {
            List<Object> nestedFilters = new ArrayList<>();
            nestedFilters.add(term("rounds.stageCode", req.getRoundStage()));
            nestedFilters.add(term("rounds.stageOrder", req.getRoundOrder()));
            addTerm(nestedFilters, "rounds.roundResult", req.getRoundResult());
            Map<String, Object> inner = new LinkedHashMap<>();
            inner.put("filter", nestedFilters);
            Map<String, Object> query = new LinkedHashMap<>();
            query.put("bool", inner);
            Map<String, Object> nested = new LinkedHashMap<>();
            nested.put("path", "rounds");
            nested.put("query", query);
            filters.add(Collections.singletonMap("nested", nested));
        }
        Map<String, Object> multi = new LinkedHashMap<>();
        multi.put("query", req.getKeyword());
        multi.put("fields", new String[]{"title^5", "shortTitle^3", "summary^2", "content", "companyName^2", "jobPositionName"});
        multi.put("type", "best_fields");
        multi.put("operator", "and");
        Map<String, Object> must = new LinkedHashMap<>();
        must.put("multi_match", multi);
        Map<String, Object> bool = new LinkedHashMap<>();
        bool.put("must", Collections.singletonList(must));
        bool.put("filter", filters);
        body.put("query", Collections.singletonMap("bool", bool));
        body.put("size", VERIFY_WINDOW);
        body.put("track_total_hits", true);
        body.put("_source", new String[]{"articleId", "businessVersion"});
        List<Object> sort = new ArrayList<>();
        sort.add(Collections.singletonMap("_score", "desc"));
        sort.add(Collections.singletonMap("firstPublishedAt", "desc"));
        body.put("sort", sort);
        Map<String, Object> highlight = new LinkedHashMap<>();
        highlight.put("pre_tags", new String[]{"<em>"});
        highlight.put("post_tags", new String[]{"</em>"});
        highlight.put("fragment_size", 150);
        highlight.put("number_of_fragments", 2);
        Map<String, Object> fields = new LinkedHashMap<>();
        for (String field : new String[]{"title", "summary", "content"}) {
            Map<String, Object> option = new LinkedHashMap<>();
            option.put("number_of_fragments", "title".equals(field) ? 1 : 2);
            fields.put(field, option);
        }
        highlight.put("fields", fields);
        body.put("highlight", highlight);
        return body;
    }

    private void addTerm(List<Object> filters, String field, Object value) {
        if (value != null) filters.add(term(field, value));
    }

    private Map<String, Object> term(String field, Object value) {
        return Collections.singletonMap("term", Collections.singletonMap(field, value));
    }

    private List<ArticleSearchSnippetDTO> highlightSnippets(Map<String, Object> highlight) {
        List<ArticleSearchSnippetDTO> result = new ArrayList<>();
        for (Map.Entry<String, Object> entry : highlight.entrySet()) {
            if (!(entry.getValue() instanceof List)) continue;
            for (Object item : (List<?>) entry.getValue()) {
                if (item == null) continue;
                ArticleSearchSnippetDTO snippet = new ArticleSearchSnippetDTO();
                snippet.setField(entry.getKey());
                snippet.setFieldName(fieldName(entry.getKey()));
                snippet.setFragment(String.valueOf(item));
                result.add(snippet);
            }
        }
        return result;
    }

    private String fieldName(String field) {
        if ("title".equals(field)) return "标题";
        if ("summary".equals(field)) return "摘要";
        if ("content".equals(field)) return "正文";
        return "命中";
    }

    private long total(Object value) {
        if (value instanceof Number) return ((Number) value).longValue();
        if (value instanceof Map) return asLong(((Map<?, ?>) value).get("value")) == null ? 0 : asLong(((Map<?, ?>) value).get("value"));
        return 0;
    }

    private Long asLong(Object value) {
        if (value instanceof Number) return ((Number) value).longValue();
        if (value instanceof String && StringUtils.isNumeric((String) value)) return Long.valueOf((String) value);
        return null;
    }

    private Float asFloat(Object value) {
        return value instanceof Number ? ((Number) value).floatValue() : null;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> castMap(Object value) {
        return value instanceof Map ? (Map<String, Object>) value : Collections.emptyMap();
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> castList(Object value) {
        return value instanceof List ? (List<Map<String, Object>>) value : Collections.emptyList();
    }

    private RuntimeException invalid(String message) {
        return mianjingbay.forum.api.model.exception.ExceptionUtil.of(
                mianjingbay.forum.api.model.vo.constants.StatusEnum.ILLEGAL_ARGUMENTS_MIXED, message);
    }

    private static final class Candidate {
        private Long id;
        private Long version;
        private Float score;
        private List<ArticleSearchSnippetDTO> highlights;
    }
}
