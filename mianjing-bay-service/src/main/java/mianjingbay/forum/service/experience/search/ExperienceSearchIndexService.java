package mianjingbay.forum.service.experience.search;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.extern.slf4j.Slf4j;
import mianjingbay.forum.api.model.exception.ExceptionUtil;
import mianjingbay.forum.api.model.vo.constants.StatusEnum;
import mianjingbay.forum.service.experience.repository.entity.ExperienceMetaDO;
import mianjingbay.forum.service.experience.repository.entity.ExperienceSearchIndexHistoryDO;
import mianjingbay.forum.service.experience.repository.entity.ExperienceSearchOutboxDO;
import mianjingbay.forum.service.experience.repository.mapper.ExperienceMetaMapper;
import mianjingbay.forum.service.experience.repository.mapper.ExperienceSearchIndexHistoryMapper;
import mianjingbay.forum.service.experience.repository.mapper.ExperienceSearchOutboxMapper;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Outbox relay and blue/green index lifecycle for experiences.
 *
 * Work is claimed with a database lease; documents are written with ES external_gte versioning.
 * Rebuilds keep the old read index for rollback and re-deliver the Outbox tail after every swap.
 */
@Slf4j
@Service
public class ExperienceSearchIndexService {
    private static final String ACTIVE = "ACTIVE";
    private static final String STANDBY = "STANDBY";
    private static final String BUILDING = "BUILDING";
    private static final String FAILED = "FAILED";

    private final ExperienceSearchEsGateway gateway;
    private final ExperienceSearchOutboxMapper outbox;
    private final ExperienceSearchIndexHistoryMapper history;
    private final ExperienceMetaMapper metaMapper;
    private final ExperienceSearchDocumentBuilder documentBuilder;

    @Value("${mianjing-bay.experience-search.batch-size:50}")
    private int batchSize;
    @Value("${mianjing-bay.experience-search.max-attempts:5}")
    private int maxAttempts;
    @Value("${mianjing-bay.experience-search.poll-ms:1500}")
    private long pollMs;

    public ExperienceSearchIndexService(ExperienceSearchEsGateway gateway, ExperienceSearchOutboxMapper outbox,
                                        ExperienceSearchIndexHistoryMapper history, ExperienceMetaMapper metaMapper,
                                        ExperienceSearchDocumentBuilder documentBuilder) {
        this.gateway = gateway;
        this.outbox = outbox;
        this.history = history;
        this.metaMapper = metaMapper;
        this.documentBuilder = documentBuilder;
    }

    @Scheduled(fixedDelayString = "${mianjing-bay.experience-search.poll-ms:1500}")
    public void scheduledDrain() {
        if (!gateway.enabled()) return;
        try {
            processPending();
        } catch (Exception failure) {
            log.warn("experience search outbox drain deferred: {}", failure.getMessage());
        }
    }

    /** Claims and processes at most one batch. Safe to run on multiple application instances. */
    public synchronized int processPending() {
        List<Long> candidates = outbox.selectCandidateIds(Math.max(1, batchSize));
        int processed = 0;
        for (Long id : candidates) {
            if (outbox.claim(id, 30) != 1) continue;
            processClaimed(id);
            processed++;
        }
        return processed;
    }

    private void processClaimed(Long id) {
        ExperienceSearchOutboxDO event = outbox.selectDetail(id);
        if (event == null) return;
        try {
            String target = ensureActiveIndex();
            ExperienceSearchDocument document = documentBuilder.build(event.getArticleId());
            if (document == null) {
                document = documentBuilder.hidden(event.getArticleId(), event.getBusinessVersion());
            }
            gateway.index(target, document);
            gateway.refresh(target);
            outbox.markDone(id);
        } catch (Exception failure) {
            String message = failure.getClass().getSimpleName() + ": "
                    + StringUtils.defaultIfBlank(failure.getMessage(), "search sync failed");
            if (message.length() > 480) message = message.substring(0, 480);
            int attempt = event.getAttemptCount() == null ? 1 : event.getAttemptCount();
            int delay = (int) Math.max(1, Math.min(60, (pollMs / 1000) * (1L << Math.min(attempt, 5))));
            outbox.markFailed(id, message, Math.max(1, maxAttempts), delay);
            log.warn("experience search sync failed id={} articleId={} attempt={} error={}",
                    id, event.getArticleId(), attempt, message);
        }
    }

    private String ensureActiveIndex() throws Exception {
        String active = gateway.activeIndex();
        if (active != null) return active;
        String indexName = uniqueIndexName();
        try {
            gateway.createIndex(indexName);
            gateway.swapAlias(indexName, null);
        } catch (Exception race) {
            active = gateway.activeIndex();
            if (active != null) return active;
            throw race;
        }
        ExperienceSearchIndexHistoryDO row = new ExperienceSearchIndexHistoryDO();
        row.setIndexName(indexName);
        row.setState(ACTIVE);
        row.setDocCount(0);
        row.setBuiltThroughOutboxId(outbox.maxId());
        row.setCreatedAt(new Date());
        row.setActivatedAt(new Date());
        try {
            history.insert(row);
        } catch (Exception duplicate) {
            log.debug("initial search index history already recorded: {}", indexName);
        }
        return indexName;
    }

    /** Builds a fresh index, catches up the retained Outbox, swaps the read alias and re-delivers the tail. */
    public synchronized Map<String, Object> rebuild() throws Exception {
        requireAvailable();
        long startId = outbox.maxId();
        String previous = gateway.activeIndex();
        String indexName = uniqueIndexName();
        boolean swapped = false;
        ExperienceSearchIndexHistoryDO row = historyRow(indexName, BUILDING);
        history.insert(row);
        int docCount = 0;
        try {
            gateway.createIndex(indexName);
            List<ExperienceMetaDO> all = metaMapper.selectList(Wrappers.<ExperienceMetaDO>lambdaQuery()
                    .orderByAsc(ExperienceMetaDO::getArticleId));
            for (ExperienceMetaDO meta : all) {
                ExperienceSearchDocument document = documentBuilder.build(meta.getArticleId());
                if (document == null) {
                    document = documentBuilder.hidden(meta.getArticleId(), meta.getVersion());
                }
                gateway.index(indexName, document);
                docCount++;
            }
            gateway.refresh(indexName);
            long cursor = replayToTarget(indexName, startId);
            gateway.refresh(indexName);
            gateway.swapAlias(indexName, previous);
            swapped = true;

            row.setState(ACTIVE);
            row.setDocCount(docCount);
            row.setBuiltThroughOutboxId(cursor);
            row.setActivatedAt(new Date());
            history.updateById(row);
            if (previous != null) {
                ExperienceSearchIndexHistoryDO old = history.selectById(previous);
                if (old != null) {
                    old.setState(STANDBY);
                    history.updateById(old);
                }
            }
            // Any event from this rebuild window may have been marked done against the old index.
            outbox.resetAfter(startId);
            drainQuietly();
            row.setBuiltThroughOutboxId(Math.max(cursor, outbox.maxId()));
            history.updateById(row);
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("index", indexName);
            result.put("previousIndex", previous);
            result.put("docCount", docCount);
            result.put("pendingAfterSwap", outbox.countPending());
            result.put("startOutboxId", startId);
            return result;
        } catch (Exception failure) {
            if (!swapped) {
                gateway.deleteIndex(indexName);
                row.setState(FAILED);
                row.setLastError(errorText(failure));
                history.updateById(row);
            }
            throw failure;
        }
    }

    /** Replays retained events after a target generation's watermark, swaps, then re-delivers the tail. */
    public synchronized Map<String, Object> rollback(String targetIndex) throws Exception {
        requireAvailable();
        if (StringUtils.isBlank(targetIndex) || !targetIndex.startsWith(gateway.getIndexPrefix() + "_")
                || !gateway.indexExists(targetIndex)) {
            throw invalid("回切目标索引不存在或不属于面经索引");
        }
        String current = gateway.activeIndex();
        if (targetIndex.equals(current)) {
            throw invalid("目标索引已经是当前读别名指向的版本");
        }
        ExperienceSearchIndexHistoryDO row = history.selectById(targetIndex);
        if (row == null || FAILED.equals(row.getState()) || BUILDING.equals(row.getState())) {
            throw invalid("目标索引尚未完成构建，不能回切");
        }
        long watermark = row.getBuiltThroughOutboxId() == null ? 0L : row.getBuiltThroughOutboxId();
        long cursor = replayToTarget(targetIndex, watermark);
        gateway.refresh(targetIndex);
        gateway.swapAlias(targetIndex, current);
        ExperienceSearchIndexHistoryDO old = current == null ? null : history.selectById(current);
        if (old != null) {
            old.setState(STANDBY);
            history.updateById(old);
        }
        row.setState(ACTIVE);
        row.setBuiltThroughOutboxId(cursor);
        row.setActivatedAt(new Date());
        history.updateById(row);
        outbox.resetAfter(watermark);
        drainQuietly();
        row.setBuiltThroughOutboxId(Math.max(cursor, outbox.maxId()));
        history.updateById(row);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("index", targetIndex);
        result.put("previousIndex", current);
        result.put("pendingAfterSwap", outbox.countPending());
        return result;
    }

    private long replayToTarget(String targetIndex, long afterId) throws Exception {
        long cursor = afterId;
        int guard = 0;
        while (guard++ < 10000) {
            List<ExperienceSearchOutboxDO> events = outbox.selectAfter(cursor, 200);
            if (events.isEmpty()) break;
            for (ExperienceSearchOutboxDO event : events) {
                ExperienceSearchDocument document = documentBuilder.build(event.getArticleId());
                if (document == null) {
                    document = documentBuilder.hidden(event.getArticleId(), event.getBusinessVersion());
                }
                gateway.index(targetIndex, document);
                cursor = Math.max(cursor, event.getId());
            }
        }
        return cursor;
    }

    private void drainQuietly() {
        try {
            int guard = 0;
            while (outbox.countPending() > 0 && guard++ < 100) {
                if (processPending() == 0) break;
            }
        } catch (Exception failure) {
            log.warn("experience search tail will be retried by outbox worker: {}", failure.getMessage());
        }
    }

    public synchronized Map<String, Object> retryFailed(Long id) throws Exception {
        requireAvailable();
        int reset = id == null ? outbox.retryAllFailed() : outbox.retryFailedById(id);
        drainQuietly();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("retried", reset);
        result.put("pending", outbox.countPending());
        result.put("failed", outbox.countFailed());
        return result;
    }

    public Map<String, Object> status() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("enabled", gateway.enabled());
        result.put("readAlias", gateway.getReadAlias());
        result.put("indexPrefix", gateway.getIndexPrefix());
        result.put("pending", outbox.countPending());
        result.put("failed", outbox.countFailed());
        result.put("outboxTotal", outbox.countAll());
        try {
            result.put("esReachable", gateway.ping());
            String active = gateway.activeIndex();
            result.put("activeIndex", active);
            result.put("indices", gateway.listIndices());
            result.put("history", history.selectList(Wrappers.<ExperienceSearchIndexHistoryDO>lambdaQuery()
                    .orderByDesc(ExperienceSearchIndexHistoryDO::getCreatedAt)));
        } catch (Exception failure) {
            result.put("esReachable", false);
            result.put("esError", errorText(failure));
        }
        return result;
    }

    private ExperienceSearchIndexHistoryDO historyRow(String indexName, String state) {
        ExperienceSearchIndexHistoryDO row = new ExperienceSearchIndexHistoryDO();
        row.setIndexName(indexName);
        row.setState(state);
        row.setDocCount(0);
        row.setBuiltThroughOutboxId(0L);
        row.setCreatedAt(new Date());
        return row;
    }

    private void requireAvailable() {
        if (!gateway.enabled() || !gateway.ping()) {
            throw ExceptionUtil.of(StatusEnum.EXPERIENCE_SEARCH_UNAVAILABLE, "Elasticsearch 未启用或不可达");
        }
    }

    private String uniqueIndexName() {
        return gateway.getIndexPrefix() + "_" + System.currentTimeMillis();
    }

    private String errorText(Exception failure) {
        String message = failure.getClass().getSimpleName() + ": "
                + StringUtils.defaultIfBlank(failure.getMessage(), "search operation failed");
        return message.length() > 480 ? message.substring(0, 480) : message;
    }

    private RuntimeException invalid(String message) {
        return ExceptionUtil.of(StatusEnum.ILLEGAL_ARGUMENTS_MIXED, message);
    }
}
