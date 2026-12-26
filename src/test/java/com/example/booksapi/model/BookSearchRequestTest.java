package com.example.booksapi.model;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BookSearchRequestTest {

    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    @Test
    void relevanceIsTheDefaultSort() {
        BookSearchRequest request = new BookSearchRequest();
        request.setQuery("dune");

        assertEquals("relevance", request.getSort());
        assertTrue(validator.validate(request).isEmpty());
    }

    @Test
    void acceptsNonBlankGeneralQueries() {
        BookSearchRequest request = new BookSearchRequest();
        request.setQuery("  dune  ");

        assertTrue(validator.validate(request).isEmpty());
    }

    @Test
    void acceptsCompleteNonBlankFiltersWithoutAQuery() {
        for (String filterType : new String[]{"author", "subject", "isbn"}) {
            BookSearchRequest request = new BookSearchRequest();
            request.setFilterType(filterType);
            request.setFilterValue("Frank Herbert");

            assertTrue(validator.validate(request).isEmpty(), "Expected valid filter: " + filterType);
        }
    }

    @Test
    void rejectsMissingAndWhitespaceOnlySearchInput() {
        BookSearchRequest missing = new BookSearchRequest();
        assertFalse(validator.validate(missing).isEmpty());

        BookSearchRequest whitespace = new BookSearchRequest();
        whitespace.setQuery(" \t  ");
        assertFalse(validator.validate(whitespace).isEmpty());
    }

    @Test
    void rejectsIncompleteAndBlankFilterPairs() {
        BookSearchRequest missingValue = new BookSearchRequest();
        missingValue.setFilterType("author");
        assertFalse(validator.validate(missingValue).isEmpty());

        BookSearchRequest missingType = new BookSearchRequest();
        missingType.setFilterValue("Frank Herbert");
        assertFalse(validator.validate(missingType).isEmpty());

        BookSearchRequest blankValue = new BookSearchRequest();
        blankValue.setFilterType("author");
        blankValue.setFilterValue(" \t ");
        assertFalse(validator.validate(blankValue).isEmpty());
    }

    @Test
    void rejectsUnsupportedFilterTypes() {
        BookSearchRequest request = new BookSearchRequest();
        request.setFilterType("publisher");
        request.setFilterValue("Ace Books");

        assertTrue(validator.validate(request).stream()
                .anyMatch(violation -> violation.getPropertyPath().toString().equals("filterType")));
    }

    @Test
    void preservesPageAndSizeBoundaries() {
        BookSearchRequest valid = new BookSearchRequest();
        valid.setQuery("dune");
        valid.setPage(0);
        valid.setSize(100);
        assertTrue(validator.validate(valid).isEmpty());

        BookSearchRequest invalidPage = new BookSearchRequest();
        invalidPage.setQuery("dune");
        invalidPage.setPage(-1);
        assertFalse(validator.validate(invalidPage).isEmpty());

        BookSearchRequest invalidSize = new BookSearchRequest();
        invalidSize.setQuery("dune");
        invalidSize.setSize(101);
        assertFalse(validator.validate(invalidSize).isEmpty());
    }

    @Test
    void acceptsOnlyDocumentedSortValues() {
        for (String sort : new String[]{"relevance", "title", "newest", "oldest"}) {
            BookSearchRequest request = new BookSearchRequest();
            request.setQuery("dune");
            request.setSort(sort);
            assertTrue(validator.validate(request).isEmpty(), "Expected valid sort: " + sort);
        }
    }

    @Test
    void rejectsUnsupportedSortValues() {
        BookSearchRequest request = new BookSearchRequest();
        request.setQuery("dune");
        request.setSort("first_publish_year desc");

        assertTrue(validator.validate(request).stream()
                .anyMatch(violation -> violation.getPropertyPath().toString().equals("sort")));
    }
}
