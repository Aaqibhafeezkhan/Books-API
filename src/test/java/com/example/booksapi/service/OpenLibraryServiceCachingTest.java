package com.example.booksapi.service;

import com.example.booksapi.BooksApiApplication;
import com.example.booksapi.model.BookSearchRequest;
import com.example.booksapi.model.BookSuggestionRequest;
import com.example.booksapi.model.BookResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.CacheManager;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.client.HttpServerErrorException;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;

@SpringBootTest(classes = BooksApiApplication.class)
class OpenLibraryServiceCachingTest {

    private static final String SEARCH_URL = "https://openlibrary.org/search.json?page=1&limit=10"
            + "&fields=key,title,author_name,first_publish_year,publish_date,subject,isbn,cover_i&q=";
    private static final String DUNE_URL = SEARCH_URL + "dune";
    private static final String DUNE_RESPONSE = """
            {"numFound":1,"docs":[{"key":"/works/OL1W","title":"Dune","author_name":["Frank Herbert"]}]}
            """;

    @Autowired
    private OpenLibraryService openLibraryService;

    @Autowired
    private RestTemplate restTemplate;

    @Autowired
    private CacheManager cacheManager;

    private MockRestServiceServer server;

    @BeforeEach
    void setUp() {
        cacheManager.getCache("bookSearches").clear();
        cacheManager.getCache("bookSuggestions").clear();
        server = MockRestServiceServer.createServer(restTemplate);
    }

    @Test
    void identicalSearchUsesCachedResponse() {
        BookSearchRequest request = new BookSearchRequest();
        request.setQuery("dune");

        server.expect(requestTo(DUNE_URL))
                .andRespond(withSuccess("""
                        {
                          "numFound": 1,
                          "docs": [
                            {
                              "key": "/works/OL1W",
                              "title": "Dune",
                              "author_name": ["Frank Herbert"]
                            }
                          ]
                        }
                        """, MediaType.APPLICATION_JSON));

        BookSearchRequest repeatedRequest = new BookSearchRequest();
        repeatedRequest.setQuery("dune");

        openLibraryService.searchBooks(request);
        openLibraryService.searchBooks(repeatedRequest);

        server.verify();
    }

    @Test
    void concurrentIdenticalSearchesShareOneUpstreamResponse() throws Exception {
        CountDownLatch upstreamStarted = new CountDownLatch(1);
        CountDownLatch releaseUpstream = new CountDownLatch(1);
        server.expect(requestTo(DUNE_URL)).andRespond(request -> {
            upstreamStarted.countDown();
            waitForRelease(releaseUpstream);
            return withSuccess(DUNE_RESPONSE, MediaType.APPLICATION_JSON).createResponse(request);
        });

        FutureTask<BookResponse> first = new FutureTask<>(() -> openLibraryService.searchBooks(query("dune")));
        FutureTask<BookResponse> second = new FutureTask<>(() -> openLibraryService.searchBooks(query("dune")));
        Thread firstCaller = new Thread(first, "first-search");
        Thread secondCaller = new Thread(second, "same-key-search");
        firstCaller.start();
        try {
            assertTrue(upstreamStarted.await(5, TimeUnit.SECONDS));
            secondCaller.start();
            // Keep the first request in flight until the second caller is waiting
            // for the cache load or has already attempted an unexpected request.
            await().atMost(Duration.ofSeconds(5)).until(() ->
                    secondCaller.getState() == Thread.State.BLOCKED
                            || secondCaller.getState() == Thread.State.WAITING
                            || second.isDone());
        } finally {
            releaseUpstream.countDown();
            firstCaller.join(5000);
            secondCaller.join(5000);
        }

        assertDune(first.get(5, TimeUnit.SECONDS));
        assertDune(second.get(5, TimeUnit.SECONDS));
        server.verify();
    }

    @Test
    void differentSearchKeysLoadIndependently() throws Exception {
        CountDownLatch upstreamStarted = new CountDownLatch(1);
        CountDownLatch releaseUpstream = new CountDownLatch(1);
        server.expect(requestTo(DUNE_URL)).andRespond(request -> {
            upstreamStarted.countDown();
            waitForRelease(releaseUpstream);
            return withSuccess(DUNE_RESPONSE, MediaType.APPLICATION_JSON).createResponse(request);
        });
        // "dune" and "foundation" share a ConcurrentHashMap bin with the current
        // cache key. Use separate bins to check for a lock across the whole cache.
        server.expect(requestTo(SEARCH_URL + "asimov"))
                .andRespond(withSuccess("""
                        {"numFound":1,"docs":[{"key":"/works/OL2W","title":"Foundation"}]}
                        """, MediaType.APPLICATION_JSON));

        FutureTask<BookResponse> first = new FutureTask<>(() -> openLibraryService.searchBooks(query("dune")));
        FutureTask<BookResponse> second = new FutureTask<>(() -> openLibraryService.searchBooks(query("asimov")));
        Thread firstCaller = new Thread(first, "first-search");
        Thread secondCaller = new Thread(second, "different-key-search");
        firstCaller.start();
        try {
            assertTrue(upstreamStarted.await(5, TimeUnit.SECONDS));
            secondCaller.start();
            // A different key must finish before the first HTTP response is released.
            assertEquals("Foundation", second.get(5, TimeUnit.SECONDS).getBooks().get(0).getTitle());
        } finally {
            releaseUpstream.countDown();
            firstCaller.join(5000);
            secondCaller.join(5000);
        }

        assertDune(first.get(5, TimeUnit.SECONDS));
        server.verify();
    }

    @Test
    void failedLoadIsNotCachedAndCanBeRetried() {
        server.expect(requestTo(DUNE_URL)).andRespond(withServerError());
        server.expect(requestTo(DUNE_URL)).andRespond(withSuccess(DUNE_RESPONSE, MediaType.APPLICATION_JSON));

        assertThrows(HttpServerErrorException.class, () -> openLibraryService.searchBooks(query("dune")));
        assertDune(openLibraryService.searchBooks(query("dune")));
        assertDune(openLibraryService.searchBooks(query("dune")));
        server.verify();
    }

    @Test
    void identicalSuggestionsUseCachedResponse() {
        server.expect(requestTo("https://openlibrary.org/search.json?limit=5&fields=title,author_name&q=Dune"))
                .andRespond(withSuccess(DUNE_RESPONSE, MediaType.APPLICATION_JSON));

        assertEquals("Dune", openLibraryService.suggestBooks(suggestion("Dune", 5)).suggestions().get(0).title());
        BookSuggestionRequest normalized = suggestion("  dune  ", 5);
        assertEquals("dune", normalized.getQuery());
        assertEquals("dune", normalized.getNormalizedQuery());
        assertEquals("dune fiction", suggestion("DUNE   fiction", 5).getNormalizedQuery());
        assertEquals("Dune", openLibraryService.suggestBooks(normalized).suggestions().get(0).title());
        server.verify();
    }

    @Test
    void differentSuggestionLimitsLoadSeparately() {
        server.expect(requestTo("https://openlibrary.org/search.json?limit=5&fields=title,author_name&q=dune"))
                .andRespond(withSuccess(DUNE_RESPONSE, MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://openlibrary.org/search.json?limit=3&fields=title,author_name&q=dune"))
                .andRespond(withSuccess(DUNE_RESPONSE, MediaType.APPLICATION_JSON));

        openLibraryService.suggestBooks(suggestion("dune", 5));
        openLibraryService.suggestBooks(suggestion("dune", 3));
        server.verify();
    }

    @Test
    void failedSuggestionIsNotCachedAndCanBeRetried() {
        String url = "https://openlibrary.org/search.json?limit=5&fields=title,author_name&q=dune";
        server.expect(requestTo(url)).andRespond(withServerError());
        server.expect(requestTo(url)).andRespond(withSuccess(DUNE_RESPONSE, MediaType.APPLICATION_JSON));

        assertThrows(HttpServerErrorException.class, () -> openLibraryService.suggestBooks(suggestion("dune", 5)));
        assertEquals("Dune", openLibraryService.suggestBooks(suggestion("dune", 5)).suggestions().get(0).title());
        server.verify();
    }

    private static BookSuggestionRequest suggestion(String query, int limit) {
        BookSuggestionRequest request = new BookSuggestionRequest();
        request.setQuery(query);
        request.setLimit(limit);
        return request;
    }

    private static BookSearchRequest query(String value) {
        BookSearchRequest request = new BookSearchRequest();
        request.setQuery(value);
        return request;
    }

    private static void assertDune(BookResponse response) {
        assertEquals(1, response.getTotalElements());
        assertEquals(0, response.getPage());
        assertEquals(10, response.getSize());
        assertEquals(1, response.getBooks().size());
        assertEquals("Dune", response.getBooks().get(0).getTitle());
        assertEquals("Frank Herbert", response.getBooks().get(0).getAuthors().get(0));
    }

    private static void waitForRelease(CountDownLatch releaseUpstream) {
        try {
            assertTrue(releaseUpstream.await(10, TimeUnit.SECONDS), "Timed out waiting to release mocked upstream");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError("Interrupted while waiting to release mocked upstream", e);
        }
    }
}
