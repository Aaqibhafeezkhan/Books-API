package com.example.booksapi.service;

import com.example.booksapi.model.BookSearchRequest;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.RestTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class OpenLibraryServiceRetryTest {

    private static final String URL = "https://openlibrary.org/search.json?page=1&limit=10&fields=key,title,author_name,first_publish_year,publish_date,subject,isbn,cover_i&q=dune";
    private static final String OK = "{\"numFound\":0,\"docs\":[]}";
    private static final Instant NOW = Instant.parse("2026-12-29T00:00:00Z");

    private final RestTemplate restTemplate = new RestTemplate();
    private final MockRestServiceServer server = MockRestServiceServer.createServer(restTemplate);
    private final List<Duration> sleeps = new ArrayList<>();

    private OpenLibraryService service(int maxAttempts, Duration maxWait, Duration budget) {
        return new OpenLibraryService(restTemplate, maxAttempts, maxWait, budget,
                Clock.fixed(NOW, ZoneOffset.UTC), sleeps::add);
    }

    private BookSearchRequest request() {
        BookSearchRequest request = new BookSearchRequest();
        request.setQuery("dune");
        return request;
    }

    @Test
    void retriesAfterDeltaSecondsOn429() {
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS)
                .header(HttpHeaders.RETRY_AFTER, "2"));
        server.expect(requestTo(URL)).andRespond(withSuccess(OK, MediaType.APPLICATION_JSON));

        service(3, Duration.ofSeconds(5), Duration.ofSeconds(10)).searchBooks(request());

        assertEquals(List.of(Duration.ofSeconds(2)), sleeps);
        server.verify();
    }

    @Test
    void retriesAfterHttpDateOn503() {
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE)
                .header(HttpHeaders.RETRY_AFTER, "Tue, 29 Dec 2026 00:00:03 GMT"));
        server.expect(requestTo(URL)).andRespond(withSuccess(OK, MediaType.APPLICATION_JSON));

        service(3, Duration.ofSeconds(5), Duration.ofSeconds(10)).searchBooks(request());

        assertEquals(List.of(Duration.ofSeconds(3)), sleeps);
        server.verify();
    }

    @Test
    void missingInvalidAndPastRetryAfterRetryWithoutWaiting() {
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE)
                .header(HttpHeaders.RETRY_AFTER, "not-a-date"));
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS)
                .header(HttpHeaders.RETRY_AFTER, "Mon, 28 Dec 2026 23:59:00 GMT"));
        server.expect(requestTo(URL)).andRespond(withSuccess(OK, MediaType.APPLICATION_JSON));

        service(4, Duration.ofSeconds(5), Duration.ofSeconds(10)).searchBooks(request());

        assertEquals(List.of(Duration.ZERO, Duration.ZERO, Duration.ZERO), sleeps);
        server.verify();
    }

    @Test
    void ordinary4xxIsNotRetried() {
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.BAD_REQUEST));

        assertThrows(Exception.class,
                () -> service(3, Duration.ofSeconds(5), Duration.ofSeconds(10)).searchBooks(request()));

        assertEquals(List.of(), sleeps);
        server.verify();
    }

    @Test
    void stopsAtMaxAttempts() {
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE)
                .header(HttpHeaders.RETRY_AFTER, "1"));
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE)
                .header(HttpHeaders.RETRY_AFTER, "1"));

        assertThrows(HttpServerErrorException.class,
                () -> service(2, Duration.ofSeconds(5), Duration.ofSeconds(10)).searchBooks(request()));

        assertEquals(List.of(Duration.ofSeconds(1)), sleeps);
        server.verify();
    }

    @Test
    void waitIsCappedAndTotalBudgetIsEnforced() {
        // Retry-After asks for 60s; the per-wait cap is 4s and the budget 6s,
        // so one capped wait fits and the second would exceed the budget.
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS)
                .header(HttpHeaders.RETRY_AFTER, "60"));
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS)
                .header(HttpHeaders.RETRY_AFTER, "60"));

        assertThrows(Exception.class,
                () -> service(5, Duration.ofSeconds(4), Duration.ofSeconds(6)).searchBooks(request()));

        assertEquals(List.of(Duration.ofSeconds(4)), sleeps);
        server.verify();
    }
}
