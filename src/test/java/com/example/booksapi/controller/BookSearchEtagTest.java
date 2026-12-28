package com.example.booksapi.controller;

import com.example.booksapi.model.Book;
import com.example.booksapi.model.BookResponse;
import com.example.booksapi.model.BookSearchRequest;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class BookSearchEtagTest {
    private final ObjectMapper objectMapper = new ObjectMapper();

    private static BookResponse response(String title) {
        Book book = new Book();
        book.setKey("/works/OL1W");
        book.setTitle(title);
        BookResponse response = new BookResponse();
        response.setBooks(List.of(book));
        response.setPage(0);
        response.setSize(10);
        response.setTotalElements(1);
        response.setTotalPages(1);
        return response;
    }

    private static BookSearchRequest request(String query) {
        BookSearchRequest request = new BookSearchRequest();
        request.setQuery(query);
        return request;
    }

    @Test
    void createsAQuotedSha256StrongTag() {
        String etag = BookSearchEtag.create(request("dune"), response("Dune"), objectMapper);

        assertThat(etag).matches("\"[0-9a-f]{64}\"");
        assertThat(BookSearchEtag.create(request("dune"), response("Dune"), objectMapper)).isEqualTo(etag);
    }

    @Test
    void distinguishesNullEmptyAndDifferentArgumentValues() {
        assertThat(BookSearchEtag.create(request(null), response("Dune"), objectMapper))
                .isNotEqualTo(BookSearchEtag.create(request(""), response("Dune"), objectMapper));

        BookSearchRequest sortA = request("dune");
        sortA.setSort("title");
        BookSearchRequest sortB = request("dune");
        sortB.setSort("newest");
        assertThat(BookSearchEtag.create(sortA, response("Dune"), objectMapper))
                .isNotEqualTo(BookSearchEtag.create(sortB, response("Dune"), objectMapper));

        // Adjacent fields must not run together: ("ab", "c") differs from ("a", "bc").
        BookSearchRequest ab = request("ab");
        ab.setFilterType("c");
        BookSearchRequest a = request("a");
        a.setFilterType("bc");
        assertThat(BookSearchEtag.create(ab, response("Dune"), objectMapper))
                .isNotEqualTo(BookSearchEtag.create(a, response("Dune"), objectMapper));
    }

    @Test
    void reflectsEveryMappedResponseField() {
        String base = BookSearchEtag.create(request("dune"), response("Dune"), objectMapper);

        BookResponse changedTitle = response("Dune Messiah");
        assertThat(BookSearchEtag.create(request("dune"), changedTitle, objectMapper)).isNotEqualTo(base);

        BookResponse extraBook = response("Dune");
        extraBook.setBooks(new ArrayList<>(List.of(extraBook.getBooks().get(0), new Book())));
        assertThat(BookSearchEtag.create(request("dune"), extraBook, objectMapper)).isNotEqualTo(base);

        BookResponse changedTotal = response("Dune");
        changedTotal.setTotalElements(2);
        assertThat(BookSearchEtag.create(request("dune"), changedTotal, objectMapper)).isNotEqualTo(base);

        BookResponse changedPage = response("Dune");
        changedPage.setPage(1);
        assertThat(BookSearchEtag.create(request("dune"), changedPage, objectMapper)).isNotEqualTo(base);
    }

    @Test
    void matchesExactWeakListedAndWildcardValidators() {
        String etag = BookSearchEtag.create(request("dune"), response("Dune"), objectMapper);

        assertThat(BookSearchEtag.matchesIfNoneMatch(etag, etag)).isTrue();
        assertThat(BookSearchEtag.matchesIfNoneMatch("W/" + etag, etag)).isTrue();
        assertThat(BookSearchEtag.matchesIfNoneMatch("  " + etag + "  ", etag)).isTrue();
        assertThat(BookSearchEtag.matchesIfNoneMatch("\"a\", " + etag + ", \"b\"", etag)).isTrue();
        assertThat(BookSearchEtag.matchesIfNoneMatch("*", etag)).isTrue();
    }

    @Test
    void rejectsMissingNonMatchingAndMalformedValidators() {
        String etag = BookSearchEtag.create(request("dune"), response("Dune"), objectMapper);
        String other = BookSearchEtag.create(request("dune"), response("Dune Messiah"), objectMapper);

        assertThat(BookSearchEtag.matchesIfNoneMatch(null, etag)).isFalse();
        assertThat(BookSearchEtag.matchesIfNoneMatch("", etag)).isFalse();
        assertThat(BookSearchEtag.matchesIfNoneMatch("   ", etag)).isFalse();
        assertThat(BookSearchEtag.matchesIfNoneMatch(other, etag)).isFalse();
        assertThat(BookSearchEtag.matchesIfNoneMatch("\"a\", W/\"b\"", etag)).isFalse();
        assertThat(BookSearchEtag.matchesIfNoneMatch(etag.replace("\"", ""), etag)).isFalse();
        assertThat(BookSearchEtag.matchesIfNoneMatch("W/", etag)).isFalse();
        assertThat(BookSearchEtag.matchesIfNoneMatch("\"unbalanced", etag)).isFalse();
        assertThat(BookSearchEtag.matchesIfNoneMatch("\"a\"b\"", etag)).isFalse();
        assertThat(BookSearchEtag.matchesIfNoneMatch(etag, null)).isFalse();
    }

    @Test
    void keepsCommasInsideQuotedTagsTogether() {
        String etag = "\"abc,def\"";
        assertThat(BookSearchEtag.matchesIfNoneMatch("\"x\", \"abc,def\"", etag)).isTrue();
        assertThat(BookSearchEtag.matchesIfNoneMatch("\"abc,def\", \"x\"", etag)).isTrue();
    }
}
