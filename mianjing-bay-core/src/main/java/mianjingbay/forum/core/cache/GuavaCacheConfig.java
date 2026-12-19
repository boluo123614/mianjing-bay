package mianjingbay.forum.core.cache;

import com.google.common.base.Ticker;
import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.google.common.util.concurrent.UncheckedExecutionException;
import org.springframework.cache.CacheManager;
import org.springframework.cache.concurrent.ConcurrentMapCache;
import org.springframework.cache.support.SimpleCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Arrays;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

@Configuration
public class GuavaCacheConfig {
    @Bean
    public CacheManager guavaCacheManager() {
        SimpleCacheManager manager = new SimpleCacheManager();
        manager.setCaches(Arrays.asList(
                sidebarCache("article", Ticker.systemTicker()),
                sidebarCache("column", Ticker.systemTicker())));
        return manager;
    }

    // asMap 是同一份 Guava 缓存的视图，Spring 的读取、失效和后台清理都作用于它。
    static ConcurrentMapCache sidebarCache(String name, Ticker ticker) {
        Cache<Object, Object> cache = CacheBuilder.newBuilder()
                .ticker(ticker)
                .initialCapacity(100)
                .maximumSize(200)
                .expireAfterWrite(5, TimeUnit.MINUTES)
                .build();
        return new ConcurrentMapCache(name, cache.asMap(), true) {
            // sync=true 时直接走 Guava 原子加载。31.1 的 asMap().computeIfAbsent
            // 在命中时也会刷新写入时间，导致热门配置无法按写入时间过期。
            @Override
            @SuppressWarnings("unchecked")
            public <T> T get(Object key, Callable<T> loader) {
                try {
                    return (T) fromStoreValue(cache.get(key, () -> toStoreValue(loader.call())));
                } catch (ExecutionException | UncheckedExecutionException ex) {
                    throw new ValueRetrievalException(key, loader, ex.getCause());
                }
            }
        };
    }
}
