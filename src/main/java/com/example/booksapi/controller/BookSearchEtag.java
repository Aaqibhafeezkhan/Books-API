package com.example.booksapi.controller;

import com.example.booksapi.model.BookResponse;
import com.example.booksapi.model.BookSearchRequest;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

/**
 * Builds strong ETags for book search responses and evaluates {@code If-None-Match}.
 *
 * <p>The tag is a SHA-256 digest over the request fields that shape the query
 * (query, filter type, filter value, sort, cover size, page, size) and the serialized mapped
 * response, so any change to those inputs or to the returned books produces a
 * different validator.
 */
final class BookSearchEtag {

    private BookSearchEtag() {
    }

    static String create(BookSearchRequest request, BookResponse response, ObjectMapper objectMapper) {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 is not available", ex);
        }
        update(digest, request.getQuery());
        update(digest, request.getFilterType());
        update(digest, request.getFilterValue());
        update(digest, request.getSort());
        update(digest, request.getCoverSize());
        update(digest, Integer.toString(request.getPage()));
        update(digest, Integer.toString(request.getSize()));
        try {
            digest.update(objectMapper.writeValueAsBytes(response));
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Could not serialize the search response", ex);
        }
        return "\"" + HexFormat.of().formatHex(digest.digest()) + "\"";
    }

    private static void update(MessageDigest digest, String value) {
        // Length-prefixed so null, empty and adjacent values stay distinct.
        byte[] bytes = value == null ? new byte[0] : value.getBytes(StandardCharsets.UTF_8);
        String prefix = value == null ? "-1:" : bytes.length + ":";
        digest.update(prefix.getBytes(StandardCharsets.UTF_8));
        digest.update(bytes);
    }

    /**
     * Returns true when an {@code If-None-Match} header value matches the given entity-tag.
     *
     * <p>Uses the weak comparison function of RFC 9110: the {@code W/} prefix is
     * ignored, a comma-separated list matches when any member matches, and
     * {@code *} matches any current representation. A missing, blank or malformed
     * header never matches.
     */
    static boolean matchesIfNoneMatch(String ifNoneMatch, String etag) {
        if (ifNoneMatch == null || ifNoneMatch.isBlank() || etag == null) {
            return false;
        }
        String current = opaqueTag(etag);
        if (current == null) {
            return false;
        }
        for (String candidate : splitTags(ifNoneMatch)) {
            String trimmed = candidate.trim();
            if (trimmed.equals("*")) {
                return true;
            }
            String opaque = opaqueTag(trimmed);
            if (opaque != null && opaque.equals(current)) {
                return true;
            }
        }
        return false;
    }

    // Returns the quoted opaque-tag without any W/ prefix, or null when malformed.
    private static String opaqueTag(String tag) {
        String value = tag.trim();
        if (value.startsWith("W/")) {
            value = value.substring(2);
        }
        if (value.length() < 2 || value.charAt(0) != '"' || value.charAt(value.length() - 1) != '"') {
            return null;
        }
        if (value.substring(1, value.length() - 1).indexOf('"') >= 0) {
            return null;
        }
        return value;
    }

    private static List<String> splitTags(String header) {
        List<String> tags = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inQuotes = false;
        for (int i = 0; i < header.length(); i++) {
            char ch = header.charAt(i);
            if (ch == '"') {
                inQuotes = !inQuotes;
                current.append(ch);
            } else if (ch == ',' && !inQuotes) {
                tags.add(current.toString());
                current.setLength(0);
            } else {
                current.append(ch);
            }
        }
        if (inQuotes) {
            // Unbalanced quotes make the whole header malformed: match nothing.
            return List.of();
        }
        tags.add(current.toString());
        return tags;
    }
}
