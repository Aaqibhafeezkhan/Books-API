package com.example.booksapi.service;

import com.example.booksapi.model.Book;
import com.example.booksapi.model.BookResponse;
import com.example.booksapi.model.BookSearchRequest;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.StreamSupport;

@Service
public class OpenLibraryService {
    private static final String OPEN_LIBRARY_API_URL = "https://openlibrary.org/search.json";
    private static final String SEARCH_FIELDS =
            "key,title,author_name,first_publish_year,subject,isbn,cover_i";
    private final RestTemplate restTemplate;

    public OpenLibraryService(RestTemplate restTemplate) {
        this.restTemplate = restTemplate;
    }

    @Cacheable(
            cacheNames = "bookSearches",
            sync = true,
            key = "new org.springframework.cache.interceptor.SimpleKey(#request.query, #request.filterType, #request.filterValue, #request.page, #request.size, #request.sort, #request.coverSize)")
    public BookResponse searchBooks(BookSearchRequest request) {
        String url = buildSearchUrl(request);
        JsonNode response = restTemplate.getForObject(url, JsonNode.class);
        return mapToBookResponse(response, request.getPage(), request.getSize(), request.getCoverSize());
    }

    private String buildSearchUrl(BookSearchRequest request) {
        UriComponentsBuilder builder = UriComponentsBuilder.fromHttpUrl(OPEN_LIBRARY_API_URL)
                .queryParam("page", request.getPage() + 1)
                .queryParam("limit", request.getSize())
                .queryParam("fields", SEARCH_FIELDS);
        if (request.getFilterType() != null) {
            switch (request.getFilterType().toLowerCase()) {
                case "author" -> builder.queryParam("author", request.getFilterValue());
                case "subject" -> builder.queryParam("subject", request.getFilterValue());
                case "isbn" -> builder.queryParam("isbn", request.getFilterValue());
                default -> builder.queryParam("q", request.getQuery());
            }
        } else if (request.getQuery() != null) {
            builder.queryParam("q", request.getQuery());
        }
        String upstreamSort = switch (request.getSort() == null ? "relevance" : request.getSort()) {
            case "title" -> "title";
            case "newest" -> "new";
            case "oldest" -> "old";
            default -> null;
        };
        if (upstreamSort != null) builder.queryParam("sort", upstreamSort);
        return builder.build().toUriString();
    }

    private BookResponse mapToBookResponse(JsonNode response, int page, int size, String coverSize) {
        // Only the validated size names reach here; map to Open Library's suffix
        // instead of interpolating the caller's value into the URL.
        String coverSuffix = switch (coverSize == null ? "large" : coverSize) {
            case "small" -> "S";
            case "medium" -> "M";
            default -> "L";
        };
        BookResponse result = new BookResponse();
        List<Book> books = new ArrayList<>();
        JsonNode docs = response == null ? null : response.get("docs");
        if (docs != null && docs.isArray()) {
            for (JsonNode doc : docs) {
                Book book = new Book();
                book.setKey(doc.path("key").asText());
                book.setTitle(doc.path("title").asText());
                List<String> authors = new ArrayList<>();
                if (doc.path("author_name").isArray()) {
                    doc.path("author_name").forEach(value -> {
                        if (value.isTextual() && !value.asText().isBlank()) authors.add(value.asText());
                    });
                }
                book.setAuthors(authors);
                if (doc.hasNonNull("first_publish_year")) book.setPublishYear(doc.get("first_publish_year").asText());
                List<String> subjects = new ArrayList<>();
                if (doc.path("subject").isArray()) {
                    doc.path("subject").forEach(value -> {
                        if (value.isTextual() && !value.asText().isBlank()) subjects.add(value.asText());
                    });
                }
                book.setSubjects(subjects);
                List<String> isbnValues = StreamSupport.stream(doc.path("isbn").spliterator(), false)
                        .filter(JsonNode::isTextual)
                        .map(JsonNode::asText)
                        .filter(isbn -> !isbn.isBlank())
                        .distinct()
                        .toList();
                book.setIsbns(isbnValues);
                book.setIsbn(isbnValues.stream().findFirst().orElse(null));
                if (doc.hasNonNull("cover_i")) {
                    book.setCoverUrl("https://covers.openlibrary.org/b/id/" + doc.get("cover_i").asText() + "-" + coverSuffix + ".jpg");
                }
                books.add(book);
            }
        }
        long total = response == null ? 0 : response.path("numFound").asLong();
        result.setBooks(books);
        result.setPage(page);
        result.setSize(size);
        result.setTotalElements(total);
        result.setTotalPages(size > 0 ? (int) Math.ceil((double) total / size) : 0);
        return result;
    }
}
