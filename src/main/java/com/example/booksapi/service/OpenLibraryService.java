package com.example.booksapi.service;

import com.example.booksapi.model.Book;
import com.example.booksapi.model.BookResponse;
import com.example.booksapi.model.BookSearchRequest;
import com.example.booksapi.model.BookSuggestion;
import com.example.booksapi.model.BookSuggestionRequest;
import com.example.booksapi.model.BookSuggestionResponse;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import java.time.Clock;
import java.time.Duration;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.StreamSupport;

@Service
public class OpenLibraryService {
    public static final class InvalidSearchResponseException extends RuntimeException {
    }
    public static final class InvalidAuthorWorksResponseException extends RuntimeException {
        public InvalidAuthorWorksResponseException() {
        }

        public InvalidAuthorWorksResponseException(Throwable cause) {
            super(cause);
        }
    }
    public static final class AuthorNotFoundException extends RuntimeException {
    }

    private static final String OPEN_LIBRARY_API_URL = "https://openlibrary.org/search.json";
    private static final String AUTHOR_WORKS_URL =
            "https://openlibrary.org/authors/{authorId}/works.json?limit={size}&offset={offset}";
    private static final Pattern WORK_KEY = Pattern.compile("/works/OL[0-9]+W");
    private static final Pattern PUBLICATION_YEAR = Pattern.compile("(?<![0-9])[0-9]{4}(?![0-9])");
    private static final String SEARCH_FIELDS =
            "key,title,author_name,first_publish_year,publish_date,subject,isbn,cover_i";
    // The query is a URI variable, so that "&" and "{" in it stay part of the text.
    private static final String SUGGESTIONS_URL =
            OPEN_LIBRARY_API_URL + "?limit={limit}&fields=title,author_name&q={query}";
    private final RestTemplate restTemplate;
    private final int maxAttempts;
    private final Duration maxRetryWait;
    private final Duration totalRetryBudget;
    private final Clock clock;
    private final Sleeper sleeper;

    @FunctionalInterface
    interface Sleeper {
        void sleep(Duration duration) throws InterruptedException;
    }

    public OpenLibraryService(RestTemplate restTemplate) {
        this(restTemplate, 3, Duration.ofSeconds(5), Duration.ofSeconds(10),
                Clock.systemUTC(), d -> Thread.sleep(d.toMillis()));
    }

    @Autowired
    public OpenLibraryService(RestTemplate restTemplate,
                              @Value("${openlibrary.retry.max-attempts:3}") int maxAttempts,
                              @Value("${openlibrary.retry.max-wait-ms:5000}") long maxWaitMs,
                              @Value("${openlibrary.retry.total-budget-ms:10000}") long totalBudgetMs) {
        this(restTemplate, maxAttempts, Duration.ofMillis(maxWaitMs), Duration.ofMillis(totalBudgetMs),
                Clock.systemUTC(), d -> Thread.sleep(d.toMillis()));
    }

    OpenLibraryService(RestTemplate restTemplate, int maxAttempts, Duration maxRetryWait,
                       Duration totalRetryBudget, Clock clock, Sleeper sleeper) {
        this.restTemplate = restTemplate;
        this.maxAttempts = Math.max(1, maxAttempts);
        this.maxRetryWait = maxRetryWait.isNegative() ? Duration.ZERO : maxRetryWait;
        this.totalRetryBudget = totalRetryBudget.isNegative() ? Duration.ZERO : totalRetryBudget;
        this.clock = clock;
        this.sleeper = sleeper;
    }

    @Cacheable(
            cacheNames = "bookSearches",
            sync = true,
            key = "new org.springframework.cache.interceptor.SimpleKey(#request.query, #request.filterType, #request.filterValue, #request.page, #request.size, #request.sort, #request.coverSize)")
    public BookResponse searchBooks(BookSearchRequest request) {
        String url = buildSearchUrl(request);
        JsonNode response = getWithRetry(url);
        return mapToBookResponse(response, request.getPage(), request.getSize(), request.getCoverSize());
    }

    @Cacheable(cacheNames = "authorWorks", sync = true)
    public BookResponse authorWorks(String authorId, int page, int size) {
        JsonNode response;
        try {
            response = getWithRetry(AUTHOR_WORKS_URL, authorId, size, (long) page * size);
        } catch (HttpClientErrorException.NotFound e) {
            throw new AuthorNotFoundException();
        } catch (HttpStatusCodeException | ResourceAccessException e) {
            throw e;
        } catch (RestClientException e) {
            throw new InvalidAuthorWorksResponseException(e);
        }
        return mapAuthorWorks(response, page, size);
    }

    @Cacheable(
            cacheNames = "bookSuggestions",
            sync = true,
            key = "new org.springframework.cache.interceptor.SimpleKey(#request.normalizedQuery, #request.limit)")
    public BookSuggestionResponse suggestBooks(BookSuggestionRequest request) {
        JsonNode response = getWithRetry(SUGGESTIONS_URL, request.getLimit(), request.getQuery());
        List<BookSuggestion> suggestions = mapToBookResponse(response, 0, request.getLimit(), null).getBooks().stream()
                .map(book -> new BookSuggestion(normalizeSpaces(book.getTitle()),
                        book.getAuthors().stream().map(OpenLibraryService::normalizeSpaces).distinct().toList()))
                .filter(suggestion -> !suggestion.title().isEmpty())
                .distinct()
                .limit(request.getLimit())
                .toList();
        return new BookSuggestionResponse(suggestions);
    }

    private static String normalizeSpaces(String text) {
        return text.strip().replaceAll("\\s+", " ");
    }

    // Retries only transient 429/503 responses, honoring Retry-After within a
    // per-wait cap and a strict total budget. Failures are never cached: the
    // exception propagates out of the @Cacheable method.
    private JsonNode getWithRetry(String url, Object... uriVariables) {
        Duration waited = Duration.ZERO;
        for (int attempt = 1; ; attempt++) {
            try {
                return restTemplate.getForObject(url, JsonNode.class, uriVariables);
            } catch (HttpStatusCodeException e) {
                boolean transientStatus = e.getStatusCode() == HttpStatus.TOO_MANY_REQUESTS
                        || e.getStatusCode() == HttpStatus.SERVICE_UNAVAILABLE;
                if (!transientStatus || attempt >= maxAttempts) {
                    throw e;
                }
                Duration wait = retryAfter(e.getResponseHeaders());
                if (wait.compareTo(maxRetryWait) > 0) {
                    wait = maxRetryWait;
                }
                if (waited.plus(wait).compareTo(totalRetryBudget) > 0) {
                    throw e;
                }
                try {
                    sleeper.sleep(wait);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw e;
                }
                waited = waited.plus(wait);
            }
        }
    }

    // Retry-After as delta-seconds or HTTP-date; missing, invalid or past
    // values mean retrying without a wait.
    private Duration retryAfter(HttpHeaders headers) {
        String value = headers == null ? null : headers.getFirst(HttpHeaders.RETRY_AFTER);
        if (value == null || value.isBlank()) {
            return Duration.ZERO;
        }
        value = value.trim();
        try {
            long seconds = Long.parseLong(value);
            return seconds <= 0 ? Duration.ZERO : Duration.ofSeconds(seconds);
        } catch (NumberFormatException notDeltaSeconds) {
            try {
                ZonedDateTime retryAt = ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME);
                Duration wait = Duration.between(clock.instant(), retryAt.toInstant());
                return wait.isNegative() ? Duration.ZERO : wait;
            } catch (DateTimeParseException invalid) {
                return Duration.ZERO;
            }
        }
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
                case "publisher" -> builder.queryParam("publisher", request.getFilterValue());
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
        if (response == null || !response.isObject()) {
            throw new InvalidSearchResponseException();
        }
        JsonNode docs = response.path("docs");
        JsonNode count = response.path("numFound");
        if (!docs.isArray() || !count.isIntegralNumber() || !count.canConvertToLong() || count.longValue() < 0) {
            throw new InvalidSearchResponseException();
        }

        List<Book> books = new ArrayList<>();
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
            List<String> publishDates = textValues(doc.path("publish_date")).stream()
                    .map(String::trim).distinct().limit(10).toList();
            if (!publishDates.isEmpty()) book.setPublishDates(publishDates);
            book.setSubjects(textValues(doc.path("subject")));
            List<String> isbnValues = StreamSupport.stream(doc.path("isbn").spliterator(), false)
                    .filter(JsonNode::isTextual)
                    .map(JsonNode::asText)
                    .filter(isbn -> !isbn.isBlank())
                    .distinct()
                    .toList();
            book.setIsbns(isbnValues);
            book.setIsbn(isbnValues.stream().findFirst().orElse(null));
            if (doc.hasNonNull("cover_i")) {
                book.setCoverUrl(coverUrl(doc.get("cover_i").asText(), coverSuffix));
            }
            books.add(book);
        }
        return bookPage(books, page, size, count.longValue());
    }

    private BookResponse mapAuthorWorks(JsonNode response, int page, int size) {
        if (response == null || !response.isObject()) {
            throw new InvalidAuthorWorksResponseException();
        }
        JsonNode entries = response.path("entries");
        JsonNode count = response.path("size");
        if (!entries.isArray() || !count.isIntegralNumber() || !count.canConvertToLong()
                || count.longValue() < entries.size() || entries.size() > size) {
            throw new InvalidAuthorWorksResponseException();
        }

        List<Book> books = new ArrayList<>();
        for (JsonNode entry : entries) {
            JsonNode key = entry.path("key");
            JsonNode title = entry.path("title");
            if (!key.isTextual() || !WORK_KEY.matcher(key.textValue()).matches()
                    || !title.isTextual() || title.textValue().isBlank()) {
                throw new InvalidAuthorWorksResponseException();
            }
            Book book = new Book();
            book.setKey(key.textValue());
            book.setTitle(title.textValue());
            book.setAuthors(List.of());
            book.setIsbns(List.of());
            book.setSubjects(textValues(entry.path("subjects")));
            JsonNode publication = entry.path("first_publish_date");
            if (publication.isTextual()) {
                var year = PUBLICATION_YEAR.matcher(publication.textValue());
                if (year.find()) {
                    String firstYear = year.group();
                    if (!year.find()) book.setPublishYear(firstYear);
                }
            }
            JsonNode covers = entry.path("covers");
            if (covers.isArray()) {
                for (JsonNode cover : covers) {
                    if (cover.isIntegralNumber() && cover.canConvertToLong() && cover.longValue() > 0) {
                        book.setCoverUrl(coverUrl(cover.asText(), "L"));
                        break;
                    }
                }
            }
            books.add(book);
        }
        return bookPage(books, page, size, count.longValue());
    }

    private static List<String> textValues(JsonNode values) {
        List<String> result = new ArrayList<>();
        if (values.isArray()) {
            for (JsonNode value : values) {
                if (value.isTextual() && !value.textValue().isBlank()) result.add(value.textValue());
            }
        }
        return result;
    }

    private static String coverUrl(String coverId, String coverSuffix) {
        return "https://covers.openlibrary.org/b/id/" + coverId + "-" + coverSuffix + ".jpg";
    }

    private static BookResponse bookPage(List<Book> books, int page, int size, long total) {
        BookResponse result = new BookResponse();
        result.setBooks(books);
        result.setPage(page);
        result.setSize(size);
        result.setTotalElements(total);
        result.setTotalPages(size > 0 ? (int) Math.ceil((double) total / size) : 0);
        return result;
    }
}
