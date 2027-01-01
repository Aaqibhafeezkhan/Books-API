package com.example.booksapi.config;

import com.example.booksapi.model.ApiErrorResponse;
import com.example.booksapi.service.OpenLibraryService.AuthorNotFoundException;
import com.example.booksapi.service.OpenLibraryService.InvalidAuthorWorksResponseException;
import com.example.booksapi.service.OpenLibraryService.InvalidSearchResponseException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.BindException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.method.annotation.HandlerMethodValidationException;

import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.OptionalLong;
import java.util.regex.Pattern;

@ControllerAdvice
public class GlobalExceptionHandler {
    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);
    private static final Pattern DELAY_SECONDS = Pattern.compile("[0-9]{1,9}");
    private static final long MAX_RETRY_AFTER_SECONDS = Duration.ofDays(1).toSeconds();

    @ExceptionHandler(BindException.class)
    public ResponseEntity<ApiErrorResponse> handleValidation(BindException ex, HttpServletRequest request) {
        Map<String, String> fields = new LinkedHashMap<>();
        for (FieldError error : ex.getBindingResult().getFieldErrors()) {
            fields.putIfAbsent(error.getField(), error.getDefaultMessage());
        }
        return build(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Request validation failed",
                request, fields);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ApiErrorResponse> handleConstraintViolation(
            ConstraintViolationException ex, HttpServletRequest request) {
        Map<String, String> fields = new LinkedHashMap<>();
        ex.getConstraintViolations().forEach(v -> fields.putIfAbsent(v.getPropertyPath().toString(), v.getMessage()));
        return build(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Request validation failed",
                request, fields);
    }

    @ExceptionHandler(HandlerMethodValidationException.class)
    public ResponseEntity<ApiErrorResponse> handleMethodValidation(
            HandlerMethodValidationException ex, HttpServletRequest request) {
        if (ex.isForReturnValue()) {
            return handleGeneralException(ex, request);
        }
        Map<String, String> fields = new LinkedHashMap<>();
        ex.getAllValidationResults().forEach(result -> result.getResolvableErrors().forEach(error -> {
            String field = error instanceof FieldError fieldError
                    ? fieldError.getField() : result.getMethodParameter().getParameterName();
            fields.putIfAbsent(field, error.getDefaultMessage());
        }));
        return build(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Request validation failed", request, fields);
    }

    @ExceptionHandler(AuthorNotFoundException.class)
    public ResponseEntity<ApiErrorResponse> handleAuthorNotFound(HttpServletRequest request) {
        return build(HttpStatus.NOT_FOUND, "NOT_FOUND", "Author not found", request, Map.of());
    }

    @ExceptionHandler(ResourceAccessException.class)
    public ResponseEntity<ApiErrorResponse> handleResourceAccessException(
            ResourceAccessException ex, HttpServletRequest request) {
        return build(HttpStatus.SERVICE_UNAVAILABLE, "UPSTREAM_UNAVAILABLE",
                "The book service is temporarily unavailable", request, Map.of());
    }

    @ExceptionHandler(HttpStatusCodeException.class)
    public ResponseEntity<ApiErrorResponse> handleUpstreamHttpError(
            HttpStatusCodeException ex, HttpServletRequest request) {
        if (ex.getStatusCode().value() == HttpStatus.TOO_MANY_REQUESTS.value()) {
            return buildRateLimited(ex.getResponseHeaders(), request);
        }
        return handleInvalidUpstreamResponse(request);
    }

    @ExceptionHandler({InvalidSearchResponseException.class, InvalidAuthorWorksResponseException.class})
    public ResponseEntity<ApiErrorResponse> handleInvalidUpstreamResponse(HttpServletRequest request) {
        return build(HttpStatus.BAD_GATEWAY, "UPSTREAM_HTTP_ERROR",
                "The book service returned an unexpected response", request, Map.of());
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiErrorResponse> handleGeneralException(Exception ex, HttpServletRequest request) {
        return build(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR",
                "An unexpected error occurred", request, Map.of());
    }

    private ResponseEntity<ApiErrorResponse> buildRateLimited(HttpHeaders upstreamHeaders, HttpServletRequest request) {
        ResponseEntity<ApiErrorResponse> response = build(HttpStatus.TOO_MANY_REQUESTS, "UPSTREAM_RATE_LIMITED",
                "The book service is receiving too many requests, please try again later", request, Map.of());
        HttpHeaders headers = new HttpHeaders();
        headers.putAll(response.getHeaders());
        retryAfterSeconds(upstreamHeaders)
                .ifPresent(seconds -> headers.set(HttpHeaders.RETRY_AFTER, Long.toString(seconds)));
        return ResponseEntity.status(response.getStatusCode()).headers(headers).body(response.getBody());
    }

    private OptionalLong retryAfterSeconds(HttpHeaders headers) {
        if (headers == null) {
            return OptionalLong.empty();
        }
        String value = headers.getFirst(HttpHeaders.RETRY_AFTER);
        if (value == null || value.indexOf('\r') >= 0 || value.indexOf('\n') >= 0) {
            return OptionalLong.empty();
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            return OptionalLong.empty();
        }
        if (DELAY_SECONDS.matcher(trimmed).matches()) {
            return withinRetryAfterBounds(Long.parseLong(trimmed));
        }
        try {
            ZonedDateTime retryAt = headers.getFirstZonedDateTime(HttpHeaders.RETRY_AFTER);
            if (retryAt == null) {
                return OptionalLong.empty();
            }
            Duration delay = Duration.between(Instant.now(), retryAt.toInstant());
            return withinRetryAfterBounds(delay.getSeconds() + (delay.getNano() > 0 ? 1 : 0));
        } catch (IllegalArgumentException ex) {
            return OptionalLong.empty();
        }
    }

    private OptionalLong withinRetryAfterBounds(long seconds) {
        return seconds > 0 && seconds <= MAX_RETRY_AFTER_SECONDS
                ? OptionalLong.of(seconds)
                : OptionalLong.empty();
    }

    private ResponseEntity<ApiErrorResponse> build(
            HttpStatus status, String code, String message, HttpServletRequest request, Map<String, String> fields) {
        String requestId = RequestCorrelationFilter.resolveFromRequest(request);
        String path = request != null ? request.getRequestURI() : "";
        String previousMdc = MDC.get(RequestCorrelationFilter.MDC_KEY);
        MDC.put(RequestCorrelationFilter.MDC_KEY, requestId);
        try {
            log.warn("API error response status={} code={} path={} requestId={}", status.value(), code, path, requestId);
        } finally {
            if (previousMdc == null) {
                MDC.remove(RequestCorrelationFilter.MDC_KEY);
            } else {
                MDC.put(RequestCorrelationFilter.MDC_KEY, previousMdc);
            }
        }
        return ResponseEntity.status(status)
                .header(RequestCorrelationFilter.REQUEST_ID_HEADER, requestId)
                .body(new ApiErrorResponse(Instant.now(), status.value(), code, message, path, fields, requestId));
    }
}
