package com.example.booksapi.model;

import java.time.Instant;
import java.util.Map;

public record ApiErrorResponse(
        Instant timestamp,
        int status,
        String errorCode,
        String message,
        String path,
        Map<String, String> fieldErrors,
        String requestId) {
    public ApiErrorResponse {
        fieldErrors = fieldErrors == null ? Map.of() : Map.copyOf(fieldErrors);
    }

    public ApiErrorResponse(
            Instant timestamp,
            int status,
            String errorCode,
            String message,
            String path,
            Map<String, String> fieldErrors) {
        this(timestamp, status, errorCode, message, path, fieldErrors, null);
    }
}
