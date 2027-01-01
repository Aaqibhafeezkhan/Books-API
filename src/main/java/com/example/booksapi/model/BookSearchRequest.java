package com.example.booksapi.model;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class BookSearchRequest {
    /** Largest accepted zero-based page index; with size at most 100 this is at most 100,000 results deep. */
    public static final int MAX_PAGE = 1000;

    @Size(max = 200)
    private String query;

    @Pattern(regexp = "author|subject|isbn|publisher", message = "filterType must be one of: author, subject, isbn, publisher")
    private String filterType;

    @Size(max = 200)
    private String filterValue;

    @Min(value = 0, message = "page must be greater than or equal to 0")
    @Max(value = MAX_PAGE, message = "page must not exceed " + MAX_PAGE)
    private int page = 0;

    @Min(value = 1, message = "size must be at least 1")
    @Max(value = 100, message = "size must not exceed 100")
    private int size = 10;

    @Pattern(regexp = "relevance|title|newest|oldest", message = "sort must be one of: relevance, title, newest, oldest")
    private String sort = "relevance";

    @Pattern(regexp = "small|medium|large", message = "coverSize must be one of: small, medium, large")
    private String coverSize = "large";

    @AssertTrue(message = "filterType and filterValue must be provided together")
    public boolean isFilterComplete() {
        return (filterType == null) == (filterValue == null);
    }

    @AssertTrue(message = "Use either a free-text query or a field filter, not both")
    public boolean isQueryFilterExclusive() {
        return query == null || query.isBlank() || filterType == null;
    }

    @AssertTrue(message = "Provide a non-blank query or a complete non-blank filter")
    public boolean isSearchInputPresent() {
        boolean hasQuery = query != null && !query.isBlank();
        boolean hasFilter = filterType != null && filterValue != null && !filterValue.isBlank();
        return hasQuery || hasFilter;
    }
}
