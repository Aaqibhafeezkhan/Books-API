package com.example.booksapi.controller;

import com.example.booksapi.config.GlobalExceptionHandler;
import com.example.booksapi.model.BookResponse;
import com.example.booksapi.model.BookSearchRequest;
import com.example.booksapi.service.OpenLibraryService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.hamcrest.Matchers;
import org.springframework.web.client.RestTemplate;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(BookController.class)
@Import(GlobalExceptionHandler.class)
class BookControllerTest {
    @Autowired private MockMvc mockMvc;
    @MockBean private OpenLibraryService openLibraryService;

    @Test
    void malformedUpstreamEnvelopeReturnsSafeBadGatewayResponse() throws Exception {
        RestTemplate upstream = mock(RestTemplate.class);
        JsonNode payload = new ObjectMapper().readTree("{\"numFound\":0,\"docs\":\"private upstream body\"}");
        when(upstream.getForObject(anyString(), eq(JsonNode.class))).thenReturn(payload);
        OpenLibraryService service = new OpenLibraryService(upstream);
        when(openLibraryService.searchBooks(any())).thenAnswer(call -> service.searchBooks(call.getArgument(0)));

        mockMvc.perform(get("/api/books/search").param("query", "dune"))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.status").value(502))
                .andExpect(jsonPath("$.errorCode").value("UPSTREAM_HTTP_ERROR"))
                .andExpect(jsonPath("$.message").value("The book service returned an unexpected response"))
                .andExpect(jsonPath("$.path").value("/api/books/search"))
                .andExpect(jsonPath("$.timestamp").isString())
                .andExpect(jsonPath("$.fieldErrors").isEmpty())
                .andExpect(content().string(Matchers.not(Matchers.containsString("private upstream body"))));
    }

    @Test
    void returnsSearchResults() throws Exception {
        BookResponse response = new BookResponse();
        response.setBooks(List.of());
        response.setPage(0);
        response.setSize(10);
        response.setTotalElements(0);
        response.setTotalPages(0);
        when(openLibraryService.searchBooks(any())).thenReturn(response);
        mockMvc.perform(get("/api/books/search").param("query", "dune"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.books").isArray())
                .andExpect(jsonPath("$.page").value(0));
    }

    @Test
    void exposesTheVersionedSearchEndpointWithTheSameResponseContract() throws Exception {
        BookResponse response = new BookResponse();
        response.setBooks(List.of());
        response.setPage(0);
        response.setSize(10);
        response.setTotalElements(0);
        response.setTotalPages(0);
        when(openLibraryService.searchBooks(any())).thenReturn(response);

        mockMvc.perform(get("/api/v1/books/search").param("query", "dune"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.books").isArray())
                .andExpect(jsonPath("$.page").value(0));
    }

    @Test
    void validatesRequestsOnTheVersionedSearchEndpoint() throws Exception {
        mockMvc.perform(get("/api/v1/books/search"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.path").value("/api/v1/books/search"))
                .andExpect(jsonPath("$.fieldErrors").exists());
    }

    @Test
    void rejectsAPageAboveTheMaximum() throws Exception {
        mockMvc.perform(get("/api/books/search")
                        .param("query", "dune")
                        .param("page", String.valueOf(BookSearchRequest.MAX_PAGE + 1)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.fieldErrors.page").value("page must not exceed " + BookSearchRequest.MAX_PAGE));
    }

    @Test
    void rejectsAQueryCombinedWithAFieldFilterBeforeCallingTheService() throws Exception {
        mockMvc.perform(get("/api/books/search")
                        .param("query", "Dune")
                        .param("filterType", "author")
                        .param("filterValue", "Frank Herbert"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.fieldErrors.queryFilterExclusive")
                        .value("Use either a free-text query or a field filter, not both"));
    }

    @Test
    void returnsStructuredValidationErrorsForMissingSearchInput() throws Exception {
        mockMvc.perform(get("/api/books/search"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.path").value("/api/books/search"))
                .andExpect(jsonPath("$.fieldErrors").exists());
    }

    @Test
    void rejectsAnOversizedRawSuggestionQueryBeforeCallingService() throws Exception {
        String query = "dune" + " ".repeat(100) + "fiction";

        mockMvc.perform(get("/api/v1/books/suggestions").param("query", query))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.fieldErrors.query")
                        .value("query must be 2 to 100 characters long"));

        verify(openLibraryService, never()).suggestBooks(any());
    }

}
