package com.example.booksapi.config;

import com.example.booksapi.model.ApiErrorResponse;
import com.example.booksapi.model.BookSearchRequest;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.BindException;
import org.springframework.validation.FieldError;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class GlobalExceptionHandlerTest {
    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    private MockHttpServletRequest request() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRequestURI("/api/books/search");
        return request;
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
    void unexpectedErrorsDoNotExposeInternalMessages() {
        ResponseEntity<ApiErrorResponse> response = handler.handleGeneralException(
                new IllegalStateException("database password leaked"), request());
        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, response.getStatusCode());
        assertEquals("INTERNAL_ERROR", response.getBody().errorCode());
        assertFalse(response.getBody().message().contains("password"));
    }
}
