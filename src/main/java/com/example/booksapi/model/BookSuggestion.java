package com.example.booksapi.model;

import java.util.List;

public record BookSuggestion(String title, List<String> authors) {
}
