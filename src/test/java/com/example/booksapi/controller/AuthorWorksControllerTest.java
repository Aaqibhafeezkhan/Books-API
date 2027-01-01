package com.example.booksapi.controller;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cache.CacheManager;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.client.RestTemplate;

import java.net.SocketTimeoutException;

import static org.hamcrest.Matchers.hasItems;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "openlibrary.retry.max-attempts=2",
        "openlibrary.retry.max-wait-ms=0"
})
@AutoConfigureMockMvc
class AuthorWorksControllerTest {
    private static final String ROUTE = "/api/v1/authors/{authorId}/works";
    private static final String AUTHOR = "OL123A";
    private static final String BASE_URL = "https://openlibrary.org/authors/OL123A/works.json";
    private static final String DEFAULT_URL = BASE_URL + "?limit=10&offset=0";

    @Autowired private MockMvc mvc;
    @Autowired private RestTemplate restTemplate;
    @Autowired private CacheManager cacheManager;

    private MockRestServiceServer upstream;

    @BeforeEach
    void setUp() {
        cacheManager.getCache("authorWorks").clear();
        upstream = MockRestServiceServer.createServer(restTemplate);
    }

    @Test
    void returnsNormalizedWorksWithDefaultPagination() throws Exception {
        upstream.expect(requestTo(DEFAULT_URL)).andRespond(withSuccess("""
                {
                  "size": 1,
                  "entries": [{
                    "key": "/works/OL7W", "title": "A Work", "subjects": ["Fiction", null, ""],
                    "first_publish_date": "June 1980", "covers": [-1, 42],
                    "authors": [{"author": {"key": "/authors/OL123A"}}]
                  }]
                }
                """, MediaType.APPLICATION_JSON));

        mvc.perform(get(ROUTE, AUTHOR))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(10))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.totalPages").value(1))
                .andExpect(jsonPath("$.books[0].key").value("/works/OL7W"))
                .andExpect(jsonPath("$.books[0].title").value("A Work"))
                .andExpect(jsonPath("$.books[0].subjects[0]").value("Fiction"))
                .andExpect(jsonPath("$.books[0].subjects.length()").value(1))
                .andExpect(jsonPath("$.books[0].publishYear").value("1980"))
                .andExpect(jsonPath("$.books[0].coverUrl").value("https://covers.openlibrary.org/b/id/42-L.jpg"))
                .andExpect(jsonPath("$.books[0].authors").isEmpty())
                .andExpect(jsonPath("$.books[0].isbns").isEmpty());
        upstream.verify();
    }

    @ParameterizedTest
    @CsvSource({"0,0,0", "3,5,3"})
    void returnsEmptyPages(int page, int total, int totalPages) throws Exception {
        upstream.expect(requestTo(BASE_URL + "?limit=2&offset=" + page * 2))
                .andRespond(withSuccess("{\"size\":" + total + ",\"entries\":[]}", MediaType.APPLICATION_JSON));

        mvc.perform(get(ROUTE, AUTHOR).param("page", Integer.toString(page)).param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.books").isEmpty())
                .andExpect(jsonPath("$.page").value(page))
                .andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.totalElements").value(total))
                .andExpect(jsonPath("$.totalPages").value(totalPages));
        upstream.verify();
    }

    @Test
    void rejectsAnInvalidAuthorId() throws Exception {
        mvc.perform(get(ROUTE, "OL123W").param("authorId", AUTHOR))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.fieldErrors.authorId").isString());
    }

    @ParameterizedTest
    @CsvSource({"page,-1", "page,1001", "page,one", "size,0", "size,101", "size,ten"})
    void rejectsInvalidPagination(String field, String value) throws Exception {
        mvc.perform(get(ROUTE, AUTHOR).param(field, value))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.fieldErrors." + field).isString());
    }

    @Test
    void returnsNotFoundForMissingAuthors() throws Exception {
        upstream.expect(requestTo(DEFAULT_URL)).andRespond(withStatus(HttpStatus.NOT_FOUND));

        mvc.perform(get(ROUTE, AUTHOR))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("NOT_FOUND"))
                .andExpect(jsonPath("$.message").value("Author not found"));
        upstream.verify();
    }

    @Test
    void returnsBadGatewayForInvalidJson() throws Exception {
        upstream.expect(requestTo(DEFAULT_URL)).andRespond(withSuccess("{unexpected", MediaType.APPLICATION_JSON));

        mvc.perform(get(ROUTE, AUTHOR))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.errorCode").value("UPSTREAM_HTTP_ERROR"));
        upstream.verify();
    }

    @ParameterizedTest
    @CsvSource({"500,1", "503,2"})
    void returnsBadGatewayForUpstreamHttpFailures(int statusCode, int attempts) throws Exception {
        upstream.expect(ExpectedCount.times(attempts), requestTo(DEFAULT_URL))
                .andRespond(withStatus(HttpStatus.valueOf(statusCode)));

        mvc.perform(get(ROUTE, AUTHOR))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.errorCode").value("UPSTREAM_HTTP_ERROR"));
        upstream.verify();
    }

    @Test
    void returnsRateLimitAndRetryAfterWhenRetriesAreExhausted() throws Exception {
        upstream.expect(ExpectedCount.times(2), requestTo(DEFAULT_URL))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS).header(HttpHeaders.RETRY_AFTER, "30"));

        mvc.perform(get(ROUTE, AUTHOR))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "30"))
                .andExpect(jsonPath("$.errorCode").value("UPSTREAM_RATE_LIMITED"));
        upstream.verify();
    }

    @Test
    void returnsServiceUnavailableForConnectivityFailures() throws Exception {
        upstream.expect(requestTo(DEFAULT_URL)).andRespond(withException(new SocketTimeoutException()));

        mvc.perform(get(ROUTE, AUTHOR))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.errorCode").value("UPSTREAM_UNAVAILABLE"));
        upstream.verify();
    }

    @Test
    void publishesAuthorWorksContractInOpenApi() throws Exception {
        String operation = "$.paths['" + ROUTE + "'].get";
        mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath(operation + ".parameters[*].name", hasItems("authorId", "page", "size")))
                .andExpect(jsonPath(operation + ".parameters[?(@.name=='page')].schema.maximum", hasItems(1000)))
                .andExpect(jsonPath(operation + ".parameters[?(@.name=='size')].schema.type", hasItems("integer")))
                .andExpect(jsonPath(operation + ".parameters[?(@.name=='size')].schema.default", hasItems(10)))
                .andExpect(jsonPath(operation + ".responses['200'].content['application/json']['schema']['$ref']")
                        .value("#/components/schemas/BookResponse"))
                .andExpect(jsonPath(operation + ".responses['404'].description").isString())
                .andExpect(jsonPath(operation + ".responses['429'].headers['Retry-After']").exists());
    }
}
