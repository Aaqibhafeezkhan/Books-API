package com.example.booksapi.model;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.Data;

@Data
public class AuthorWorksRequest {
    @Min(value = 0, message = "page must be greater than or equal to 0")
    @Max(value = BookSearchRequest.MAX_PAGE, message = "page must not exceed " + BookSearchRequest.MAX_PAGE)
    @Schema(type = "integer", description = "Zero-based page index", defaultValue = "0")
    private int page = 0;

    @Min(value = 1, message = "size must be at least 1")
    @Max(value = 100, message = "size must not exceed 100")
    @Schema(type = "integer", description = "Maximum number of works per page", defaultValue = "10")
    private int size = 10;
}
