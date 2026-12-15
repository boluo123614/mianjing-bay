package mianjingbay.forum.service.experience.notify;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;
import com.rabbitmq.client.ConnectionFactory;
import com.rabbitmq.client.GetResponse;
import com.rabbitmq.client.MessageProperties;
import com.rabbitmq.client.ReturnListener;
import lombok.extern.slf4j.Slf4j;
import mianjingbay.forum.api.model.enums.NotifyTypeEnum;
import mianjingbay.forum.api.model.enums.PushStatusEnum;
import mianjingbay.forum.service.article.repository.dao.ArticleDao;
import mianjingbay.forum.service.article.repository.entity.ArticleDO;
import mianjingbay.forum.service.experience.repository.entity.CompanyDO;
import mianjingbay.forum.service.experience.repository.entity.ExperienceMetaDO;
import mianjingbay.forum.service.experience.repository.entity.ExperiencePublishEventDO;
import mianjingbay.forum.service.experience.repository.entity.JobPositionDO;
import mianjingbay.forum.service.experience.repository.mapper.CompanyMapper;
import mianjingbay.forum.service.experience.repository.mapper.ExperienceMetaMapper;
import mianjingbay.forum.service.experience.repository.mapper.ExperienceNotifyDeliveryMapper;
import mianjingbay.forum.service.experience.repository.mapper.ExperiencePublishEventMapper;
import mianjingbay.forum.service.experience.repository.mapper.ExperienceSubscriptionMapper;
import mianjingbay.forum.service.experience.repository.mapper.JobPositionMapper;
import mianjingbay.forum.service.notify.repository.entity.NotifyMsgDO;
import mianjingbay.forum.service.notify.service.NotifyService;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Direct amqp-client integration: publisher confirms + mandatory returns for Outbox events,
 * and manual-ack consumers with TTL retry and a dead-letter queue.
 */
@Slf4j
@Service
public class ExperienceNotificationRabbitService {
    private static final String ROUTING_KEY = "experience.published";
    private static final String DEAD_ROUTING_KEY = "experience.dead";
    private static final String RETRY_HEADER = "x-mj-retry";
    private static final TypeReference<Map<String, Object>> MAP = new TypeReference<Map<String, Object>>() { };

    @Value("${mianjing-bay.experience-notify.enabled:false}")
    private boolean enabled;
    @Value("${rabbitmq.host:127.0.0.1}") private String host;
    @Value("${rabbitmq.port:5672}") private int port;
    @Value("${rabbitmq.username:guest}") private String username;
    @Value("${rabbitmq.passport:guest}") private String password;
    @Value("${rabbitmq.virtualhost:/}") private String virtualhost;
    @Value("${mianjing-bay.experience-notify.exchange:mianjing.experience.notify}") private String exchange;
    @Value("${mianjing-bay.experience-notify.dead-exchange:mianjing.experience.notify.dlx}") private String deadExchange;
    @Value("${mianjing-bay.experience-notify.queue:mianjing.experience.notify.q}") private String mainQueue;
    @Value("${mianjing-bay.experience-notify.retry-queue:mianjing.experience.notify.retry}") private String retryQueue;
    @Value("${mianjing-bay.experience-notify.dead-queue:mianjing.experience.notify.dead}") private String deadQueue;
    @Value("${mianjing-bay.experience-notify.retry-ttl-ms:1000}") private int retryTtl;
    @Value("${mianjing-bay.experience-notify.max-consumer-retries:3}") private int maxConsumerRetries;
    @Value("${mianjing-bay.experience-notify.max-publish-attempts:5}") private int maxPublishAttempts;
    @Value("${mianjing-bay.experience-notify.publisher-batch-size:20}") private int publisherBatchSize;
    @Value("${mianjing-bay.experience-notify.subscriber-batch-size:100}") private int subscriberBatchSize;
    @Value("${mianjing-bay.experience-notify.poll-ms:1000}") private long pollMs;

    private final ExperiencePublishEventMapper events;
    private final ExperienceSubscriptionMapper subscriptions;
    private final ExperienceNotifyDeliveryMapper deliveries;
    private final ExperienceNotificationDeliveryService deliveryService;
    private final ExperienceMetaMapper metaMapper;
    private final ArticleDao articleDao;
    private final CompanyMapper companyMapper;
    private final JobPositionMapper jobPositionMapper;
    private final NotifyService notifyService;
    private final ObjectMapper objectMapper;

    public ExperienceNotificationRabbitService(ExperiencePublishEventMapper events,
            ExperienceSubscriptionMapper subscriptions, ExperienceNotifyDeliveryMapper deliveries,
            ExperienceNotificationDeliveryService deliveryService, ExperienceMetaMapper metaMapper,
            ArticleDao articleDao, CompanyMapper companyMapper, JobPositionMapper jobPositionMapper,
            NotifyService notifyService, ObjectMapper objectMapper) {
        this.events = events;
        this.subscriptions = subscriptions;
        this.deliveries = deliveries;
        this.deliveryService = deliveryService;
        this.metaMapper = metaMapper;
        this.articleDao = articleDao;
        this.companyMapper = companyMapper;
        this.jobPositionMapper = jobPositionMapper;
        this.notifyService = notifyService;
        this.objectMapper = objectMapper;
    }

    public boolean enabled() {
        return enabled;
    }

    @Scheduled(fixedDelayString = "${mianjing-bay.experience-notify.poll-ms:1000}")
    public void scheduledPoll() {
        if (!enabled) return;
        try {
            drainPublishOutbox();
        } catch (Exception error) {
            log.debug("experience notification publisher deferred: {}", error.getMessage());
        }
        try {
            consumeOnce();
        } catch (Exception error) {
            log.debug("experience notification consumer deferred: {}", error.getMessage());
        }
    }

    public int drainPublishOutbox() {
        if (!enabled) return 0;
        int done = 0;
        for (Long id : events.selectPending(Math.max(1, publisherBatchSize))) {
            if (events.claim(id, 30) != 1) continue;
            ExperiencePublishEventDO event = events.selectDetail(id);
            try {
                Map<String, Object> payload = new LinkedHashMap<>();
                payload.put("eventId", event.getId());
                payload.put("articleId", event.getArticleId());
                payload.put("companyId", event.getCompanyId());
                payload.put("jobPositionId", event.getJobPositionId());
                payload.put("authorId", event.getAuthorId());
                payload.put("publishedAt", event.getPublishedAt() == null ? null : event.getPublishedAt().getTime());
                publishConfirmed(objectMapper.writeValueAsString(payload));
                events.markPublished(id);
                done++;
            } catch (Exception failure) {
                String message = errorText(failure);
                int attempt = event.getAttemptCount() == null ? 1 : event.getAttemptCount();
                int delay = (int) Math.max(1, Math.min(60, (pollMs / 1000) * (1L << Math.min(attempt, 5))));
                events.markPublishFailed(id, message, Math.max(1, maxPublishAttempts), delay);
                log.warn("experience notification publish failed id={} attempt={} error={}", id, attempt, message);
            }
        }
        return done;
    }

    private void publishConfirmed(String json) throws Exception {
        try (Connection connection = connect(); Channel channel = connection.createChannel()) {
            declareTopology(channel);
            final AtomicReference<String> returned = new AtomicReference<>();
            channel.addReturnListener(new ReturnListener() {
                @Override public void handleReturn(int replyCode, String replyText, String exchangeName,
                                                   String routingKey, AMQP.BasicProperties properties, byte[] body) {
                    returned.set(replyCode + " " + replyText);
                }
            });
            channel.confirmSelect();
            channel.basicPublish(exchange, ROUTING_KEY, true, MessageProperties.PERSISTENT_TEXT_PLAIN,
                    json.getBytes(StandardCharsets.UTF_8));
            channel.waitForConfirmsOrDie(5000);
            if (returned.get() != null) throw new IOException("unroutable notification: " + returned.get());
        }
    }

    public int consumeOnce() throws Exception {
        if (!enabled) return 0;
        int handled = 0;
        try (Connection connection = connect(); Channel channel = connection.createChannel()) {
            declareTopology(channel);
            channel.basicQos(10);
            GetResponse response;
            while ((response = channel.basicGet(mainQueue, false)) != null) {
                byte[] body = response.getBody();
                long tag = response.getEnvelope().getDeliveryTag();
                Map<String, Object> headers = response.getProps().getHeaders();
                int retried = headerRetry(headers);
                try {
                    handleEvent(body);
                    channel.basicAck(tag, false);
                } catch (Exception failure) {
                    String message = errorText(failure);
                    if (retried < maxConsumerRetries) {
                        Map<String, Object> next = new HashMap<>();
                        next.put(RETRY_HEADER, retried + 1);
                        AMQP.BasicProperties props = new AMQP.BasicProperties.Builder()
                                .contentType("application/json").deliveryMode(2).headers(next).build();
                        channel.basicPublish("", retryQueue, props, body);
                        channel.basicAck(tag, false);
                        log.warn("experience notification delivery retry scheduled retry={} error={}", retried + 1, message);
                    } else {
                        channel.basicNack(tag, false, false);
                        log.error("experience notification moved to dead queue retries={} error={}", retried, message);
                    }
                }
                handled++;
            }
        }
        return handled;
    }

    private void handleEvent(byte[] body) throws Exception {
        Map<String, Object> payload = objectMapper.readValue(new String(body, StandardCharsets.UTF_8), MAP);
        long eventId = asLong(payload.get("eventId"));
        long articleId = asLong(payload.get("articleId"));
        long companyId = asLong(payload.get("companyId"));
        long positionId = asLong(payload.get("jobPositionId"));
        long authorId = asLong(payload.get("authorId"));
        Date publishedAt = new Date(asLong(payload.get("publishedAt")));
        ExperiencePublishEventDO event = events.selectDetail(eventId);
        if (event == null) return;
        ArticleDO article = articleDao.getById(articleId);
        ExperienceMetaDO meta = metaMapper.selectById(articleId);
        if (article == null || meta == null || meta.getFirstPublishedAt() == null
                || article.getStatus() != PushStatusEnum.ONLINE.getCode()
                || article.getDeleted() != 0
                || articleDao.listPublished(Collections.singletonList(articleId)).isEmpty()) {
            return;
        }
        CompanyDO company = companyMapper.selectById(companyId);
        JobPositionDO position = jobPositionMapper.selectById(positionId);
        String text = "你订阅的公司或岗位发布了新面经：《" + StringUtils.defaultString(article.getTitle()) + "》";
        long cursor = 0L;
        int batch = Math.max(1, subscriberBatchSize);
        while (true) {
            List<Long> recipients = subscriptions.selectRecipients(companyId, positionId, authorId,
                    event.getPublishedAt() == null ? publishedAt : event.getPublishedAt(), cursor, batch);
            if (recipients.isEmpty()) break;
            for (Long userId : recipients) {
                NotifyMsgDO msg = deliveryService.deliver(eventId, articleId, userId, authorId, text);
                if (msg != null) {
                    try {
                        notifyService.notifyToUser(userId, NotifyTypeEnum.SYSTEM, text);
                    } catch (Exception pushFailure) {
                        log.warn("experience subscription websocket push failed userId={}: {}", userId, pushFailure.getMessage());
                    }
                }
                cursor = userId;
            }
            if (recipients.size() < batch) break;
        }
    }

    public Map<String, Object> retryDeadPublishes() {
        int reset = events.retryAllDead();
        int sent = enabled ? drainPublishOutbox() : 0;
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("reset", reset);
        result.put("publishedNow", sent);
        result.put("pending", events.countPending());
        result.put("dead", events.countDead());
        return result;
    }

    public int replayDeadLetters() throws Exception {
        if (!enabled) return 0;
        int replayed = 0;
        try (Connection connection = connect(); Channel channel = connection.createChannel()) {
            declareTopology(channel);
            GetResponse response;
            while (replayed < 1000 && (response = channel.basicGet(deadQueue, false)) != null) {
                channel.basicPublish(exchange, ROUTING_KEY, true, MessageProperties.PERSISTENT_TEXT_PLAIN,
                        response.getBody());
                channel.basicAck(response.getEnvelope().getDeliveryTag(), false);
                replayed++;
            }
        }
        return replayed;
    }

    public Map<String, Object> status() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("enabled", enabled);
        result.put("pending", events.countPending());
        result.put("dead", events.countDead());
        result.put("published", events.countPublished());
        if (enabled) {
            try (Connection connection = connect(); Channel channel = connection.createChannel()) {
                declareTopology(channel);
                result.put("rabbitReachable", true);
                result.put("mainQueueMessages", channel.messageCount(mainQueue));
                result.put("retryQueueMessages", channel.messageCount(retryQueue));
                result.put("deadQueueMessages", channel.messageCount(deadQueue));
            } catch (Exception error) {
                result.put("rabbitReachable", false);
                result.put("rabbitError", errorText(error));
            }
        } else {
            result.put("rabbitReachable", false);
        }
        return result;
    }

    private Connection connect() throws Exception {
        ConnectionFactory factory = new ConnectionFactory();
        factory.setHost(host); factory.setPort(port); factory.setUsername(username); factory.setPassword(password);
        factory.setVirtualHost(virtualhost);
        factory.setAutomaticRecoveryEnabled(false);
        factory.setConnectionTimeout(2000);
        return factory.newConnection("mianjing-experience-notify");
    }

    private void declareTopology(Channel channel) throws IOException {
        channel.exchangeDeclare(exchange, "direct", true);
        channel.exchangeDeclare(deadExchange, "direct", true);
        Map<String, Object> retryArgs = new HashMap<>();
        retryArgs.put("x-message-ttl", retryTtl);
        retryArgs.put("x-dead-letter-exchange", exchange);
        retryArgs.put("x-dead-letter-routing-key", ROUTING_KEY);
        channel.queueDeclare(retryQueue, true, false, false, retryArgs);
        Map<String, Object> mainArgs = new HashMap<>();
        mainArgs.put("x-dead-letter-exchange", deadExchange);
        mainArgs.put("x-dead-letter-routing-key", DEAD_ROUTING_KEY);
        channel.queueDeclare(mainQueue, true, false, false, mainArgs);
        channel.queueBind(mainQueue, exchange, ROUTING_KEY);
        channel.queueDeclare(deadQueue, true, false, false, null);
        channel.queueBind(deadQueue, deadExchange, DEAD_ROUTING_KEY);
    }

    private int headerRetry(Map<String, Object> headers) {
        if (headers == null || !(headers.get(RETRY_HEADER) instanceof Number)) return 0;
        return ((Number) headers.get(RETRY_HEADER)).intValue();
    }

    private long asLong(Object value) {
        if (value instanceof Number) return ((Number) value).longValue();
        if (value instanceof String) return Long.parseLong((String) value);
        throw new IllegalArgumentException("missing notification field");
    }

    private String errorText(Exception failure) {
        String message = failure.getClass().getSimpleName() + ": "
                + StringUtils.defaultIfBlank(failure.getMessage(), "notification operation failed");
        return message.length() > 480 ? message.substring(0, 480) : message;
    }
}
