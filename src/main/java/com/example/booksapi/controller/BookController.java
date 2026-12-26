package com.example.booksapi.controller;

import com.example.booksapi.model.BookResponse;
import com.example.booksapi.model.BookSearchRequest;
import com.example.booksapi.service.OpenLibraryService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/books")
public class BookController {
    private final OpenLibraryService openLibraryService;

    public BookController(OpenLibraryService openLibraryService) {
        this.openLibraryService = openLibraryService;
    }

    @GetMapping("/search")
    public ResponseEntity<BookResponse> searchBooks(@Valid BookSearchRequest request) {
        return ResponseEntity.ok(openLibraryService.searchBooks(request));
    }
}
