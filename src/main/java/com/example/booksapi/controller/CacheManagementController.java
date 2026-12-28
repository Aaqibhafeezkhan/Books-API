package com.example.booksapi.controller;

import com.example.booksapi.model.ApiErrorResponse;
import com.example.booksapi.model.CacheClearResponse;
import com.example.booksapi.model.CacheStatsResponse;
import com.example.booksapi.service.CacheManagementService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Map;

/**
 * Operator-only cache statistics and eviction endpoints.
 *
 * <p>The endpoints are hidden (404) unless {@code books.cache.management.enabled}
 * is true, fail closed (503) when enabled without a configured token, and
 * require the token in the {@value #TOKEN_HEADER} header. The token is compared
 * in constant time.</p>
 */
@RestController
@RequestMapping("/api/cache")
public class CacheManagementController {
    public static final String TOKEN_HEADER = "X-Cache-Admin-Token";

    private final CacheManagementService cacheManagementService;
    private final boolean enabled;
    private final String configuredToken;

    public CacheManagementController(
            CacheManagementService cacheManagementService,
            @Value("${books.cache.management.enabled:false}") boolean enabled,
            @Value("${books.cache.management.token:}") String configuredToken) {
        this.cacheManagementService = cacheManagementService;
        this.enabled = enabled;
        this.configuredToken = configuredToken == null ? "" : configuredToken.trim();
    }

    @GetMapping("/stats")
    public ResponseEntity<?> stats(
            @RequestHeader(value = TOKEN_HEADER, required = false) String token,
            HttpServletRequest request) {
        ResponseEntity<ApiErrorResponse> denied = authorize(token, request);
        if (denied != null) {
            return denied;
        }
        CacheStatsResponse stats = cacheManagementService.stats();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(stats);
    }

    @DeleteMapping("/bookSearches")
    public ResponseEntity<?> clearBookSearches(
            @RequestHeader(value = TOKEN_HEADER, required = false) String token,
            HttpServletRequest request) {
        ResponseEntity<ApiErrorResponse> denied = authorize(token, request);
        if (denied != null) {
            return denied;
        }
        CacheClearResponse cleared = cacheManagementService.clear();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(cleared);
    }

    private ResponseEntity<ApiErrorResponse> authorize(String token, HttpServletRequest request) {
        if (!enabled) {
            // Respond exactly like an unknown route so a disabled surface is not advertised.
            return error(HttpStatus.NOT_FOUND, "NOT_FOUND", "Resource not found", request);
        }
        if (configuredToken.isEmpty()) {
            // Fail closed: an enabled endpoint without a token never serves data.
            return error(HttpStatus.SERVICE_UNAVAILABLE, "CACHE_MANAGEMENT_UNAVAILABLE",
                    "Cache management is unavailable", request);
        }
        if (!tokenMatches(token)) {
            return error(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED",
                    "A valid cache management token is required", request);
        }
        return null;
    }

    private boolean tokenMatches(String token) {
        if (token == null) {
            return false;
        }
        return MessageDigest.isEqual(
                configuredToken.getBytes(StandardCharsets.UTF_8),
                token.getBytes(StandardCharsets.UTF_8));
    }

    private ResponseEntity<ApiErrorResponse> error(
            HttpStatus status, String errorCode, String message, HttpServletRequest request) {
        ApiErrorResponse body = new ApiErrorResponse(
                Instant.now(), status.value(), errorCode, message, request.getRequestURI(), Map.of());
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(body);
    }
}
