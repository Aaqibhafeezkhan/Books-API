package com.example.booksapi.model;

public record CacheClearResponse(
        String cache,
        boolean cleared,
        long entriesCleared,
        long size) {
}
