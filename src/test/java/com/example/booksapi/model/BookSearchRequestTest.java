package com.example.booksapi.model;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BookSearchRequestTest {

    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    @Test
    void relevanceIsTheDefaultSort() {
        BookSearchRequest request = new BookSearchRequest();

        assertEquals("relevance", request.getSort());
        assertTrue(validator.validate(request).isEmpty());
    }

    @Test
    void acceptsOnlyDocumentedSortValues() {
        for (String sort : new String[]{"relevance", "title", "newest", "oldest"}) {
            BookSearchRequest request = new BookSearchRequest();
            request.setSort(sort);
            assertTrue(validator.validate(request).isEmpty(), "Expected valid sort: " + sort);
        }
    }

    @Test
    void rejectsUnsupportedSortValues() {
        BookSearchRequest request = new BookSearchRequest();
        request.setSort("first_publish_year desc");

        assertTrue(validator.validate(request).stream()
                .anyMatch(violation -> violation.getPropertyPath().toString().equals("sort")));
    }
}
