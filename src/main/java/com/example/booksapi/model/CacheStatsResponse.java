package com.example.booksapi.model;

public record CacheStatsResponse(
        String cache,
        long size,
        long hitCount,
        long missCount,
        long requestCount,
        double hitRate,
        long loadCount,
        long loadFailureCount,
        long evictionCount) {
}
