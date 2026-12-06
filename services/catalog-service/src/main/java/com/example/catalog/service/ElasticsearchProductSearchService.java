package com.example.catalog.service;

import com.example.catalog.entity.ProductSearchDocument;
import com.example.catalog.exception.ElasticsearchUnavailableException;
import com.example.catalog.entity.Product;
import com.example.catalog.entity.ProductStatus;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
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
import java.util.Map;

@Service
public class ElasticsearchProductSearchService {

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
                          "dynamic_templates": [
                            {
                              "attributes_strings": {
                                "path_match": "attributes.*",
                                "match_mapping_type": "string",
                                "mapping": {
                                  "type": "text",
                                  "fields": {
                                    "keyword": {
                                      "type": "keyword",
                                      "ignore_above": 256
                                    }
                                  }
                                }
                              }
                            }
                          ],
                          "properties": {
                            "id": { "type": "keyword" },
                            "sellerId": { "type": "keyword" },
                            "categoryId": { "type": "keyword" },
                            "name": {
                              "type": "text",
                              "fields": {
                                "keyword": {
                                  "type": "keyword",
                                  "ignore_above": 256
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
    private final String indexName;

    private final AtomicBoolean indexInitialized = new AtomicBoolean(false);

    public ElasticsearchProductSearchService(
            ElasticsearchClient client,
            ObjectMapper objectMapper,
            @Value("${catalog.search.index:products_substring_v1}") String indexName) {
        this.client = client;
        this.objectMapper = objectMapper;
        this.indexName = indexName;
    }

    @PostConstruct
    public void init() {
        try {
            ensureIndex();
        } catch (Exception e) {
            log.warn("Failed to initialize Elasticsearch index on startup: {}", e.getMessage());
        }
    }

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
        Query query = Query.of(q -> q.bool(bool -> {
            if (text == null || text.isBlank()) {
                bool.must(m -> m.matchAll(matchAll -> matchAll));
            } else {
                bool.must(m -> m.multiMatch(mm -> mm
                        .query(text)
                        .fields("name^3", "name.substring^3",
                                "description", "description.substring")));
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
            List<SortOptions> sorts = buildSort(pageable);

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
            client.index(i -> i.index(indexName)
                    .id(document.id().toString())
                    .document(document));
        } catch (IOException | RuntimeException exception) {
            log.warn("Could not index product {} in Elasticsearch; SQL search alias remains available",
                    document.id(), exception);
        }
    }

    private void ensureIndex() throws IOException {
        if (indexInitialized.get()) {
            return;
        }

        synchronized (this) {
            if (indexInitialized.get()) return;

            if (!client.indices().exists(e -> e.index(indexName)).value()) {
                CreateIndexRequest request = CreateIndexRequest.of(create -> create
                        .index(indexName)
                        .withJson(new StringReader(PRODUCT_INDEX_DEFINITION)));
                client.indices().create(request);
                log.info("Created Elasticsearch index with substring analyzer: {}", indexName);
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

    private List<SortOptions> buildSort(Pageable pageable) {
        List<SortOptions> sorts = new ArrayList<>();

        if (pageable.getSort().isUnsorted()) {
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
