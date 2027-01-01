package com.example.booksapi.service;

import com.example.booksapi.model.BookResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cache.CacheManager;
import org.springframework.cache.caffeine.CaffeineCache;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

@SpringBootTest(properties = {"books.cache.max-size=12", "books.cache.ttl-seconds=90"})
class OpenLibraryAuthorWorksTest {
    private static final String EMPTY_PAGE = """
            {"size":0,"entries":[]}
            """;

    @Autowired private OpenLibraryService service;
    @Autowired private RestTemplate restTemplate;
    @Autowired private CacheManager cacheManager;

    private MockRestServiceServer upstream;

    @BeforeEach
    void setUp() {
        cacheManager.getCache("authorWorks").clear();
        upstream = MockRestServiceServer.createServer(restTemplate);
    }

    @Test
    void cachesResultsSeparatelyByAuthorPageAndSize() {
        expectPage("OL1A", 1, 0, oneEntry(2, "First work"));
        expectPage("OL1A", 1, 1, oneEntry(2, "Second work"));
        expectPage("OL2A", 1, 0, oneEntry(1, "Other author's work"));
        expectPage("OL1A", 2, 0, """
                {"size":2,"entries":[
                  {"key":"/works/OL1W","title":"First work"},
                  {"key":"/works/OL2W","title":"Second work"}
                ]}
                """);

        assertEquals("First work", service.authorWorks("OL1A", 0, 1).getBooks().get(0).getTitle());
        BookResponse secondPage = service.authorWorks("OL1A", 1, 1);
        assertEquals(1, secondPage.getPage());
        assertEquals(2, secondPage.getTotalPages());
        assertEquals("Second work", secondPage.getBooks().get(0).getTitle());
        assertEquals("Other author's work", service.authorWorks("OL2A", 0, 1).getBooks().get(0).getTitle());
        assertEquals(2, service.authorWorks("OL1A", 0, 2).getBooks().size());

        assertEquals("First work", service.authorWorks("OL1A", 0, 1).getBooks().get(0).getTitle());
        assertEquals(secondPage, service.authorWorks("OL1A", 1, 1));
        assertEquals("Other author's work", service.authorWorks("OL2A", 0, 1).getBooks().get(0).getTitle());
        assertEquals(2, service.authorWorks("OL1A", 0, 2).getBooks().size());
        upstream.verify();
    }

    @Test
    void hasASeparateBoundedExpiringCache() {
        CaffeineCache cache = (CaffeineCache) cacheManager.getCache("authorWorks");
        var policy = cache.getNativeCache().policy();
        assertEquals(12, policy.eviction().orElseThrow().getMaximum());
        assertEquals(java.time.Duration.ofSeconds(90), policy.expireAfterWrite().orElseThrow().getExpiresAfter());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "[]", "{\"size\":0}", "{\"size\":-1,\"entries\":[]}", "{\"size\":1.5,\"entries\":[]}",
            "{\"size\":1,\"entries\":[null]}",
            "{\"size\":1,\"entries\":[{\"key\":\"/works/OL1W\",\"title\":\"\"}]}"
    })
    void rejectsMalformedPagesWithoutCachingThem(String payload) {
        expectPage("OL1A", 10, 0, payload);
        expectPage("OL1A", 10, 0, EMPTY_PAGE);

        assertThrows(OpenLibraryService.InvalidAuthorWorksResponseException.class,
                () -> service.authorWorks("OL1A", 0, 10));
        BookResponse page = service.authorWorks("OL1A", 0, 10);
        assertEquals(0, page.getTotalElements());
        assertEquals(0, page.getBooks().size());
        assertEquals(page, service.authorWorks("OL1A", 0, 10));
        upstream.verify();
    }

    private void expectPage(String author, int limit, int offset, String payload) {
        String url = "https://openlibrary.org/authors/%s/works.json?limit=%d&offset=%d".formatted(author, limit, offset);
        upstream.expect(requestTo(url)).andRespond(withSuccess(payload, MediaType.APPLICATION_JSON));
    }

    private static String oneEntry(int total, String title) {
        return """
                {"size":%d,"entries":[{"key":"/works/OL1W","title":"%s"}]}
                """.formatted(total, title);
    }
}
