# Books-API

[![Build](https://github.com/Aaqibhafeezkhan/Books-API/actions/workflows/maven.yml/badge.svg)](https://github.com/Aaqibhafeezkhan/Books-API/actions/workflows/maven.yml)

A Java 17 and Spring Boot REST API for searching and discovering books through the [Open Library Search API](https://openlibrary.org/developers/api). It includes title and field-based search, pagination, in-process caching, OpenAPI documentation, and a small browser-based API playground.

[![License: MIT](https://img.shields.io/badge/License-MIT-yellow.svg)](LICENSE)

## What it provides

- Search Open Library by query, author, subject, or ISBN.
- Paginated results with a consistent response model.
- In-process response caching with configurable expiry and capacity.
- Conditional search responses with ETag and If-None-Match (304 Not Modified).
- Upstream timeout configuration and standardized upstream error responses.
- Swagger UI and an OpenAPI JSON document through Springdoc.
- A browser playground served by the Spring Boot application.

## Architecture

A search request follows this path:

1. `BookController` exposes `GET /api/v1/books/search` as the versioned endpoint and retains `GET /api/books/search` as a compatibility alias. Both routes validate the same request contract.
2. `OpenLibraryService` builds the upstream Open Library query and maps returned documents into the API's `BookResponse` model.
3. The Spring Cache abstraction and Caffeine cache reuse identical searches within the configured TTL.
4. `WebConfig` configures the Open Library HTTP client's connect and read timeouts.
5. `GlobalExceptionHandler` translates upstream connectivity and HTTP failures into API error responses.

The browser playground is served from `src/main/resources/static/`. Configuration is in `src/main/resources/application.properties`; tests live under `src/test/java/`.

### Project layout

- `controller/`: REST request handling.
- `model/`: search request and response types.
- `service/`: Open Library requests and response mapping.
- `config/`: HTTP client, cache, and exception configuration.
- `src/main/resources/static/`: browser playground assets.
- `src/test/java/`: automated tests.

## Run locally

### Requirements

- Java 17
- Maven
- Docker (optional, for the container workflow)

Start the application with Maven:

```bash
mvn spring-boot:run
```

The API and browser playground are available at [http://localhost:8080](http://localhost:8080).

Run the test suite:

```bash
mvn test
```

Run the browser playground regression harness with Node.js:

```bash
node src/test/js/app.test.cjs
```

Build the executable JAR:

```bash
mvn clean package
```

## API

### Search books

`GET /api/v1/books/search`

New clients should use the versioned route. The existing `GET /api/books/search` route remains available as a compatibility alias with the same request, response, validation, and conditional-request behavior. No removal date is set for the unversioned route; future breaking API changes should use a new versioned namespace rather than changing the v1 contract in place.

General search:

```bash
curl "http://localhost:8080/api/v1/books/search?query=dune"
```

Search by author:

```bash
curl "http://localhost:8080/api/v1/books/search?filterType=author&filterValue=Frank+Herbert"
```

Search by subject, ISBN or publisher by setting `filterType` to `subject`, `isbn` or `publisher` and supplying the matching `filterValue`.

| Parameter | Default | Description |
| --- | --- | --- |
| `query` | — | General search query. Maximum 200 characters. |
| `filterType` | — | Optional field search: `author`, `subject`, `isbn`, or `publisher`. |
| `filterValue` | — | Value for the selected field filter. Maximum 200 characters. |
| `page` | `0` | Zero-based page index. Valid range: 0 to 1000. |
| `size` | `10` | Number of results per page. Valid range: 1–100. |
| `sort` | `relevance` | Result order: `relevance`, `title`, `newest`, or `oldest`. |
| `coverSize` | `large` | Cover image size in `coverUrl`: `small`, `medium`, or `large`. |

Provide `filterType` and `filterValue` together. The API rejects unsupported filter types, incomplete filter pairs, and values outside the documented length and pagination bounds.

A successful response contains pagination metadata and a `books` array. Each book can include `key`, `title`, `authors`, `publishYear`, `publishDates`, `subjects`, `isbn`, `isbns`, and `coverUrl`.
`publishDates` holds up to ten distinct publication-date samples from Open Library and is null when none are available. Note that `isbn` contains the first available ISBN, while `isbns` contains the unique ISBN values.

Example response shape:

```json
{
  "books": [
    {
      "key": "/works/OL…",
      "title": "Dune",
      "authors": ["Frank Herbert"],
      "publishYear": "1965",
      "publishDates": ["1965", "Aug 01, 1990"],
      "subjects": ["Science fiction"],
      "isbn": "9780441172719",
      "isbns": ["9780441172719", "0441172717"],
      "coverUrl": "https://covers.openlibrary.org/b/id/…-L.jpg"
    }
  ],
  "page": 0,
  "size": 10,
  "totalElements": 1,
  "totalPages": 1
}
```

The returned books and totals depend on the current upstream Open Library results.

#### Conditional requests

Successful search responses include a strong `ETag` header. The tag is derived from the search parameters (`query`, `filterType`, `filterValue`, `sort`, `coverSize`, `page`, `size`) and the mapped response content, so a different query, page, filter, sort order, or result set produces a different tag.

Send the tag back in an `If-None-Match` header to skip downloading an unchanged body:

```bash
curl -i -H 'If-None-Match: "<etag>"' "http://localhost:8080/api/v1/books/search?query=dune"
```

When the validator matches, the API returns `304 Not Modified` with the current `ETag` header and no body. Matching follows RFC 9110 weak comparison: the `W/` prefix is ignored, a comma-separated list matches when any tag matches, and `*` matches the current representation. An absent, stale, or malformed validator gets the normal `200 OK` response with a fresh `ETag`. Validation and upstream error responses do not include an `ETag`.

### Suggest books

`GET /api/v1/books/suggestions`

A short list of titles and authors for a search box, without paging:

```bash
curl "http://localhost:8080/api/v1/books/suggestions?query=dun&limit=3"
```

| Parameter | Default | Description |
| --- | --- | --- |
| `query` | — | Required. 2 to 100 characters, not counting spaces around it. |
| `limit` | `5` | Largest number of suggestions. Valid range: 1–10. |

```json
{
  "suggestions": [
    { "title": "Dune", "authors": ["Frank Herbert"] }
  ]
}
```

Results without a title and repeats are left out, so there can be fewer suggestions than `limit`. Suggestions use the same Open Library timeouts, retries and error responses as the search. Successful responses are cached separately from search results with the same configured TTL and size bounds. Cache keys normalize case and repeated whitespace without changing the request value used for validation.

### List an author's works

`GET /api/v1/authors/{authorId}/works`

```bash
curl "http://localhost:8080/api/v1/authors/OL23919A/works?page=1&size=10"
```

| Parameter | Location | Default | Description |
| --- | --- | --- | --- |
| `authorId` | Path | Required | Open Library author ID in the form `OL` followed by digits and `A`, for example `OL23919A`. |
| `page` | Query | `0` | Zero-based page index from 0 to 1000. |
| `size` | Query | `10` | Maximum works per page, from 1 to 100. |

The response uses the search format with `books`, `page`, `size`, `totalElements`, and `totalPages`. A page can have an empty `books` array, including when the author has no works or the requested page is past the end. Each work includes its key and title, plus subjects, a publication year, and a cover when that information is available. The Open Library works response provides author IDs in place of names and omits edition ISBNs, so `authors` and `isbns` are empty arrays.

An unknown author returns `404` with `NOT_FOUND`. Invalid parameters return `400`. The endpoint uses the same timeouts, retry settings, and upstream error responses as search. Malformed upstream works responses return `502`.

### API documentation

When the application is running locally:

- Swagger UI: [http://localhost:8080/swagger-ui/index.html](http://localhost:8080/swagger-ui/index.html)
- OpenAPI JSON: [http://localhost:8080/v3/api-docs](http://localhost:8080/v3/api-docs)

### Error handling

Upstream connectivity failures return HTTP 503. Upstream rate limiting returns HTTP 429. Other unexpected upstream HTTP responses return HTTP 502. Unhandled server errors return HTTP 500. Invalid request parameters return HTTP 400 with errorCode `VALIDATION_ERROR` and a `fieldErrors` object keyed by request field.

Standardized error responses use this shape:

```json
{
  "timestamp": "2026-01-01T12:00:00Z",
  "status": 503,
  "errorCode": "UPSTREAM_UNAVAILABLE",
  "message": "The book service is temporarily unavailable",
  "path": "/api/v1/books/search",
  "fieldErrors": {},
  "requestId": "9e5b6f0c-84bd-4f95-9d58-89ec5d8d9780"
}
```

If Open Library still returns HTTP 429 when the configured retries end, the API returns HTTP 429 with errorCode `UPSTREAM_RATE_LIMITED`. A `Retry-After` header in seconds is included when Open Library provides a delay greater than zero and no longer than 24 hours, either as delta-seconds or as an HTTP-date.

The response includes a stable errorCode, request path, ISO-8601 timestamp, and request correlation ID. Internal exception messages and upstream response bodies are not exposed.

#### Request correlation

Every incoming request receives an `X-Request-Id`. A supplied value is trimmed and preserved only when it contains ASCII letters, digits, dots, underscores, or hyphens and is no longer than 64 characters. A missing or invalid value is replaced with a generated UUID.

The resolved ID is returned in the `X-Request-Id` response header for both successful and error responses. Standardized error responses also include the same value in the `requestId` JSON field. The filter places the ID in the SLF4J Mapped Diagnostic Context (MDC) under `requestId` while the request is processed, allowing application logs to be correlated with the response. The MDC entry is removed when the filter chain completes. Successful response bodies are unchanged; correlation is exposed through the response header.

### Health endpoints

Actuator exposes only GET /actuator/health, GET /actuator/health/liveness, and GET /actuator/health/readiness. Health details and unrelated management endpoints are not publicly exposed.

### Cache management endpoints

Cache statistics and eviction are disabled by default. When enabled, both routes require the shared token in the `X-Cache-Admin-Token` header; the token is compared in constant time.

- `GET /api/cache/stats` returns the entry count, hit, miss, load and eviction counts, request count and hit rate for the `bookSearches` cache.
- `DELETE /api/cache/bookSearches` evicts every cached search response and reports how many entries were removed.

When management is disabled, both routes return `404` with errorCode `NOT_FOUND`. If management is enabled without a non-blank token, both routes fail closed with `503` and errorCode `CACHE_MANAGEMENT_UNAVAILABLE`. A missing or wrong token returns `401` with errorCode `UNAUTHORIZED`. Responses use `Cache-Control: no-store` and the standard error response shape.

```bash
curl -H "X-Cache-Admin-Token: $BOOKS_CACHE_MANAGEMENT_TOKEN" http://localhost:8080/api/cache/stats
curl -X DELETE -H "X-Cache-Admin-Token: $BOOKS_CACHE_MANAGEMENT_TOKEN" http://localhost:8080/api/cache/bookSearches
```

## Configuration

The following environment variables can be used to tune the application. Defaults are defined in `application.properties`.

| Environment variable | Default | Purpose |
| --- | ---: | --- |
| `PORT` | `8080` | HTTP server port. |
| `OPENLIBRARY_CONNECT_TIMEOUT_MS` | `3000` | Connect timeout for Open Library requests. |
| `OPENLIBRARY_READ_TIMEOUT_MS` | `5000` | Read timeout for Open Library requests. |
| `OPENLIBRARY_RETRY_MAX_ATTEMPTS` | `3` | Total attempts for transient upstream 429/503 responses. |
| `OPENLIBRARY_RETRY_MAX_WAIT_MS` | `5000` | Longest single wait between retries; `Retry-After` is honored up to this cap. |
| `OPENLIBRARY_RETRY_TOTAL_BUDGET_MS` | `10000` | Total waiting budget across all retries of one request. |
| `BOOKS_CACHE_TTL_SECONDS` | `300` | Cache entry lifetime in seconds. |
| `BOOKS_CACHE_MAX_SIZE` | `500` | Maximum number of entries in each cache. |
| `BOOKS_CACHE_MANAGEMENT_ENABLED` | `false` | Enables the operator cache statistics and eviction endpoints. |
| `BOOKS_CACHE_MANAGEMENT_TOKEN` | _(empty)_ | Shared token required in the `X-Cache-Admin-Token` header; when empty, the enabled endpoints fail closed. Use a long random value. |

The cache is local to each application instance. It is not a shared or distributed cache. Sort is part of the cache key, so differently ordered searches do not reuse one another's cached response.

The API maps `title` to Open Library's title sort, `newest` to `new`, and `oldest` to `old`. `relevance` uses Open Library's default relevance order and does not send a sort parameter upstream.

## Caching

Search responses are cached using Caffeine. The cache key includes the query, filter type, filter value, page, page size, sort, and cover size. This keeps differently ordered searches and pages separate while allowing identical requests to reuse a cached result. Concurrent requests for the same uncached search share a single upstream load; a failed load is not cached and can be retried. Caffeine statistics are recorded and can be inspected or cleared through the [cache management endpoints](#cache-management-endpoints) when management is enabled.

Author works use a separate cache keyed by author ID, page, and page size. Successful pages are cached, including empty pages. Both caches use the configured entry limit and TTL. The cache management endpoints apply to search responses.

## Deployment

The repository includes deployment configuration for:

- **Docker:** build and run the included container image.
- **Render:** create a Web Service from the repository and apply the `render.yaml` blueprint. It configures the Docker runtime, port, and health-check path.
- **Railway:** connect the repository and use the checked-in `railway.json` configuration. It defines the Maven build command and starts the packaged JAR on Railway's `PORT`.

For a local Docker run:

```bash
docker build -t books-api .
docker run --rm -p 8080:8080 books-api
```

## Contributing

Contributions are welcome. Start with the [contributor guide](CONTRIBUTING.md), then choose a task that is open and unassigned:

- [Good first issues](https://github.com/Aaqibhafeezkhan/Books-API/issues?q=is%3Aissue+is%3Aopen+no%3Aassignee+label%3A%22good+first+issue%22)
- [Help wanted](https://github.com/Aaqibhafeezkhan/Books-API/issues?q=is%3Aissue+is%3Aopen+no%3Aassignee+label%3A%22help+wanted%22)
- [All open, unassigned issues](https://github.com/Aaqibhafeezkhan/Books-API/issues?q=is%3Aissue+is%3Aopen+no%3Aassignee)

Please comment on an issue with your intended approach before starting work, and check that no active pull request already covers it. Keep one issue per pull request and include relevant tests.

## License

Books-API is released under the [MIT License](LICENSE).
