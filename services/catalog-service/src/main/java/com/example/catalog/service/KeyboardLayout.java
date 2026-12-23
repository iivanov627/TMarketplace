package com.example.catalog.service;

import java.util.Locale;
import java.util.Optional;

final class KeyboardLayout {

    private static final String ENGLISH = "qwertyuiop[]asdfghjkl;'zxcvbnm,.`";
    private static final String RUSSIAN = "йцукенгшщзхъфывапролджэячсмитьбюё";

    private KeyboardLayout() {
    }

    static Optional<String> alternate(String text) {
        if (text == null || text.isBlank()) {
            return Optional.empty();
        }
        String normalized = text.toLowerCase(Locale.ROOT);
        boolean english = normalized.chars().anyMatch(c -> c >= 'a' && c <= 'z');
        boolean russian = normalized.chars().anyMatch(c -> c >= 'а' && c <= 'я' || c == 'ё');
        if (english == russian) {
            return Optional.empty();
        }

        String source = english ? ENGLISH : RUSSIAN;
        String target = english ? RUSSIAN : ENGLISH;
        var result = new StringBuilder();
        for (char character : normalized.toCharArray()) {
            int position = source.indexOf(character);
            result.append(position >= 0 ? target.charAt(position) : character);
        }
        return Optional.of(result.toString());
    }
}
