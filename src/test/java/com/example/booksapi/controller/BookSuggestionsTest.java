package com.example.booksapi.controller;

import com.example.booksapi.config.GlobalExceptionHandler;
import com.example.booksapi.service.OpenLibraryService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.ResponseCreator;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.client.RestTemplate;

import java.net.SocketTimeoutException;

import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(BookController.class)
@Import({GlobalExceptionHandler.class, OpenLibraryService.class, BookSuggestionsTest.Upstream.class})
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_EACH_TEST_METHOD)
class BookSuggestionsTest {
    private static final String PATH = "/api/v1/books/suggestions";
    private static final String UPSTREAM = "https://openlibrary.org/search.json?limit=5&fields=title,author_name&q=";

    @TestConfiguration
    static class Upstream {
        @Bean
        RestTemplate restTemplate() {
            return new RestTemplate();
        }

        @Bean
        MockRestServiceServer upstreamServer(RestTemplate restTemplate) {
            return MockRestServiceServer.createServer(restTemplate);
        }
    }

    @Autowired private MockMvc mockMvc;
    @Autowired private MockRestServiceServer upstream;

    private void upstreamAnswers(String query, ResponseCreator answer) {
        upstream.expect(requestTo(UPSTREAM + query)).andRespond(answer);
    }

    @Test
    void returnsNormalizedTitlesAndAuthorsWithoutRepeats() throws Exception {
        upstreamAnswers("dune", withSuccess("""
                {"numFound":4,"docs":[
                  {"title":" Dune  Messiah ","author_name":["Frank  Herbert","Frank Herbert",null]},
                  {"title":"Dune Messiah","author_name":["Frank Herbert"]},
                  {"author_name":["No Title"]},
                  {"title":"Dune"}]}
                """, MediaType.APPLICATION_JSON));

        mockMvc.perform(get(PATH).param("query", " dune "))
                .andExpect(status().isOk())
                .andExpect(content().json("""
                        {"suggestions":[
                          {"title":"Dune Messiah","authors":["Frank Herbert"]},
                          {"title":"Dune","authors":[]}]}
                        """, true));
        upstream.verify();
    }

    @Test
    void keepsReservedCharactersInsideTheUpstreamQuery() throws Exception {
        upstreamAnswers("a%26limit%3D99%7Bx%7D", withSuccess("{\"numFound\":0,\"docs\":[]}", MediaType.APPLICATION_JSON));

        mockMvc.perform(get(PATH).param("query", "a&limit=99{x}"))
                .andExpect(status().isOk())
                .andExpect(content().json("{\"suggestions\":[]}", true));
        upstream.verify();
    }

    @ParameterizedTest
    @CsvSource({"'',5,query", "'  a  ',5,query", "dune,0,limit", "dune,11,limit", "dune,many,limit"})
    void rejectsValuesOutsideTheBoundsBeforeCallingUpstream(String query, String limit, String field) throws Exception {
        mockMvc.perform(get(PATH).param("query", query).param("limit", limit))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.fieldErrors." + field).exists());
    }

    @Test
    void rejectsAMissingOrTooLongQuery() throws Exception {
        mockMvc.perform(get(PATH))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.query").value("query is required"));
        mockMvc.perform(get(PATH).param("query", "a".repeat(101)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.query").value("query must be 2 to 100 characters long"));
    }

    @Test
    void reportsAMalformedUpstreamResponse() throws Exception {
        upstreamAnswers("dune", withSuccess("{\"numFound\":1,\"docs\":\"none\"}", MediaType.APPLICATION_JSON));

        mockMvc.perform(get(PATH).param("query", "dune"))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.errorCode").value("UPSTREAM_HTTP_ERROR"))
                .andExpect(jsonPath("$.path").value(PATH));
    }

    @Test
    void reportsAnUpstreamErrorAndATimeout() throws Exception {
        upstreamAnswers("dune", withStatus(HttpStatus.INTERNAL_SERVER_ERROR));
        upstreamAnswers("dune", withException(new SocketTimeoutException("Read timed out")));

        mockMvc.perform(get(PATH).param("query", "dune"))
                .andExpect(status().isBadGateway());
        mockMvc.perform(get(PATH).param("query", "dune"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.errorCode").value("UPSTREAM_UNAVAILABLE"));
    }
}
