package com.example.catalog.service;

import com.example.catalog.port.CategoryCatalog;
import com.example.catalog.entity.ProductSearchDocument;
import com.example.catalog.exception.ElasticsearchUnavailableException;
import com.example.catalog.entity.Product;
import com.example.catalog.entity.ProductStatus;
import com.example.catalog.dto.AttributeFilterResponse;
import com.example.catalog.dto.CategoryAttribute;
import com.example.catalog.enums.AttributeType;
import com.example.catalog.port.ProductSearch;

import co.elastic.clients.elasticsearch._types.aggregations.Aggregate;
import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.query_dsl.Operator;
import co.elastic.clients.elasticsearch._types.query_dsl.Query;
import co.elastic.clients.elasticsearch._types.FieldValue;
import co.elastic.clients.elasticsearch.core.SearchResponse;
import co.elastic.clients.elasticsearch.indices.CreateIndexRequest;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;

import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.concurrent.atomic.AtomicBoolean;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import co.elastic.clients.elasticsearch._types.SortOrder;
import co.elastic.clients.elasticsearch._types.SortOptions;

import com.fasterxml.jackson.core.JsonProcessingException;

import java.io.IOException;
import java.io.StringReader;
import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.HashMap;
import java.util.Map;

@Service
public class ElasticsearchProductSearchService implements ProductSearch {

    private static final Logger log = LoggerFactory.getLogger(ElasticsearchProductSearchService.class);
    private static final String PRODUCT_INDEX_DEFINITION = """
            {
                        "settings": {
                          "index.max_ngram_diff": 18,
                          "analysis": {
                            "tokenizer": {
                              "product_substring_tokenizer": {
                                "type": "ngram",
                                "min_gram": 2,
                                "max_gram": 20,
                                "token_chars": ["letter", "digit"]
                              }
                            },
                            "analyzer": {
                              "product_substring_index": {
                                "type": "custom",
                                "tokenizer": "product_substring_tokenizer",
                                "filter": ["lowercase"]
                              }
                            }
                          }
                        },
                        "mappings": {
                          "properties": {
                            "id": { "type": "keyword" },
                            "sellerId": { "type": "keyword" },
                            "translatedName": { "type": "text", "fields": { "en": { "type": "text", "analyzer": "english" } } },
                            "translatedDescription": { "type": "text", "fields": { "en": { "type": "text", "analyzer": "english" } } },
                            "categoryId": { "type": "keyword" },
                            "name": {
                              "type": "text",
                              "fields": {
                                "keyword": {
                                  "type": "keyword",
                                  "ignore_above": 256
                                },
                                "en": {
                                  "type": "text",
                                  "analyzer": "english"
                                },
                                "ru": {
                                  "type": "text",
                                  "analyzer": "russian"
                                },
                                "substring": {
                                  "type": "text",
                                  "analyzer": "product_substring_index",
                                  "search_analyzer": "standard"
                                }
                              }
                            },
                            "description": {
                              "type": "text",
                              "fields": {
                                "en": {
                                  "type": "text",
                                  "analyzer": "english"
                                },
                                "ru": {
                                  "type": "text",
                                  "analyzer": "russian"
                                },
                                "substring": {
                                  "type": "text",
                                  "analyzer": "product_substring_index",
                                  "search_analyzer": "standard"
                                }
                              }
                            },
                            "price": { "type": "double" },
                            "stock": { "type": "integer" },
                            "status": { "type": "keyword" },
                            "createdAt": { "type": "date" },
                            "attributes": {
                              "type": "object",
                              "dynamic": true
                            }
                          }
                        }
                      }
            """;

    private final ElasticsearchClient client;
    private final ObjectMapper objectMapper;
    private final CategoryCatalog categories;
    private final String indexName;

    private final AtomicBoolean indexInitialized = new AtomicBoolean(false);

    private final SearchQueryTranslator searchQueryTranslator;

    public ElasticsearchProductSearchService(
            ElasticsearchClient client,
            ObjectMapper objectMapper,
            CategoryCatalog categories,
            SearchQueryTranslator searchQueryTranslator,
            @Value("${catalog.search.index:products_substring_v3}") String indexName) {
        this.client = client;
        this.objectMapper = objectMapper;
        this.categories = categories;
        this.searchQueryTranslator = searchQueryTranslator;
        this.indexName = indexName;
    }

    @PostConstruct
    public void init() {
        try {
            ensureIndex();
            log.info("Elasticsearch index '{}' initialized successfully", indexName);
        } catch (Exception e) {
            log.error(
                    "Failed to initialize Elasticsearch index '{}'. Catalog service cannot start.",
                    indexName,
                    e
            );

            throw new IllegalStateException(
                    "Failed to initialize Elasticsearch index: " + indexName,
                    e
            );
        }
    }

    @Override
    @CircuitBreaker(name = "elasticsearch", fallbackMethod = "fallbackSearch")
    public Page<ProductSearchDocument> searchPublished(
            String text,
            List<UUID> categoryIds,
            BigDecimal minPrice,
            BigDecimal maxPrice,
            String attributes,
            Pageable pageable
    ) {
        Map<String, List<JsonNode>> attributeFilters = parseAttributes(attributes);
        boolean hasSearchText = text != null && !text.isBlank();
        var translatedText = searchQueryTranslator.translate(text);
        List<FieldValue> matchingCategoryIds = hasSearchText
                ? categories.findCategoryAndDescendantIdsByName(text).stream()
                .map(id -> FieldValue.of(id.toString()))
                .toList()
                : List.of();
        Query query = Query.of(q -> q.bool(bool -> {
            if (hasSearchText) {
                bool.should(m -> m.constantScore(c -> c
                        .filter(f -> f.term(t -> t.field("name.keyword")
                                .value(text).caseInsensitive(true)))
                        .boost(100f)));
                bool.should(m -> m.matchPhrase(phrase -> phrase
                        .field("name").query(text).boost(12f)));
                bool.should(m -> m.multiMatch(mm -> mm
                        .query(text)
                        .fields("name^5", "description")
                        .operator(Operator.And)
                        .boost(3f)));
                bool.should(m -> m.multiMatch(mm -> mm
                        .query(text)
                        .fields("name^3", "name.substring^3",
                                "description", "description.substring")
                        .minimumShouldMatch("75%")
                        .boost(0.5f)));
                bool.should(m -> m.multiMatch(mm -> mm
                        .query(text)
                        .fields("name.ru^3", "description.ru", "name.en^3", "description.en",
                                "translatedName.en^2", "translatedDescription.en")
                        .operator(Operator.And)));
                bool.should(keyboardLayoutQuery(text));
                bool.should(m -> m.multiMatch(mm -> mm
                        .query(text)
                        .fields("name^3", "description", "translatedName^2", "translatedDescription")
                        .fuzziness("AUTO")
                        .minimumShouldMatch("75%")
                        .boost(0.3f)));
                translatedText.ifPresent(translation -> {
                    bool.should(m -> m.multiMatch(mm -> mm
                            .query(translation)
                            .fields("name^3", "description", "name.ru^2", "description.ru",
                                    "name.en^2", "description.en")
                            .operator(Operator.And)
                            .boost(0.5f)));
                    bool.should(m -> m.multiMatch(mm -> mm
                            .query(translation)
                            .fields("name^3", "description")
                            .fuzziness("AUTO")
                            .operator(Operator.And)
                            .boost(0.15f)));
                });
                if (!matchingCategoryIds.isEmpty()) {
                    bool.should(m -> m.bool(category -> category.filter(f -> f.terms(t -> t
                            .field("categoryId")
                            .terms(values -> values.value(matchingCategoryIds))))));
                }
                bool.minimumShouldMatch("1");
            }
            bool.filter(f -> f.term(t -> t
                    .field("status")
                    .value(ProductStatus.PUBLISHED.name())));
            if (categoryIds != null) {
                if (categoryIds.isEmpty()) {
                    bool.must(m -> m.matchNone(matchNone -> matchNone));
                } else {
                    bool.filter(f -> f.terms(t -> t
                            .field("categoryId")
                            .terms(values -> values.value(categoryIds.stream()
                                    .map(id -> FieldValue.of(id.toString()))
                                    .toList()))));
                }
            }

            if (minPrice != null) {
                bool.filter(f -> f.range(r -> r.number(n -> n
                        .field("price")
                        .gte(minPrice.doubleValue()))));
            }

            if (maxPrice != null) {
                bool.filter(f -> f.range(r -> r.number(n -> n
                        .field("price")
                        .lte(maxPrice.doubleValue()))));
            }
            for (Map.Entry<String, List<JsonNode>> entry : attributeFilters.entrySet()) {

                List<Query> valueQueries = entry.getValue()
                        .stream()
                        .map(value -> Query.of(attributeQuery -> attributeQuery
                                .term(term -> term
                                        .field(attributeField(entry.getKey(), value))
                                        .value(toFieldValue(value))
                                )
                        ))
                        .toList();

                Query attributeQuery = Query.of(groupQuery -> groupQuery
                        .bool(attributeBool -> attributeBool
                                .should(valueQueries)
                                .minimumShouldMatch("1")
                        )
                );

                bool.filter(attributeQuery);
            }
            return bool;
        }));

        try {
            List<SortOptions> sorts = buildSort(pageable, hasSearchText);

            SearchResponse<ProductSearchDocument> response = client.search(s -> s
                            .index(indexName)
                            .from(Math.toIntExact(pageable.getOffset()))
                            .size(pageable.getPageSize())
                            .trackTotalHits(t -> t.enabled(true))
                            .sort(sorts)
                            .query(query),
                    ProductSearchDocument.class);

            List<ProductSearchDocument> content = response.hits().hits().stream()
                    .map(hit -> hit.source())
                    .filter(Objects::nonNull)
                    .toList();

            long total = response.hits().total() != null
                    ? response.hits().total().value()
                    : content.size();

            return new PageImpl<>(content, pageable, total);

        } catch (IOException | RuntimeException exception) {
            throw new ElasticsearchUnavailableException(exception);
        }
    }

    public Page<ProductSearchDocument> fallbackSearch(
            String text,
            List<UUID> categoryIds,
            BigDecimal minPrice,
            BigDecimal maxPrice,
            String attributes,
            Pageable pageable,
            Throwable t
    ) {
        log.warn("Elasticsearch is unavailable", t);
        throw new ElasticsearchUnavailableException(t);
    }

    public void delete(UUID productId) {
        try {
            client.delete(d -> d
                    .index(indexName)
                    .id(productId.toString())
            );
        } catch (IOException | RuntimeException exception) {
            throw new ElasticsearchUnavailableException(exception);
        }
    }

    public void index(Product product) {
        index(ProductSearchDocument.from(product));
    }

    public void index(ProductSearchDocument document) {
        try {
            ensureIndex();
            Map<String, Object> indexedDocument = objectMapper.convertValue(document,
                    new com.fasterxml.jackson.core.type.TypeReference<Map<String, Object>>() {
                    });
            searchQueryTranslator.translate(document.name())
                    .ifPresent(translation -> indexedDocument.put("translatedName", translation));
            searchQueryTranslator.translate(document.description())
                    .ifPresent(translation -> indexedDocument.put("translatedDescription", translation));
            client.index(i -> i.index(indexName)
                    .id(document.id().toString())
                    .document(indexedDocument));
        } catch (IOException | RuntimeException exception) {
            log.warn("Could not index product {} in Elasticsearch; SQL search alias remains available",
                    document.id(), exception);
            throw new ElasticsearchUnavailableException(
                    "Could not index product " + document.id(),
                    exception
            );
        }
    }

    private void ensureIndex() throws IOException {
        if (indexInitialized.get()) {
            return;
        }

        synchronized (this) {
            if (indexInitialized.get()) {
                return;
            }

            if (!client.indices().exists(e -> e.index(indexName)).value()) {
                CreateIndexRequest request = CreateIndexRequest.of(create -> create
                        .index(indexName)
                        .withJson(new StringReader(PRODUCT_INDEX_DEFINITION))
                );

                client.indices().create(request);

                log.info("Created Elasticsearch index: {}", indexName);
            } else {
                log.info("Elasticsearch index already exists: {}", indexName);
            }

            indexInitialized.set(true);
        }
    }

    private Map<String, List<JsonNode>> parseAttributes(String attributes) {
        if (attributes == null || attributes.isBlank()) {
            return Map.of();
        }

        try {
            JsonNode root = objectMapper.readTree(attributes);

            if (!root.isObject()) {
                throw new IllegalArgumentException(
                        "Attributes must be a JSON object"
                );
            }

            Map<String, List<JsonNode>> result = new LinkedHashMap<>();

            Iterator<Map.Entry<String, JsonNode>> fields = root.fields();

            while (fields.hasNext()) {
                Map.Entry<String, JsonNode> entry = fields.next();

                String name = entry.getKey();
                JsonNode value = entry.getValue();

                if (name.isBlank()) {
                    throw new IllegalArgumentException(
                            "Attribute name must not be blank"
                    );
                }

                if (value == null || value.isNull()) {
                    throw new IllegalArgumentException(
                            "Attribute value must not be null: " + name
                    );
                }

                List<JsonNode> values = new ArrayList<>();

                if (value.isArray()) {
                    value.forEach(values::add);
                } else {
                    values.add(value);
                }

                if (values.isEmpty()) {
                    throw new IllegalArgumentException(
                            "Attribute values must not be empty: " + name
                    );
                }

                for (JsonNode item : values) {
                    if (item == null || item.isNull() || !item.isValueNode()) {
                        throw new IllegalArgumentException(
                                "Attribute values must be non-null scalar values: " + name
                        );
                    }
                }

                result.put(name, values.stream().distinct().toList());
            }

            return result;

        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException(
                    "Invalid attributes JSON", e
            );
        }
    }

    private String attributeField(String name, JsonNode value) {
        return value.isTextual()
                ? "attributes." + name + ".keyword"
                : "attributes." + name;
    }

    public List<AttributeFilterResponse> getCategoryFilters(
            List<UUID> categoryIds,
            List<CategoryAttribute> attributes
    ) {
        if (attributes == null || attributes.isEmpty()) {
            return List.of();
        }

        if (categoryIds == null || categoryIds.isEmpty()) {
            return attributes.stream()
                    .map(attribute -> new AttributeFilterResponse(
                            attribute.name(),
                            attribute.type(),
                            attribute.options(),
                            isStringType(attribute.type()) ? List.of() : null,
                            null,
                            null
                    ))
                    .toList();
        }

        Map<String, String> aggregationNames = new HashMap<>();

        SearchResponse<Void> searchResponse;

        try {
            searchResponse = client.search(s -> {
                s.index(indexName)
                        .size(0)
                        .query(q -> q.bool(b -> b
                                .filter(f -> f.term(t -> t
                                        .field("status")
                                        .value(ProductStatus.PUBLISHED.name())
                                ))
                                .filter(f -> f.terms(t -> t
                                        .field("categoryId")
                                        .terms(v -> v.value(categoryIds.stream()
                                                .map(id -> FieldValue.of(id.toString()))
                                                .toList())
                                        )
                                ))
                        ));

                for (int i = 0; i < attributes.size(); i++) {
                    CategoryAttribute attribute = attributes.get(i);
                    String aggregationName = "attribute_" + i;

                    aggregationNames.put(attribute.name(), aggregationName);

                    switch (attribute.type()) {
                        case STRING, ENUM -> s.aggregations(
                                aggregationName,
                                a -> a.terms(t -> t
                                        .field("attributes." + attribute.name() + ".keyword")
                                        .size(1000)
                                )
                        );

                        case NUMBER, INTEGER -> {
                            String field = "attributes." + attribute.name();

                            s.aggregations(
                                    aggregationName + "_min",
                                    a -> a.min(m -> m.field(field))
                            );

                            s.aggregations(
                                    aggregationName + "_max",
                                    a -> a.max(m -> m.field(field))
                            );
                        }

                        case BOOLEAN -> {
                        }
                    }
                }

                return s;
            }, Void.class);

        } catch (IOException | RuntimeException exception) {
            throw new ElasticsearchUnavailableException(exception);
        }

        Map<String, Aggregate> aggregations = searchResponse.aggregations();


        return attributes.stream()
                .map(attribute -> {
                    String aggregationName = aggregationNames.get(attribute.name());

                    if (isStringType(attribute.type())) {
                        Aggregate aggregate = aggregations.get(aggregationName);

                        List<String> values = aggregate == null
                                ? List.of()
                                : aggregate.sterms().buckets().array().stream()
                                .map(bucket -> bucket.key().stringValue())
                                .toList();

                        return new AttributeFilterResponse(
                                attribute.name(),
                                attribute.type(),
                                attribute.options(),
                                values,
                                null,
                                null
                        );
                    }

                    if (attribute.type() == AttributeType.NUMBER
                            || attribute.type() == AttributeType.INTEGER) {

                        Aggregate minAggregate =
                                aggregations.get(aggregationName + "_min");
                        Aggregate maxAggregate =
                                aggregations.get(aggregationName + "_max");

                        double min = minAggregate == null
                                ? Double.NaN
                                : minAggregate.min().value();

                        double max = maxAggregate == null
                                ? Double.NaN
                                : maxAggregate.max().value();

                        return new AttributeFilterResponse(
                                attribute.name(),
                                attribute.type(),
                                attribute.options(),
                                null,
                                Double.isNaN(min) ? null : BigDecimal.valueOf(min),
                                Double.isNaN(max) ? null : BigDecimal.valueOf(max)
                        );
                    }

                    return new AttributeFilterResponse(
                            attribute.name(),
                            attribute.type(),
                            attribute.options(),
                            null,
                            null,
                            null
                    );
                })
                .toList();
    }

    private boolean isStringType(AttributeType type) {
        return type == AttributeType.STRING || type == AttributeType.ENUM;
    }

    private FieldValue toFieldValue(JsonNode value) {
        if (value.isTextual()) {
            return FieldValue.of(value.asText());
        }

        if (value.isBoolean()) {
            return FieldValue.of(value.asBoolean());
        }

        if (value.isIntegralNumber()) {
            return FieldValue.of(value.asLong());
        }

        if (value.isNumber()) {
            return FieldValue.of(value.asDouble());
        }

        throw new IllegalArgumentException("Unsupported attribute value");
    }

    private Query keyboardLayoutQuery(String text) {
        return Query.of(query -> query.bool(allWords -> {
            for (String word : text.strip().split("\\s+")) {
                allWords.must(clause -> clause.bool(alternatives -> {
                    alternatives.should(original -> original.multiMatch(match -> match
                            .query(word)
                            .fields("name^3", "description", "name.ru^2", "description.ru",
                                    "name.en^2", "description.en",
                                    "translatedName.en", "translatedDescription.en")));
                    KeyboardLayout.alternate(word).ifPresent(corrected -> {
                        alternatives.should(candidate -> candidate.multiMatch(match -> match
                                .query(corrected)
                                .fields("name^3", "name.substring^2", "description",
                                        "name.ru^2", "description.ru", "name.en^2", "description.en",
                                        "translatedName.en", "translatedDescription.en")
                                .boost(0.4f)));
                        alternatives.should(candidate -> candidate.multiMatch(match -> match
                                .query(corrected)
                                .fields("name^3", "description", "translatedName^2", "translatedDescription")
                                .fuzziness("AUTO")
                                .boost(0.1f)));
                    });
                    return alternatives.minimumShouldMatch("1");
                }));
            }
            return allWords.boost(0.4f);
        }));
    }

    private List<SortOptions> buildSort(Pageable pageable, boolean hasSearchText) {
        List<SortOptions> sorts = new ArrayList<>();

        if (pageable.getSort().isUnsorted()) {
            if (hasSearchText) {
                sorts.add(SortOptions.of(s -> s.score(score -> score.order(SortOrder.Desc))));
            }
            sorts.add(createSort("createdAt", SortOrder.Desc));
            return sorts;
        }

        pageable.getSort().forEach(order -> {
            String field = switch (order.getProperty()) {
                case "price" -> "price";
                case "createdAt" -> "createdAt";
                case "name" -> "name.keyword";
                default -> throw new IllegalArgumentException(
                        "Unsupported sort field: " + order.getProperty()
                );
            };

            sorts.add(createSort(
                    field,
                    order.isAscending() ? SortOrder.Asc : SortOrder.Desc
            ));
        });

        return sorts;
    }

    private SortOptions createSort(String field, SortOrder order) {
        return SortOptions.of(s -> s.field(f -> f
                .field(field)
                .order(order)));
    }
}
