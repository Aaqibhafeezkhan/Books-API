package com.example.booksapi.config;

import com.example.booksapi.model.ApiErrorResponse;
import com.example.booksapi.model.BookSearchRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.BindException;
import org.springframework.validation.FieldError;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.ResourceAccessException;

import java.nio.charset.StandardCharsets;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GlobalExceptionHandlerTest {
    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    private MockHttpServletRequest request() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRequestURI("/api/books/search");
        return request;
    }

    private HttpStatusCodeException upstreamError(HttpStatus status, String retryAfter) {
        HttpHeaders headers = new HttpHeaders();
        if (retryAfter != null) {
            headers.set(HttpHeaders.RETRY_AFTER, retryAfter);
        }
        byte[] body = "private upstream body".getBytes(StandardCharsets.UTF_8);
        return status.is4xxClientError()
                ? HttpClientErrorException.create(status, "private status text", headers, body, StandardCharsets.UTF_8)
                : HttpServerErrorException.create(status, "private status text", headers, body, StandardCharsets.UTF_8);
    }

    private ResponseEntity<ApiErrorResponse> handleRateLimit(String retryAfter) {
        return handler.handleUpstreamHttpError(
                upstreamError(HttpStatus.TOO_MANY_REQUESTS, retryAfter), request());
    }

    private void assertRateLimitedContract(ResponseEntity<ApiErrorResponse> response) {
        assertEquals(HttpStatus.TOO_MANY_REQUESTS, response.getStatusCode());
        assertEquals(429, response.getBody().status());
        assertEquals("UPSTREAM_RATE_LIMITED", response.getBody().errorCode());
        assertEquals("/api/books/search", response.getBody().path());
        assertTrue(response.getBody().fieldErrors().isEmpty());
        assertFalse(response.getBody().toString().contains("private"));
    }

    @ParameterizedTest
    @CsvSource({"1,1", "120,120", "86400,86400", "' 30 ',30"})
    void rateLimitPreservesValidDelaySeconds(String upstreamValue, String expectedValue) {
        ResponseEntity<ApiErrorResponse> response = handleRateLimit(upstreamValue);
        assertRateLimitedContract(response);
        assertEquals(expectedValue, response.getHeaders().getFirst(HttpHeaders.RETRY_AFTER));
    }

    @Test
    void rateLimitConvertsFutureHttpDateToDelaySeconds() {
        String retryAt = DateTimeFormatter.RFC_1123_DATE_TIME.format(
                ZonedDateTime.now(ZoneOffset.UTC).plusHours(1));
        ResponseEntity<ApiErrorResponse> response = handleRateLimit(retryAt);
        assertRateLimitedContract(response);
        long seconds = Long.parseLong(response.getHeaders().getFirst(HttpHeaders.RETRY_AFTER));
        assertTrue(seconds > 3500 && seconds <= 3600);
    }

    @Test
    void rateLimitWithoutRetryAfterOmitsHeader() {
        ResponseEntity<ApiErrorResponse> response = handleRateLimit(null);
        assertRateLimitedContract(response);
        assertNull(response.getHeaders().getFirst(HttpHeaders.RETRY_AFTER));
    }

    @Test
    void rateLimitWithoutUpstreamHeadersOmitsHeader() {
        ResponseEntity<ApiErrorResponse> response = handler.handleUpstreamHttpError(
                new HttpClientErrorException(HttpStatus.TOO_MANY_REQUESTS), request());
        assertRateLimitedContract(response);
        assertNull(response.getHeaders().getFirst(HttpHeaders.RETRY_AFTER));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "", " ", "   ", "x", "ab", "0", "-5", "+5", "1.5", "soon", "86401", "9999999999999999999",
            "Wed, 21 Oct 2015 07:28:00 GMT", "Fri, 31 Dec 9999 23:59:59 GMT",
            "120\r\nX-Injected: true", "120\r\n", "\n120"
    })
    void rateLimitOmitsUnsafeRetryAfter(String upstreamValue) {
        ResponseEntity<ApiErrorResponse> response = handleRateLimit(upstreamValue);
        assertRateLimitedContract(response);
        assertNull(response.getHeaders().getFirst(HttpHeaders.RETRY_AFTER));
        assertNull(response.getHeaders().getFirst("X-Injected"));
    }

    @ParameterizedTest
    @EnumSource(value = HttpStatus.class,
            names = {"NOT_FOUND", "INTERNAL_SERVER_ERROR", "BAD_GATEWAY", "SERVICE_UNAVAILABLE"})
    void nonRateLimitUpstreamErrorsKeepBadGatewayContract(HttpStatus upstreamStatus) {
        ResponseEntity<ApiErrorResponse> response = handler.handleUpstreamHttpError(
                upstreamError(upstreamStatus, "120"), request());
        assertEquals(HttpStatus.BAD_GATEWAY, response.getStatusCode());
        assertEquals("UPSTREAM_HTTP_ERROR", response.getBody().errorCode());
        assertNull(response.getHeaders().getFirst(HttpHeaders.RETRY_AFTER));
        assertFalse(response.getBody().toString().contains("private"));
    }

    @Test
    void resourceAccessExceptionReturnsSafeServiceUnavailableResponse() {
        ResponseEntity<ApiErrorResponse> response = handler.handleResourceAccessException(
                new ResourceAccessException("private connection detail"), request());
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, response.getStatusCode());
        assertEquals("UPSTREAM_UNAVAILABLE", response.getBody().errorCode());
        assertEquals("/api/books/search", response.getBody().path());
        assertFalse(response.getBody().message().contains("private"));
    }

    @Test
    void upstreamHttpErrorsUseBadGatewayContract() {
        ResponseEntity<ApiErrorResponse> response = handler.handleUpstreamHttpError(
                new HttpServerErrorException(HttpStatus.INTERNAL_SERVER_ERROR), request());
        assertEquals(HttpStatus.BAD_GATEWAY, response.getStatusCode());
        assertEquals("UPSTREAM_HTTP_ERROR", response.getBody().errorCode());
    }

    @Test
    void validationErrorsIncludeFieldDetails() {
        BeanPropertyBindingResult binding = new BeanPropertyBindingResult(new BookSearchRequest(), "request");
        binding.addError(new FieldError("request", "query", "must not be blank"));
        ResponseEntity<ApiErrorResponse> response = handler.handleValidation(new BindException(binding), request());
        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertEquals("VALIDATION_ERROR", response.getBody().errorCode());
        assertEquals("must not be blank", response.getBody().fieldErrors().get("query"));
    }

    @Test
    void generatesRequestIdWhenHeaderMissing() {
        ResponseEntity<ApiErrorResponse> response = handler.handleGeneralException(new RuntimeException("boom"), request());
        String requestId = response.getBody().requestId();
        assertNotNull(requestId);
        assertFalse(requestId.isBlank());
        assertEquals(requestId, response.getHeaders().getFirst(RequestCorrelationFilter.REQUEST_ID_HEADER));
    }

    @Test
    void preservesValidIncomingRequestId() {
        MockHttpServletRequest request = request();
        request.addHeader(RequestCorrelationFilter.REQUEST_ID_HEADER, "req-abc_123.45");
        ResponseEntity<ApiErrorResponse> response = handler.handleGeneralException(new RuntimeException("boom"), request);
        assertEquals("req-abc_123.45", response.getBody().requestId());
        assertEquals("req-abc_123.45", response.getHeaders().getFirst(RequestCorrelationFilter.REQUEST_ID_HEADER));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "", "   ", "bad\r\nid", "has spaces", "invalid/slash",
            "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
    })
    void replacesMalformedOrOversizedIncomingRequestId(String badId) {
        MockHttpServletRequest request = request();
        request.addHeader(RequestCorrelationFilter.REQUEST_ID_HEADER, badId);
        ResponseEntity<ApiErrorResponse> response = handler.handleGeneralException(new RuntimeException("boom"), request);
        String requestId = response.getBody().requestId();
        assertNotNull(requestId);
        assertNotEquals(badId, requestId);
        assertEquals(requestId, response.getHeaders().getFirst(RequestCorrelationFilter.REQUEST_ID_HEADER));
    }

    @Test
    void unexpectedErrorsDoNotExposeInternalMessages() {
        ResponseEntity<ApiErrorResponse> response = handler.handleGeneralException(
                new IllegalStateException("database password leaked"), request());
        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, response.getStatusCode());
        assertEquals("INTERNAL_ERROR", response.getBody().errorCode());
        assertFalse(response.getBody().message().contains("password"));
    }
}