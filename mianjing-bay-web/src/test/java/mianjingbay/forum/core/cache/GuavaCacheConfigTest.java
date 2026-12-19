package mianjingbay.forum.core.cache;

import com.google.common.base.Ticker;
import mianjingbay.forum.api.model.enums.ConfigTypeEnum;
import mianjingbay.forum.api.model.vo.banner.ConfigReq;
import mianjingbay.forum.core.senstive.SensitiveService;
import mianjingbay.forum.core.util.MarkdownConverter;
import mianjingbay.forum.service.article.repository.dao.ArticleDao;
import mianjingbay.forum.service.article.service.ArticleReadService;
import mianjingbay.forum.service.config.repository.dao.ConfigDao;
import mianjingbay.forum.service.config.repository.entity.ConfigDO;
import mianjingbay.forum.service.config.service.ConfigService;
import mianjingbay.forum.service.config.service.impl.ConfigSettingServiceImpl;
import mianjingbay.forum.service.rank.service.UserActivityRankService;
import mianjingbay.forum.service.sensitive.service.SensitiveBypassService;
import mianjingbay.forum.service.sidebar.service.SidebarServiceImpl;
import mianjingbay.forum.web.admin.rest.ConfigSettingrRestController;
import org.junit.jupiter.api.Test;
import org.springframework.cache.Cache;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

import java.util.Collections;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class GuavaCacheConfigTest {
    @EnableCaching(proxyTargetClass = true)
    static class Caching {}

    @Test
    void readsDoNotExtendFiveMinuteLifetimeAndCapacityIsBounded() {
        AtomicLong minutes = new AtomicLong();
        Cache cache = GuavaCacheConfig.sidebarCache("article", new Ticker() {
            @Override public long read() {
                return TimeUnit.MINUTES.toNanos(minutes.get());
            }
        });
        cache.put("entry", "first");
        minutes.set(4);
        assertEquals("first", cache.get("entry", () -> "second"));
        minutes.set(5);
        assertEquals("second", cache.get("entry", () -> "second"));
        for (int i = 0; i < 400; i++) {
            cache.put(i, i);
        }
        assertTrue(((Map<?, ?>) cache.getNativeCache()).size() <= 200);
    }

    @Test
    void sidebarUsesSpringProxyAndRefreshesAfterAdminChanges() {
        try (AnnotationConfigApplicationContext ctx = new AnnotationConfigApplicationContext()) {
            ConfigService configs = mock(ConfigService.class);
            ConfigDao dao = mock(ConfigDao.class);
            when(dao.getById(1)).thenReturn(new ConfigDO());
            when(configs.getConfigList(any())).thenReturn(Collections.emptyList());
            ctx.getBeanFactory().registerSingleton("configService", configs);
            ctx.getBeanFactory().registerSingleton("configDao", dao);
            ctx.getBeanFactory().registerSingleton("articleDao", mock(ArticleDao.class));
            ctx.getBeanFactory().registerSingleton("articleReadService", mock(ArticleReadService.class));
            ctx.getBeanFactory().registerSingleton("sensitiveService", mock(SensitiveService.class));
            ctx.getBeanFactory().registerSingleton("sensitiveBypassService", mock(SensitiveBypassService.class));
            ctx.getBeanFactory().registerSingleton("userActivityRankService", mock(UserActivityRankService.class));
            ctx.register(Caching.class, GuavaCacheConfig.class, SidebarServiceImpl.class,
                    ConfigSettingServiceImpl.class, ConfigSettingrRestController.class);
            ctx.refresh();
            SidebarServiceImpl sidebar = ctx.getBean(SidebarServiceImpl.class);
            ConfigSettingrRestController admin = ctx.getBean(ConfigSettingrRestController.class);
            Runnable read = () -> {
                sidebar.pdfSideBar();
                sidebar.queryColumnSidebarList();
            };
            read.run();
            read.run();
            verify(configs).getConfigList(ConfigTypeEnum.PDF);
            verify(configs).getConfigList(ConfigTypeEnum.COLUMN);
            admin.refresh();
            read.run();
            admin.save(new ConfigReq());
            read.run();
            admin.operate(1, 1);
            read.run();
            admin.delete(1);
            read.run();
            verify(configs, times(5)).getConfigList(ConfigTypeEnum.PDF);
            verify(configs, times(5)).getConfigList(ConfigTypeEnum.COLUMN);
        }
    }

    @Test
    void concurrentLoadsShareOneValue() throws Exception {
        Cache cache = GuavaCacheConfig.sidebarCache("column", Ticker.systemTicker());
        CountDownLatch ready = new CountDownLatch(2);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Callable<Object> task = () -> {
                ready.countDown();
                assertTrue(ready.await(5, TimeUnit.SECONDS));
                return cache.get("columnSidebar", Object::new);
            };
            Future<Object> first = pool.submit(task);
            Future<Object> second = pool.submit(task);
            assertSame(first.get(5, TimeUnit.SECONDS), second.get(5, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void failedLoadPreservesCauseAndCanBeRetried() {
        Cache cache = GuavaCacheConfig.sidebarCache("article", Ticker.systemTicker());
        IllegalStateException cause = new IllegalStateException("load failed");
        Cache.ValueRetrievalException failure = assertThrows(Cache.ValueRetrievalException.class,
                () -> cache.get("sideBar", () -> { throw cause; }));
        assertSame(cause, failure.getCause());
        assertEquals("retry", cache.get("sideBar", () -> "retry"));
    }

    @Test
    void markdownUsesContentAsKey() {
        assertEquals("", MarkdownConverter.markdownToHtml(null));
        String html = MarkdownConverter.markdownToHtml("**one**");
        assertTrue(html.contains("<strong>one</strong>"));
        assertSame(html, MarkdownConverter.markdownToHtml(new String("**one**")));
        assertTrue(MarkdownConverter.markdownToHtml("**two**").contains("<strong>two</strong>"));
    }
}
