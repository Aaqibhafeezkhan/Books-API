package com.example.booksapi.controller;

import com.example.booksapi.model.ApiErrorResponse;
import com.example.booksapi.model.AuthorWorksRequest;
import com.example.booksapi.model.BookResponse;
import com.example.booksapi.service.OpenLibraryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AuthorWorksController {
    private final OpenLibraryService openLibraryService;

    public AuthorWorksController(OpenLibraryService openLibraryService) {
        this.openLibraryService = openLibraryService;
    }

    @Operation(summary = "List an author's works",
            description = "Returns a page of Open Library works, including an empty page when there are no results.",
            responses = {
                    @ApiResponse(responseCode = "200", description = "Page of works",
                            content = @Content(schema = @Schema(implementation = BookResponse.class))),
                    @ApiResponse(responseCode = "400", description = "Invalid author ID or pagination",
                            content = @Content(schema = @Schema(implementation = ApiErrorResponse.class))),
                    @ApiResponse(responseCode = "404", description = "Author not found",
                            content = @Content(schema = @Schema(implementation = ApiErrorResponse.class))),
                    @ApiResponse(responseCode = "429", description = "Open Library rate limit reached",
                            headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Seconds until retry, when available",
                                    schema = @Schema(type = "integer")),
                            content = @Content(schema = @Schema(implementation = ApiErrorResponse.class))),
                    @ApiResponse(responseCode = "502", description = "Open Library returned an error or malformed payload",
                            content = @Content(schema = @Schema(implementation = ApiErrorResponse.class))),
                    @ApiResponse(responseCode = "503", description = "Open Library could not be reached",
                            content = @Content(schema = @Schema(implementation = ApiErrorResponse.class)))
            })
    @GetMapping(value = "/api/v1/authors/{authorId}/works", produces = MediaType.APPLICATION_JSON_VALUE)
    public BookResponse authorWorks(
            @Parameter(description = "Open Library author ID", example = "OL23919A")
            @PathVariable @Pattern(regexp = "OL[0-9]+A", message = "authorId must match OL followed by digits and A")
            String authorId,
            @Valid @ParameterObject AuthorWorksRequest request) {
        return openLibraryService.authorWorks(authorId, request.getPage(), request.getSize());
    }
}
