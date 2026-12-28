package com.example.booksapi.controller;

import com.example.booksapi.config.GlobalExceptionHandler;
import com.example.booksapi.model.BookResponse;
import com.example.booksapi.model.BookSearchRequest;
import com.example.booksapi.service.OpenLibraryService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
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
}
