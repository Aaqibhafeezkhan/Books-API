package com.example.booksapi.controller;

import com.example.booksapi.model.BookResponse;
import com.example.booksapi.model.BookSearchRequest;
import com.example.booksapi.model.BookSuggestionRequest;
import com.example.booksapi.model.BookSuggestionResponse;
import com.example.booksapi.service.OpenLibraryService;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class BookController {
    private final OpenLibraryService openLibraryService;
    private final ObjectMapper objectMapper;

    public BookController(OpenLibraryService openLibraryService, ObjectMapper objectMapper) {
        this.openLibraryService = openLibraryService;
        this.objectMapper = objectMapper;
    }

    @GetMapping("/api/books/search")
    public ResponseEntity<BookResponse> searchBooks(
            @Valid BookSearchRequest request,
            @RequestHeader(value = HttpHeaders.IF_NONE_MATCH, required = false) String ifNoneMatch) {
        return executeSearch(request, ifNoneMatch);
    }

    @GetMapping("/api/v1/books/search")
    public ResponseEntity<BookResponse> searchBooksV1(
            @Valid BookSearchRequest request,
            @RequestHeader(value = HttpHeaders.IF_NONE_MATCH, required = false) String ifNoneMatch) {
        return executeSearch(request, ifNoneMatch);
    }

    @GetMapping("/api/v1/books/suggestions")
    public BookSuggestionResponse suggestBooks(@Valid BookSuggestionRequest request) {
        return openLibraryService.suggestBooks(request);
    }

    private ResponseEntity<BookResponse> executeSearch(
            BookSearchRequest request, String ifNoneMatch) {
        BookResponse response = openLibraryService.searchBooks(request);
        String etag = BookSearchEtag.create(request, response, objectMapper);
        if (BookSearchEtag.matchesIfNoneMatch(ifNoneMatch, etag)) {
            return ResponseEntity.status(HttpStatus.NOT_MODIFIED).eTag(etag).build();
        }
        return ResponseEntity.ok().eTag(etag).body(response);
    }
}
