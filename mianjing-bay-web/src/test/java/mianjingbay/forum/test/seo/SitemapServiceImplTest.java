package mianjingbay.forum.test.seo;

import com.baomidou.mybatisplus.extension.conditions.query.LambdaQueryChainWrapper;
import mianjingbay.forum.api.model.vo.article.dto.SimpleArticleDTO;
import mianjingbay.forum.core.cache.RedisClient;
import mianjingbay.forum.service.article.repository.dao.ArticleDao;
import mianjingbay.forum.service.article.repository.dao.ColumnArticleDao;
import mianjingbay.forum.service.article.repository.dao.ColumnDao;
import mianjingbay.forum.service.article.repository.entity.ArticleDO;
import mianjingbay.forum.service.article.repository.entity.ColumnArticleDO;
import mianjingbay.forum.service.article.repository.entity.ColumnInfoDO;
import mianjingbay.forum.service.article.repository.mapper.ArticleMapper;
import mianjingbay.forum.service.sitemap.service.impl.SitemapServiceImpl;
import mianjingbay.forum.service.statistics.service.CountService;
import mianjingbay.forum.web.front.home.SiteMapController;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.test.util.ReflectionTestUtils;

import java.sql.Timestamp;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.LongStream;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

public class SitemapServiceImplTest {
    private static final String SITE = "https://mianjing-bay.example";

    private final ArticleDao articleDao = mock(ArticleDao.class);
    private final ArticleMapper articleMapper = mock(ArticleMapper.class);
    private final ColumnArticleDao columnArticleDao = mock(ColumnArticleDao.class);
    private final RedisConnection connection = mock(RedisConnection.class);
    private RedisTemplate<String, String> previousRedis;
    private SitemapServiceImpl service;
    private MockMvc mvc;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        ColumnDao columnDao = mock(ColumnDao.class);
        LambdaQueryChainWrapper<ColumnInfoDO> columns = mock(LambdaQueryChainWrapper.class, RETURNS_SELF);
        when(columnDao.lambdaQuery()).thenReturn(columns);
        when(columns.list()).thenReturn(Collections.emptyList());
        when(articleDao.getBaseMapper()).thenReturn(articleMapper);

        RedisTemplate<String, String> redis = mock(RedisTemplate.class);
        when(redis.execute(any(RedisCallback.class))).thenAnswer(call ->
                ((RedisCallback<?>) call.getArgument(0)).doInRedis(connection));
        Map<byte[], byte[]> cached = new HashMap<>();
        when(connection.hGetAll(any(byte[].class))).thenAnswer(call -> new HashMap<>(cached));
        doAnswer(call -> {
            Map<byte[], byte[]> fields = call.getArgument(1);
            if (fields.isEmpty()) {
                throw new IllegalArgumentException("Map must not be empty");
            }
            cached.putAll(fields);
            return null;
        }).when(connection).hMSet(any(byte[].class), anyMap());

        service = new SitemapServiceImpl();
        ReflectionTestUtils.setField(service, "host", SITE);
        ReflectionTestUtils.setField(service, "websiteName", "Test Site");
        ReflectionTestUtils.setField(service, "environment", new MockEnvironment());
        ReflectionTestUtils.setField(service, "articleDao", articleDao);
        ReflectionTestUtils.setField(service, "columnDao", columnDao);
        ReflectionTestUtils.setField(service, "columnArticleDao", columnArticleDao);
        ReflectionTestUtils.setField(service, "countService", mock(CountService.class));

        SiteMapController controller = new SiteMapController();
        ReflectionTestUtils.setField(controller, "sitemapService", service);
        mvc = MockMvcBuilders.standaloneSetup(controller).build();
        previousRedis = (RedisTemplate<String, String>) ReflectionTestUtils.getField(RedisClient.class, "template");
        RedisClient.register(redis);
    }

    @AfterEach
    void restoreRedis() {
        RedisClient.register(previousRedis);
    }

    @Test
    void emptySiteReturnsBasicSeoResourcesWithoutWritingAnEmptyHash() throws Exception {
        when(articleMapper.listArticlesOrderById(0L, 100)).thenReturn(Collections.emptyList());

        mvc.perform(get("/sitemap.xml")).andExpect(status().isOk())
                .andExpect(content().string(containsString("<loc>" + SITE + "/</loc>")))
                .andExpect(content().string(containsString("<loc>" + SITE + "/column</loc>")))
                .andExpect(content().string(not(containsString("/article/detail/"))));
        mvc.perform(get("/llms.txt")).andExpect(status().isOk())
                .andExpect(content().string(containsString("# Test Site")))
                .andExpect(content().string(containsString(SITE + "/sitemap.xml")))
                .andExpect(content().string(containsString(SITE + "/\n")))
                .andExpect(content().string(not(containsString("/article/detail/"))));

        verify(connection, never()).hMSet(any(byte[].class), anyMap());
    }

    @Test
    void populatedSiteKeepsCanonicalAndFallbackArticleLinks() throws Exception {
        when(articleMapper.listArticlesOrderById(0L, 100)).thenReturn(
                Arrays.asList(scanEntry(11L), scanEntry(12L), scanEntry(13L)));

        ArticleDO canonical = new ArticleDO();
        canonical.setId(11L);
        canonical.setTitle("Canonical");
        canonical.setUrlSlug("java-interview");
        ArticleDO legacy = new ArticleDO();
        legacy.setId(12L);
        legacy.setTitle("Legacy");
        ArticleDO columnArticle = new ArticleDO();
        columnArticle.setId(13L);
        columnArticle.setTitle("Column");
        when(articleDao.listPublished(any())).thenReturn(Arrays.asList(canonical, legacy, columnArticle));
        ColumnArticleDO column = new ColumnArticleDO();
        column.setColumnId(9L);
        column.setSection(2);
        when(columnArticleDao.selectColumnArticleByArticleId(13L)).thenReturn(column);

        mvc.perform(get("/sitemap.xml")).andExpect(status().isOk())
                .andExpect(content().string(containsString("<loc>" + SITE + "/java-interview</loc>")))
                .andExpect(content().string(containsString("<loc>" + SITE + "/article/detail/12</loc>")))
                .andExpect(content().string(containsString("<loc>" + SITE + "/column/9/2</loc>")));
        mvc.perform(get("/llms.txt")).andExpect(status().isOk())
                .andExpect(content().string(containsString("[Canonical](" + SITE + "/java-interview)")))
                .andExpect(content().string(containsString("[Legacy](" + SITE + "/article/detail/12)")))
                .andExpect(content().string(containsString("[Column](" + SITE + "/column/9/2)")));

        verify(connection).hMSet(any(byte[].class), anyMap());
    }

    @Test
    void refreshStopsOnAnEmptyPageAfterAFullBatch() {
        List<SimpleArticleDTO> fullBatch = LongStream.rangeClosed(1, 100)
                .mapToObj(this::scanEntry)
                .collect(Collectors.toList());
        when(articleMapper.listArticlesOrderById(0L, 100)).thenReturn(fullBatch);
        when(articleMapper.listArticlesOrderById(100L, 100)).thenReturn(Collections.emptyList());

        service.refreshSitemap();

        verify(articleMapper).listArticlesOrderById(100L, 100);
        verify(connection).hMSet(any(byte[].class), anyMap());
    }

    private SimpleArticleDTO scanEntry(long id) {
        SimpleArticleDTO article = new SimpleArticleDTO();
        article.setId(id);
        article.setCreateTime(new Timestamp(1700000000000L));
        return article;
    }

    @Test
    public void robotsTxtBlocksGeneratedApiAndPrivateEntrypoints() {
        SitemapServiceImpl service = new SitemapServiceImpl();
        ReflectionTestUtils.setField(service, "host", "https://paicoding.com");
        ReflectionTestUtils.setField(service, "environment", new MockEnvironment());

        String robots = service.getRobotsTxt();

        assertTrue(robots.contains("Disallow: /*/api/"));
        assertTrue(robots.contains("Disallow: /search/api/"));
        assertTrue(robots.contains("Disallow: /user/\n"));
        assertTrue(robots.contains("Disallow: /wx/"));
        assertTrue(robots.contains("Sitemap: https://paicoding.com/sitemap.xml"));
    }
}
