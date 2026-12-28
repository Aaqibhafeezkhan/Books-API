package com.example.booksapi.controller;

import com.example.booksapi.config.GlobalExceptionHandler;
import com.example.booksapi.model.Book;
import com.example.booksapi.model.BookResponse;
import com.example.booksapi.model.BookSearchRequest;
import com.example.booksapi.service.OpenLibraryService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(BookController.class)
@Import(GlobalExceptionHandler.class)
class BookControllerConditionalGetTest {
    @Autowired private MockMvc mockMvc;
    @MockBean private OpenLibraryService openLibraryService;

    private static BookResponse response(String title) {
        Book book = new Book();
        book.setKey("/works/OL1W");
        book.setTitle(title);
        book.setAuthors(List.of("Frank Herbert"));
        book.setPublishYear("1965");
        book.setSubjects(List.of("Science fiction"));
        book.setIsbn("9780441172719");
        book.setCoverUrl("https://covers.openlibrary.org/b/id/1-L.jpg");
        BookResponse response = new BookResponse();
        response.setBooks(List.of(book));
        response.setPage(0);
        response.setSize(10);
        response.setTotalElements(1);
        response.setTotalPages(1);
        return response;
    }

    private static MockHttpServletRequestBuilder search(String ifNoneMatch, String... params) {
        MockHttpServletRequestBuilder builder = get("/api/books/search");
        for (int i = 0; i < params.length; i += 2) {
            builder.param(params[i], params[i + 1]);
        }
        if (ifNoneMatch != null) {
            builder.header(HttpHeaders.IF_NONE_MATCH, ifNoneMatch);
        }
        return builder;
    }

    private String etagFor(String... params) throws Exception {
        return mockMvc.perform(search(null, params))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getHeader(HttpHeaders.ETAG);
    }

    @Test
    void returnsAStrongEtagForSuccessfulSearch() throws Exception {
        when(openLibraryService.searchBooks(any())).thenReturn(response("Dune"));

        mockMvc.perform(search(null, "query", "dune"))
                .andExpect(status().isOk())
                .andExpect(header().exists(HttpHeaders.ETAG))
                .andExpect(jsonPath("$.books[0].title").value("Dune"));
    }

    @Test
    void returnsNotModifiedWithoutABodyWhenIfNoneMatchMatches() throws Exception {
        when(openLibraryService.searchBooks(any())).thenReturn(response("Dune"));
        String etag = etagFor("query", "dune");
        assertThat(etag).matches("\"[0-9a-f]{64}\"");

        MvcResult result = mockMvc.perform(search(etag, "query", "dune"))
                .andExpect(status().isNotModified())
                .andExpect(header().string(HttpHeaders.ETAG, etag))
                .andExpect(content().string(""))
                .andReturn();
        assertThat(result.getResponse().getContentAsByteArray()).isEmpty();
    }

    @Test
    void returnsTheFullResponseForAStaleValidator() throws Exception {
        when(openLibraryService.searchBooks(any())).thenReturn(response("Dune"));
        String etag = etagFor("query", "dune");

        mockMvc.perform(search("\"stale-validator\"", "query", "dune"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ETAG, etag))
                .andExpect(jsonPath("$.books[0].title").value("Dune"));
    }

    @Test
    void acceptsWeakListedAndWildcardValidators() throws Exception {
        when(openLibraryService.searchBooks(any())).thenReturn(response("Dune"));
        String etag = etagFor("query", "dune");

        mockMvc.perform(search("W/" + etag, "query", "dune"))
                .andExpect(status().isNotModified())
                .andExpect(header().string(HttpHeaders.ETAG, etag));
        mockMvc.perform(search("\"other\", " + etag + ", W/\"another\"", "query", "dune"))
                .andExpect(status().isNotModified())
                .andExpect(header().string(HttpHeaders.ETAG, etag));
        mockMvc.perform(search("*", "query", "dune"))
                .andExpect(status().isNotModified())
                .andExpect(header().string(HttpHeaders.ETAG, etag));
    }

    @Test
    void ignoresNonMatchingAndMalformedValidators() throws Exception {
        when(openLibraryService.searchBooks(any())).thenReturn(response("Dune"));

        for (String header : List.of("\"other\"", "\"other\", W/\"another\"", "not-quoted", "\"unbalanced", "W/")) {
            mockMvc.perform(search(header, "query", "dune"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.books[0].title").value("Dune"));
        }
        mockMvc.perform(search("   ", "query", "dune"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.books[0].title").value("Dune"));
    }

    @Test
    void changesTheEtagWhenRequestParametersChange() throws Exception {
        when(openLibraryService.searchBooks(any())).thenReturn(response("Dune"));

        Set<String> etags = new java.util.HashSet<>(List.of(
                etagFor("query", "dune"),
                etagFor("query", "dune", "page", "1"),
                etagFor("query", "dune", "size", "20"),
                etagFor("query", "dune", "sort", "title"),
                etagFor("query", "dune", "sort", "oldest"),
                etagFor("query", "dune messiah"),
                etagFor("filterType", "author", "filterValue", "Frank Herbert"),
                etagFor("filterType", "isbn", "filterValue", "9780441172719")));

        assertThat(etags).allMatch(etag -> etag.matches("\"[0-9a-f]{64}\"")).hasSize(8);
    }

    @Test
    void changesTheEtagWhenMappedResponseContentChanges() throws Exception {
        when(openLibraryService.searchBooks(any())).thenReturn(response("Dune"), response("Dune Messiah"));
        String first = etagFor("query", "dune");

        MvcResult second = mockMvc.perform(search(first, "query", "dune"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.books[0].title").value("Dune Messiah"))
                .andReturn();
        String secondEtag = second.getResponse().getHeader(HttpHeaders.ETAG);

        assertThat(secondEtag).matches("\"[0-9a-f]{64}\"").isNotEqualTo(first);
    }

    @Test
    void validationErrorsHaveNoEtag() throws Exception {
        mockMvc.perform(get("/api/books/search"))
                .andExpect(status().isBadRequest())
                .andExpect(header().doesNotExist(HttpHeaders.ETAG))
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));
    }
}
