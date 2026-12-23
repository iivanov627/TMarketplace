package com.example.catalog.service;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Optional;
import java.util.regex.Pattern;

@Component
public class SearchQueryTranslator {

    private static final Pattern RUSSIAN_WORD = Pattern.compile("[а-яё]+", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final Pattern ENGLISH_WORD = Pattern.compile("[a-zA-Z]+");

    private final RestClient translator;
    private final String apiKey;

    public SearchQueryTranslator(
            @Value("${CATALOG_TRANSLATION_URL:}") String baseUrl,
            @Value("${CATALOG_TRANSLATION_API_KEY:}") String apiKey
    ) {
        this.apiKey = apiKey;
        if (baseUrl.isBlank()) {
            translator = null;
        } else {
            var requestFactory = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
                    .connectTimeout(Duration.ofMillis(300))
                    .build());
            requestFactory.setReadTimeout(Duration.ofSeconds(2));
            translator = RestClient.builder().baseUrl(baseUrl).requestFactory(requestFactory).build();
        }
    }

    public Optional<String> translate(String text) {
        if (translator == null || text == null || text.length() > 256) {
            return Optional.empty();
        }
        boolean russian = RUSSIAN_WORD.matcher(text).find();
        if (!russian && !ENGLISH_WORD.matcher(text).find()) {
            return Optional.empty();
        }

        var form = new LinkedMultiValueMap<String, String>();
        form.add("q", text);
        form.add("source", russian ? "ru" : "en");
        form.add("target", russian ? "en" : "ru");
        if (!apiKey.isBlank()) {
            form.add("api_key", apiKey);
        }

        try {
            JsonNode response = translator.post().uri("/translate")
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form).retrieve().body(JsonNode.class);
            return Optional.ofNullable(response)
                    .map(json -> json.path("translatedText").asText().strip())
                    .filter(value -> !value.isBlank() && !value.equalsIgnoreCase(text));
        } catch (RestClientException exception) {
            return Optional.empty();
        }
    }
}
