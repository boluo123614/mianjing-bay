package mianjingbay.forum.service.experience.search;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.apache.http.HttpEntity;
import org.apache.http.HttpStatus;
import org.apache.http.entity.ContentType;
import org.apache.http.entity.StringEntity;
import org.apache.http.util.EntityUtils;
import org.elasticsearch.client.Request;
import org.elasticsearch.client.Response;
import org.elasticsearch.client.ResponseException;
import org.elasticsearch.client.RestClient;
import org.elasticsearch.client.RestHighLevelClient;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Thin low-level ES gateway. Only public content and hidden version tombstones enter new indices. */
@Slf4j
@Component
public class ExperienceSearchEsGateway {
    private static final TypeReference<Map<String, Object>> MAP = new TypeReference<Map<String, Object>>() { };
    private static final TypeReference<List<Map<String, Object>>> LIST = new TypeReference<List<Map<String, Object>>>() { };

    @Value("${elasticsearch.open:false}")
    private Boolean openES;
    @Value("${mianjing-bay.experience-search.enabled:false}")
    private boolean searchEnabled;
    @Value("${mianjing-bay.experience-search.index-prefix:mianjing_experience}")
    private String indexPrefix;
    @Value("${mianjing-bay.experience-search.read-alias:mianjing_experience_read}")
    private String readAlias;

    private final ObjectProvider<RestHighLevelClient> clientProvider;
    private final ObjectMapper objectMapper;

    public ExperienceSearchEsGateway(ObjectProvider<RestHighLevelClient> clientProvider, ObjectMapper objectMapper) {
        this.clientProvider = clientProvider;
        this.objectMapper = objectMapper;
    }

    public boolean enabled() {
        return Boolean.TRUE.equals(openES) && searchEnabled && client() != null;
    }

    public boolean ping() {
        if (!enabled()) return false;
        try {
            perform(new Request("GET", "/"));
            return true;
        } catch (Exception error) {
            return false;
        }
    }

    public String getReadAlias() {
        return readAlias;
    }

    public String getIndexPrefix() {
        return indexPrefix;
    }

    public String aliasTarget(String alias) {
        try {
            Map<String, Object> body = getMap("/_alias/" + alias);
            return body.keySet().iterator().next();
        } catch (ResponseException missing) {
            if (missing.getResponse().getStatusLine().getStatusCode() == HttpStatus.SC_NOT_FOUND) return null;
            throw new IllegalStateException("读取索引别名失败", missing);
        } catch (IOException failure) {
            throw new IllegalStateException("读取索引别名失败", failure);
        }
    }

    public String activeIndex() {
        return aliasTarget(readAlias);
    }

    public void createIndex(String indexName) throws IOException {
        Map<String, Object> body = new LinkedHashMap<>();
        Map<String, Object> settings = new LinkedHashMap<>();
        settings.put("number_of_shards", 1);
        settings.put("number_of_replicas", 0);
        settings.put("refresh_interval", "500ms");
        body.put("settings", settings);
        Map<String, Object> mappings = new LinkedHashMap<>();
        mappings.put("dynamic", "strict");
        mappings.put("properties", mappingProperties());
        body.put("mappings", mappings);
        Request request = new Request("PUT", "/" + indexName);
        request.setJsonEntity(objectMapper.writeValueAsString(body));
        perform(request);
    }

    public IndexResult index(String target, ExperienceSearchDocument document) throws IOException {
        String path = "/" + target + "/_doc/" + document.getArticleId()
                + "?version=" + document.getBusinessVersion()
                + "&version_type=external_gte";
        Request request = new Request("PUT", path);
        request.setJsonEntity(objectMapper.writeValueAsString(document));
        try {
            perform(request);
            return IndexResult.INDEXED;
        } catch (ResponseException conflict) {
            if (conflict.getResponse().getStatusLine().getStatusCode() == HttpStatus.SC_CONFLICT) {
                return IndexResult.STALE_VERSION_IGNORED;
            }
            throw conflict;
        }
    }

    public void bulk(String target, List<ExperienceSearchDocument> docs) throws IOException {
        if (docs.isEmpty()) return;
        StringBuilder body = new StringBuilder();
        for (ExperienceSearchDocument doc : docs) {
            Map<String, Object> meta = new LinkedHashMap<>();
            meta.put("_id", doc.getArticleId());
            meta.put("version", doc.getBusinessVersion());
            meta.put("version_type", "external_gte");
            body.append(objectMapper.writeValueAsString(Collections.singletonMap("index", meta))).append('\n');
            body.append(objectMapper.writeValueAsString(doc)).append('\n');
        }
        Request request = new Request("POST", "/" + target + "/_bulk");
        request.setJsonEntity(body.toString());
        Map<String, Object> response = getMap(request);
        if (!Boolean.FALSE.equals(response.get("errors")) || !(response.get("items") instanceof List)
                || ((List<?>) response.get("items")).size() != docs.size()) {
            throw new IOException("面经批量索引未全部成功，保留当前读索引");
        }
    }

    public void refresh(String target) throws IOException {
        perform(new Request("POST", "/" + target + "/_refresh"));
    }

    public void deleteIndex(String indexName) {
        try {
            perform(new Request("DELETE", "/" + indexName));
        } catch (Exception error) {
            log.warn("failed to delete experience search index {}: {}", indexName, error.getMessage());
        }
    }

    public boolean indexExists(String indexName) {
        try {
            perform(new Request("HEAD", "/" + indexName));
            return true;
        } catch (ResponseException missing) {
            if (missing.getResponse().getStatusLine().getStatusCode() == HttpStatus.SC_NOT_FOUND) return false;
            return false;
        } catch (IOException failure) {
            return false;
        }
    }

    public void swapAlias(String newIndex, String removeIndex) throws IOException {
        List<Map<String, Object>> actions = new ArrayList<>();
        if (StringUtils.isNotBlank(removeIndex) && !removeIndex.equals(newIndex)) {
            Map<String, Object> remove = new LinkedHashMap<>();
            remove.put("index", removeIndex);
            remove.put("alias", readAlias);
            actions.add(Collections.singletonMap("remove", remove));
        }
        Map<String, Object> add = new LinkedHashMap<>();
        add.put("index", newIndex);
        add.put("alias", readAlias);
        actions.add(Collections.singletonMap("add", add));
        Request request = new Request("POST", "/_aliases");
        request.setJsonEntity(objectMapper.writeValueAsString(Collections.singletonMap("actions", actions)));
        perform(request);
    }

    public Map<String, Object> search(String body) throws IOException {
        Request request = new Request("POST", "/" + readAlias + "/_search");
        request.setJsonEntity(body);
        return getMap(request);
    }

    public List<Map<String, Object>> listIndices() throws IOException {
        Request request = new Request("GET", "/_cat/indices/" + indexPrefix + "*?format=json&h=index,health,status,docs.count,creation.date&bytes=b");
        Response response = perform(request);
        String text = EntityUtils.toString(response.getEntity(), StandardCharsets.UTF_8);
        return objectMapper.readValue(text, LIST);
    }

    public Map<String, Object> health() throws IOException {
        return getMap("/_cluster/health");
    }

    private Map<String, Object> mappingProperties() {
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("articleId", field("long"));
        properties.put("businessVersion", field("long"));
        properties.put("publicVisible", field("boolean"));
        properties.put("title", textField());
        properties.put("shortTitle", textField());
        properties.put("summary", textField());
        properties.put("content", textField());
        properties.put("urlSlug", keywordField());
        properties.put("authorId", field("long"));
        properties.put("firstPublishedAt", field("date"));
        properties.put("companyId", field("long"));
        properties.put("companyName", keywordField());
        properties.put("jobPositionId", field("long"));
        properties.put("jobPositionName", keywordField());
        properties.put("jobCategoryCode", keywordField());
        properties.put("recruitType", keywordField());
        properties.put("batchYear", field("integer"));
        properties.put("season", keywordField());
        properties.put("overallResult", keywordField());
        properties.put("difficulty", field("integer"));
        properties.put("tags", keywordField());
        Map<String, Object> roundProperties = new LinkedHashMap<>();
        roundProperties.put("stageCode", keywordField());
        roundProperties.put("stageOrder", field("integer"));
        roundProperties.put("roundResult", keywordField());
        Map<String, Object> round = field("nested");
        round.put("properties", roundProperties);
        properties.put("rounds", round);
        return properties;
    }

    private Map<String, Object> textField() {
        Map<String, Object> field = new LinkedHashMap<>();
        field.put("type", "text");
        field.put("analyzer", "ik_max_word");
        field.put("search_analyzer", "ik_smart");
        return field;
    }

    private Map<String, Object> keywordField() {
        return field("keyword");
    }

    private Map<String, Object> field(String type) {
        Map<String, Object> field = new LinkedHashMap<>();
        field.put("type", type);
        return field;
    }

    private Map<String, Object> getMap(String path) throws IOException {
        Response response = perform(new Request("GET", path));
        return objectMapper.readValue(EntityUtils.toString(response.getEntity(), StandardCharsets.UTF_8), MAP);
    }

    private Map<String, Object> getMap(Request request) throws IOException {
        Response response = perform(request);
        return objectMapper.readValue(EntityUtils.toString(response.getEntity(), StandardCharsets.UTF_8), MAP);
    }

    private Response perform(Request request) throws IOException {
        return client().performRequest(request);
    }

    private RestClient client() {
        RestHighLevelClient high = clientProvider.getIfAvailable();
        return high == null ? null : high.getLowLevelClient();
    }

    public enum IndexResult {
        INDEXED, STALE_VERSION_IGNORED
    }
}
