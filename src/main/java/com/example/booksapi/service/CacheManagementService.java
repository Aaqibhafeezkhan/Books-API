package com.example.booksapi.service;

import com.example.booksapi.model.CacheClearResponse;
import com.example.booksapi.model.CacheStatsResponse;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.stats.CacheStats;
import org.springframework.cache.CacheManager;
import org.springframework.cache.caffeine.CaffeineCache;
import org.springframework.stereotype.Service;

/**
 * Reads statistics from and evicts entries of the Caffeine response cache.
 * Callers must enforce the management endpoint's access boundary first.
 */
@Service
public class CacheManagementService {
    public static final String CACHE_NAME = "bookSearches";

    private final CacheManager cacheManager;

    public CacheManagementService(CacheManager cacheManager) {
        this.cacheManager = cacheManager;
    }

    public CacheStatsResponse stats() {
        Cache<Object, Object> cache = nativeCache();
        cache.cleanUp();
        CacheStats stats = cache.stats();
        return new CacheStatsResponse(
                CACHE_NAME,
                cache.estimatedSize(),
                stats.hitCount(),
                stats.missCount(),
                stats.requestCount(),
                stats.hitRate(),
                stats.loadSuccessCount(),
                stats.loadFailureCount(),
                stats.evictionCount());
    }

    public CacheClearResponse clear() {
        Cache<Object, Object> cache = nativeCache();
        cache.cleanUp();
        long entriesCleared = cache.estimatedSize();
        cache.invalidateAll();
        cache.cleanUp();
        return new CacheClearResponse(CACHE_NAME, true, entriesCleared, cache.estimatedSize());
    }

    private Cache<Object, Object> nativeCache() {
        org.springframework.cache.Cache cache = cacheManager.getCache(CACHE_NAME);
        if (!(cache instanceof CaffeineCache caffeineCache)) {
            throw new IllegalStateException("Caffeine cache '" + CACHE_NAME + "' is not configured");
        }
        return caffeineCache.getNativeCache();
    }
}
