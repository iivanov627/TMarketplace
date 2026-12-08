
package com.example.catalog.service;

import com.example.catalog.event.ProductSearchEvent;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@Slf4j
public class ProductSearchKafkaConsumer {

    private final ElasticsearchProductSearchService searchService;
    private final ObjectMapper objectMapper;

    @KafkaListener(
            topics = "product-search-events",
            groupId = "catalog-search-indexer"
    )
    public void consume(String message) {
        try {
            ProductSearchEvent event = objectMapper.readValue(
                    message,
                    ProductSearchEvent.class
            );

            switch (event.type()) {
                case INDEX -> {
                    searchService.index(event.document());
                    log.info("Product indexed: {}", event.productId());
                }
                case REMOVE -> {
                    searchService.delete(event.productId());
                    log.info("Product removed from index: {}", event.productId());
                }
            }
        } catch (Exception exception) {
            log.error("Failed to process product search event: {}", message, exception);
            throw new IllegalStateException(
                    "Failed to process product search event",
                    exception
            );
        }
    }
}
