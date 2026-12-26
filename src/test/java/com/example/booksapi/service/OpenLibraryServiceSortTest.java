package com.example.booksapi.service;

import com.example.booksapi.BooksApiApplication;
import com.example.booksapi.model.BookSearchRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cache.CacheManager;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

@SpringBootTest(classes = BooksApiApplication.class)
class OpenLibraryServiceSortTest {

    @Autowired
    private OpenLibraryService openLibraryService;

    @Autowired
    private RestTemplate restTemplate;

    @Autowired
    private CacheManager cacheManager;

    private MockRestServiceServer server;

    @BeforeEach
    void setUp() {
        server = MockRestServiceServer.createServer(restTemplate);
        cacheManager.getCache("bookSearches").clear();
    }

    private BookSearchRequest request(String sort) {
        BookSearchRequest request = new BookSearchRequest();
        request.setQuery("dune");
        request.setSort(sort);
        return request;
    }

    private void expectEmptySearch(String url) {
        server.expect(requestTo(url))
                .andRespond(withSuccess("""
                        {
                          "numFound": 0,
                          "docs": []
                        }
                        """, MediaType.APPLICATION_JSON));
    }

    @Test
    void mapsTitleNewestAndOldestToAllowlistedOpenLibrarySorts() {
        expectEmptySearch("https://openlibrary.org/search.json?page=1&limit=10&q=dune&sort=title");
        expectEmptySearch("https://openlibrary.org/search.json?page=1&limit=10&q=dune&sort=new");
        expectEmptySearch("https://openlibrary.org/search.json?page=1&limit=10&q=dune&sort=old");

        openLibraryService.searchBooks(request("title"));
        openLibraryService.searchBooks(request("newest"));
        openLibraryService.searchBooks(request("oldest"));

        server.verify();
    }

    @Test
    void keepsRelevanceAsTheUpstreamDefault() {
        expectEmptySearch("https://openlibrary.org/search.json?page=1&limit=10&q=dune");

        openLibraryService.searchBooks(request("relevance"));

        server.verify();
    }

    @Test
    void includesSortInTheCacheKey() {
        expectEmptySearch("https://openlibrary.org/search.json?page=1&limit=10&q=dune&sort=new");
        expectEmptySearch("https://openlibrary.org/search.json?page=1&limit=10&q=dune&sort=old");

        openLibraryService.searchBooks(request("newest"));
        openLibraryService.searchBooks(request("oldest"));

        server.verify();
    }
}
