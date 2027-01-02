package com.example.booksapi.service;

import com.example.booksapi.model.BookResponse;
import com.example.booksapi.model.BookSearchRequest;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OpenLibraryServiceMappingTest {
    private final RestTemplate restTemplate = mock(RestTemplate.class);
    private final OpenLibraryService service = new OpenLibraryService(restTemplate);
    private final ObjectMapper objectMapper = new ObjectMapper();

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {
            "null", "[]", "\"invalid\"",
            "{\"numFound\":0}", "{\"numFound\":0,\"docs\":null}",
            "{\"numFound\":0,\"docs\":{}}", "{\"numFound\":0,\"docs\":\"invalid\"}",
            "{\"docs\":[]}", "{\"docs\":[],\"numFound\":null}",
            "{\"docs\":[],\"numFound\":-1}", "{\"docs\":[],\"numFound\":1.5}",
            "{\"docs\":[],\"numFound\":\"invalid\"}", "{\"docs\":[],\"numFound\":\"1\"}",
            "{\"docs\":[],\"numFound\":true}", "{\"docs\":[],\"numFound\":9223372036854775808}"
    })
    void rejectsMalformedSearchEnvelopes(String json) throws Exception {
        JsonNode payload = json == null ? null : objectMapper.readTree(json);
        when(restTemplate.getForObject(anyString(), eq(JsonNode.class))).thenReturn(payload);
        BookSearchRequest request = new BookSearchRequest();
        request.setQuery("dune");

        assertThrows(OpenLibraryService.InvalidSearchResponseException.class, () -> service.searchBooks(request));
    }

    @Test
    void requestsEveryFieldConsumedByTheResponseMapper() {
        JsonNode payload = objectMapper.createObjectNode().put("numFound", 0).set("docs", objectMapper.createArrayNode());
        when(restTemplate.getForObject(anyString(), eq(JsonNode.class))).thenReturn(payload);
        BookSearchRequest general = new BookSearchRequest();
        general.setQuery("dune");
        BookSearchRequest subject = new BookSearchRequest();
        subject.setFilterType("subject");
        subject.setFilterValue("science fiction");
        BookSearchRequest isbn = new BookSearchRequest();
        isbn.setFilterType("isbn");
        isbn.setFilterValue("9780441172719");

        List.of(general, subject, isbn).forEach(service::searchBooks);

        ArgumentCaptor<String> urls = ArgumentCaptor.forClass(String.class);
        verify(restTemplate, times(3)).getForObject(urls.capture(), eq(JsonNode.class));
        for (String url : urls.getAllValues()) {
            assertEquals(
                    "key,title,author_name,first_publish_year,publish_date,subject,isbn,cover_i",
                    UriComponentsBuilder.fromUriString(url).build().getQueryParams().getFirst("fields"),
                    url);
        }
    }

    @Test
    void sendsPublisherFilterUpstream() {
        JsonNode payload = objectMapper.createObjectNode().put("numFound", 0).set("docs", objectMapper.createArrayNode());
        when(restTemplate.getForObject(anyString(), eq(JsonNode.class))).thenReturn(payload);
        BookSearchRequest request = new BookSearchRequest();
        request.setFilterType("publisher");
        request.setFilterValue("Ace Books & Co");

        service.searchBooks(request);

        ArgumentCaptor<String> url = ArgumentCaptor.forClass(String.class);
        verify(restTemplate).getForObject(url.capture(), eq(JsonNode.class));
        assertTrue(url.getValue().contains("publisher=Ace%20Books%20%26%20Co"), url.getValue());
    }

    @Test
    void mapsCompleteBookMetadata() throws Exception {
        JsonNode payload = objectMapper.readTree("""
                {"numFound":1,"docs":[{"key":"/works/OL1W","title":"Dune","author_name":["Frank Herbert"],
                "first_publish_year":1965,"publish_date":["1965","Aug 01, 1990","1965","",1990],"subject":["Science fiction"],
                "isbn":["9780441172719","0441172717","9780441172719",""],"cover_i":123}]}
                """);
        when(restTemplate.getForObject(anyString(), eq(JsonNode.class))).thenReturn(payload);
        BookSearchRequest request = new BookSearchRequest();
        request.setQuery("dune");
        BookResponse response = service.searchBooks(request);
        assertEquals(1, response.getTotalElements());
        assertEquals("Dune", response.getBooks().get(0).getTitle());
        assertEquals("Frank Herbert", response.getBooks().get(0).getAuthors().get(0));
        assertEquals("1965", response.getBooks().get(0).getPublishYear());
        assertEquals(List.of("1965", "Aug 01, 1990"), response.getBooks().get(0).getPublishDates());
        assertEquals("9780441172719", response.getBooks().get(0).getIsbn());
        assertEquals(List.of("9780441172719", "0441172717"), response.getBooks().get(0).getIsbns());
        assertEquals("https://covers.openlibrary.org/b/id/123-L.jpg", response.getBooks().get(0).getCoverUrl());
    }

    @Test
    void appliesTheSelectedCoverSizeToEveryBook() throws Exception {
        JsonNode payload = objectMapper.readTree("""
                {"numFound":3,"docs":[{"key":"/works/OL1W","title":"Dune","cover_i":123},
                {"key":"/works/OL2W","title":"Dune Messiah","cover_i":456},
                {"key":"/works/OL3W","title":"Children of Dune"}]}
                """);
        when(restTemplate.getForObject(anyString(), eq(JsonNode.class))).thenReturn(payload);

        for (String[] sizeAndSuffix : new String[][]{{"small", "S"}, {"medium", "M"}, {"large", "L"}}) {
            BookSearchRequest request = new BookSearchRequest();
            request.setQuery("dune");
            request.setCoverSize(sizeAndSuffix[0]);

            BookResponse response = service.searchBooks(request);

            assertEquals("https://covers.openlibrary.org/b/id/123-" + sizeAndSuffix[1] + ".jpg",
                    response.getBooks().get(0).getCoverUrl(), sizeAndSuffix[0]);
            assertEquals("https://covers.openlibrary.org/b/id/456-" + sizeAndSuffix[1] + ".jpg",
                    response.getBooks().get(1).getCoverUrl(), sizeAndSuffix[0]);
            assertNull(response.getBooks().get(2).getCoverUrl(), "missing cover_i stays null");
        }
    }

    @Test
    void convertsTheMaximumPageToOneBasedUpstreamPage() throws Exception {
        JsonNode payload = objectMapper.readTree("{\"numFound\":0,\"docs\":[]}");
        when(restTemplate.getForObject(anyString(), eq(JsonNode.class))).thenReturn(payload);
        BookSearchRequest request = new BookSearchRequest();
        request.setQuery("dune");
        request.setPage(BookSearchRequest.MAX_PAGE);

        service.searchBooks(request);

        ArgumentCaptor<String> url = ArgumentCaptor.forClass(String.class);
        verify(restTemplate).getForObject(url.capture(), eq(JsonNode.class));
        assertTrue(url.getValue().contains("page=" + (BookSearchRequest.MAX_PAGE + 1)),
                "Expected the one-based upstream page in " + url.getValue());
    }

    @Test
    void mapsMissingMetadataToEmptyCollectionsAndNullOptionals() throws Exception {
        JsonNode payload = objectMapper.readTree("{\"numFound\":1,\"docs\":[{\"key\":\"/works/OL2W\",\"title\":\"Sparse\"}]}");
        when(restTemplate.getForObject(anyString(), eq(JsonNode.class))).thenReturn(payload);
        BookSearchRequest request = new BookSearchRequest();
        request.setQuery("sparse");
        BookResponse response = service.searchBooks(request);
        assertEquals(List.of(), response.getBooks().get(0).getAuthors());
        assertEquals(List.of(), response.getBooks().get(0).getSubjects());
        assertNull(response.getBooks().get(0).getIsbn());
        assertEquals(List.of(), response.getBooks().get(0).getIsbns());
        assertNull(response.getBooks().get(0).getPublishYear());
        assertNull(response.getBooks().get(0).getPublishDates());
        assertNull(response.getBooks().get(0).getCoverUrl());
    }

    @Test
    void mapsZeroIsbnsToAnEmptyList() throws Exception {
        JsonNode payload = objectMapper.readTree("""
                {"numFound":1,"docs":[{"key":"/works/OL4W","title":"No ISBNs","isbn":[]}]}
                """);
        when(restTemplate.getForObject(anyString(), eq(JsonNode.class))).thenReturn(payload);
        BookSearchRequest request = new BookSearchRequest();
        request.setQuery("no isbns");

        BookResponse response = service.searchBooks(request);

        assertEquals(List.of(), response.getBooks().get(0).getIsbns());
        assertNull(response.getBooks().get(0).getIsbn());
    }

    @Test
    void mapsOneIsbnToBothIsbnFields() throws Exception {
        JsonNode payload = objectMapper.readTree("""
                {"numFound":1,"docs":[{"key":"/works/OL5W","title":"One ISBN","isbn":["9780441172719"]}]}
                """);
        when(restTemplate.getForObject(anyString(), eq(JsonNode.class))).thenReturn(payload);
        BookSearchRequest request = new BookSearchRequest();
        request.setQuery("one isbn");

        BookResponse response = service.searchBooks(request);

        assertEquals(List.of("9780441172719"), response.getBooks().get(0).getIsbns());
        assertEquals("9780441172719", response.getBooks().get(0).getIsbn());
    }

    @Test
    void mapsNoTextualIsbnsToAnEmptyList() throws Exception {
        JsonNode payload = objectMapper.readTree("""
                {"numFound":1,"docs":[{"key":"/works/OL3W","title":"No ISBNs","isbn":[null,9780441172719]}]}
                """);
        when(restTemplate.getForObject(anyString(), eq(JsonNode.class))).thenReturn(payload);
        BookSearchRequest request = new BookSearchRequest();
        request.setQuery("no isbns");

        BookResponse response = service.searchBooks(request);

        assertEquals(List.of(), response.getBooks().get(0).getIsbns());
        assertNull(response.getBooks().get(0).getIsbn());
    }

    @Test
    void mapsEmptyUpstreamResults() throws Exception {
        JsonNode payload = objectMapper.readTree("{\"numFound\":0,\"docs\":[]}");
        when(restTemplate.getForObject(anyString(), eq(JsonNode.class))).thenReturn(payload);
        BookSearchRequest request = new BookSearchRequest();
        request.setQuery("no matches");
        BookResponse response = service.searchBooks(request);
        assertEquals(List.of(), response.getBooks());
        assertEquals(0, response.getTotalElements());
        assertEquals(0, response.getTotalPages());
    }

    @Test
    void boundsPublishDatesAndIgnoresMalformedValues() throws Exception {
        JsonNode payload = objectMapper.readTree("""
                {"numFound":2,"docs":[
                {"key":"/works/OL6W","title":"Many","publish_date":["2001","2002","2003","2004","2005",
                "2006","2007","2008","2009","2010","2011","2012","2001"," "]},
                {"key":"/works/OL7W","title":"Odd","publish_date":"2001"}]}
                """);
        when(restTemplate.getForObject(anyString(), eq(JsonNode.class))).thenReturn(payload);
        BookSearchRequest request = new BookSearchRequest();
        request.setQuery("many");

        BookResponse response = service.searchBooks(request);

        assertEquals(10, response.getBooks().get(0).getPublishDates().size());
        assertEquals("2010", response.getBooks().get(0).getPublishDates().get(9));
        assertNull(response.getBooks().get(1).getPublishDates());
    }
}
