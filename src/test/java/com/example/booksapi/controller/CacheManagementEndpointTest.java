package com.example.booksapi.controller;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.stats.CacheStats;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cache.CacheManager;
import org.springframework.cache.caffeine.CaffeineCache;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "books.cache.management.enabled=true",
        "books.cache.management.token=" + CacheManagementEndpointTest.TOKEN
})
class CacheManagementEndpointTest {
    static final String TOKEN = "test-cache-admin-token-0123456789";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private CacheManager cacheManager;

    private Cache<Object, Object> cache() {
        CaffeineCache cache = (CaffeineCache) cacheManager.getCache("bookSearches");
        return cache.getNativeCache();
    }

    @BeforeEach
    void clearCache() {
        Cache<Object, Object> cache = cache();
        cache.invalidateAll();
        cache.cleanUp();
    }

    @Test
    void rejectsRequestsWithoutAValidToken() throws Exception {
        cache().put("dune", "cached-response");

        mockMvc.perform(get("/api/cache/stats"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.errorCode").value("UNAUTHORIZED"))
                .andExpect(jsonPath("$.path").value("/api/cache/stats"));
        mockMvc.perform(get("/api/cache/stats").header(CacheManagementController.TOKEN_HEADER, "wrong-token"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("UNAUTHORIZED"));
        mockMvc.perform(get("/api/cache/stats").header(CacheManagementController.TOKEN_HEADER, TOKEN + "-extra"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(delete("/api/cache/bookSearches").header(CacheManagementController.TOKEN_HEADER, "wrong-token"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.path").value("/api/cache/bookSearches"));

        assertEquals("cached-response", cache().getIfPresent("dune"),
                "an unauthorized request must not evict entries");
    }

    @Test
    void reportsCacheStatistics() throws Exception {
        Cache<Object, Object> cache = cache();
        CacheStats before = cache.stats();

        cache.get("dune", key -> "response-one");
        cache.get("dune", key -> "response-one");
        cache.get("foundation", key -> "response-two");
        cache.cleanUp();
        CacheStats after = cache.stats();

        assertEquals(before.hitCount() + 1, after.hitCount());
        assertEquals(before.missCount() + 2, after.missCount());
        assertEquals(before.requestCount() + 3, after.requestCount());
        assertEquals(before.loadSuccessCount() + 2, after.loadSuccessCount());
        long size = cache.estimatedSize();
        assertEquals(2, size);

        mockMvc.perform(get("/api/cache/stats").header(CacheManagementController.TOKEN_HEADER, TOKEN))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")))
                .andExpect(jsonPath("$.cache").value("bookSearches"))
                .andExpect(jsonPath("$.size").value((int) size))
                .andExpect(jsonPath("$.hitCount").value((int) after.hitCount()))
                .andExpect(jsonPath("$.missCount").value((int) after.missCount()))
                .andExpect(jsonPath("$.requestCount").value((int) after.requestCount()))
                .andExpect(jsonPath("$.loadCount").value((int) after.loadSuccessCount()))
                .andExpect(jsonPath("$.loadFailureCount").value((int) after.loadFailureCount()))
                .andExpect(jsonPath("$.evictionCount").value((int) after.evictionCount()))
                .andExpect(jsonPath("$.hitRate").isNumber());
    }

    @Test
    void evictsAllEntriesAndReportsHowManyWereRemoved() throws Exception {
        Cache<Object, Object> cache = cache();
        cache.put("dune", "response-one");
        cache.put("foundation", "response-two");
        cache.cleanUp();
        assertEquals(2, cache.estimatedSize());

        mockMvc.perform(delete("/api/cache/bookSearches").header(CacheManagementController.TOKEN_HEADER, TOKEN))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")))
                .andExpect(jsonPath("$.cache").value("bookSearches"))
                .andExpect(jsonPath("$.cleared").value(true))
                .andExpect(jsonPath("$.entriesCleared").value(2))
                .andExpect(jsonPath("$.size").value(0));

        assertNull(cache.getIfPresent("dune"));
        assertNull(cache.getIfPresent("foundation"));
        mockMvc.perform(get("/api/cache/stats").header(CacheManagementController.TOKEN_HEADER, TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.size").value(0));
    }

    @Test
    void clearingAnEmptyCacheIsSuccessful() throws Exception {
        mockMvc.perform(delete("/api/cache/bookSearches").header(CacheManagementController.TOKEN_HEADER, TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cleared").value(true))
                .andExpect(jsonPath("$.entriesCleared").value(0))
                .andExpect(jsonPath("$.size").value(0));
    }
}
