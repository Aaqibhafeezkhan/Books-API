package com.example.booksapi.model;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BookSearchRequestTest {

    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    @Test
    void acceptsPageZeroAndTheMaximumPage() {
        BookSearchRequest zero = new BookSearchRequest();
        zero.setQuery("dune");
        zero.setPage(0);
        assertTrue(validator.validate(zero).isEmpty());

        BookSearchRequest maximum = new BookSearchRequest();
        maximum.setQuery("dune");
        maximum.setPage(BookSearchRequest.MAX_PAGE);
        assertTrue(validator.validate(maximum).isEmpty());
    }

    @Test
    void rejectsAPageAboveTheMaximum() {
        for (int page : new int[]{BookSearchRequest.MAX_PAGE + 1, Integer.MAX_VALUE}) {
            BookSearchRequest request = new BookSearchRequest();
            request.setQuery("dune");
            request.setPage(page);

            Set<ConstraintViolation<BookSearchRequest>> violations = validator.validate(request);

            assertEquals(1, violations.size(), "Expected one violation for page " + page);
            assertEquals("page must not exceed " + BookSearchRequest.MAX_PAGE,
                    violations.iterator().next().getMessage());
        }
    }

    @Test
    void relevanceIsTheDefaultSort() {
        BookSearchRequest request = new BookSearchRequest();
        request.setQuery("dune");

        assertEquals("relevance", request.getSort());
        assertTrue(validator.validate(request).isEmpty());
    }

    @Test
    void largeIsTheDefaultCoverSizeAndOnlyDocumentedSizesAreAccepted() {
        BookSearchRequest request = new BookSearchRequest();
        request.setQuery("dune");
        assertEquals("large", request.getCoverSize());
        assertTrue(validator.validate(request).isEmpty());

        for (String coverSize : new String[]{"small", "medium", "large"}) {
            request.setCoverSize(coverSize);
            assertTrue(validator.validate(request).isEmpty(), "Expected valid coverSize: " + coverSize);
        }

        for (String coverSize : new String[]{"S", "extra-large", "../large", ""}) {
            request.setCoverSize(coverSize);
            assertTrue(validator.validate(request).stream()
                            .anyMatch(violation -> violation.getPropertyPath().toString().equals("coverSize")),
                    "Expected coverSize violation for: " + coverSize);
        }
    }

    @Test
    void acceptsNonBlankGeneralQueries() {
        BookSearchRequest request = new BookSearchRequest();
        request.setQuery("  dune  ");

        assertTrue(validator.validate(request).isEmpty());
    }

    @Test
    void acceptsCompleteNonBlankFiltersWithoutAQuery() {
        for (String filterType : new String[]{"author", "subject", "isbn", "publisher"}) {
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
        request.setFilterType("title");
        request.setFilterValue("Dune");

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
    void rejectsCombiningNonBlankQueryWithFieldFilters() {
        for (String filterType : new String[]{"author", "subject", "isbn", "publisher"}) {
            BookSearchRequest request = new BookSearchRequest();
            request.setQuery("Dune");
            request.setFilterType(filterType);
            request.setFilterValue("Frank Herbert");

            assertTrue(validator.validate(request).stream()
                    .anyMatch(violation -> violation.getPropertyPath().toString().equals("queryFilterExclusive")),
                    "Expected combined query and " + filterType + " filter to be rejected");
        }
    }

    @Test
    void acceptsBlankQueryAlongsideACompleteFieldFilter() {
        BookSearchRequest request = new BookSearchRequest();
        request.setQuery("   ");
        request.setFilterType("author");
        request.setFilterValue("Frank Herbert");

        assertTrue(validator.validate(request).isEmpty());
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
