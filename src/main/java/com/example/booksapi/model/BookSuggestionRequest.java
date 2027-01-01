package com.example.booksapi.model;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.Locale;

@Data
public class BookSuggestionRequest {
    @NotNull(message = "query is required")
    @Size(min = 2, max = 100, message = "query must be 2 to 100 characters long")
    private String query;

    @Min(value = 1, message = "limit must be at least 1")
    @Max(value = 10, message = "limit must not exceed 10")
    private int limit = 5;

    /** Outer spaces don't count towards the length. */
    public void setQuery(String query) {
        this.query = query == null ? null : query.strip().replaceAll("\\s+", " ");
    }

    public String getNormalizedQuery() {
        return query == null ? null : query.replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }
}
