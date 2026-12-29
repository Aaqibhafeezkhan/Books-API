package com.example.booksapi.model;

import java.util.List;

public record BookSuggestionResponse(List<BookSuggestion> suggestions) {
}
