package com.example.catalog.service;

import com.example.catalog.event.ProductSearchIndexRequested;
import com.example.catalog.event.ProductSearchRemovalRequested;
import com.example.catalog.port.ProductSearchCatalog;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
@RequiredArgsConstructor
@Slf4j
public class ProductSearchIndexingListener {

    private final ProductSearchCatalog searchCatalog;
    private final ElasticsearchProductSearchService elasticsearchSearch;

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void index(ProductSearchIndexRequested event) {
        try {
            searchCatalog.save(event.alias());
        } catch (RuntimeException exception) {
            log.error("Could not update SQL search alias for product {}",
                    event.alias().getProductId(), exception);
        }
        elasticsearchSearch.index(event.document());
    }

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void remove(ProductSearchRemovalRequested event) {
        try {
            searchCatalog.deleteByProductId(event.productId());
        } catch (RuntimeException exception) {
            log.error("Could not delete SQL search alias for product {}", event.productId(), exception);
        }
        try {
            elasticsearchSearch.delete(event.productId());
        } catch (RuntimeException exception) {
            log.error("Could not delete Elasticsearch document for product {}", event.productId(), exception);
        }
    }
}
