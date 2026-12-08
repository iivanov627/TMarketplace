package com.example.catalog.service;

import com.example.catalog.entity.Product;
import com.example.catalog.entity.ProductSearchDocument;
import com.example.catalog.event.ProductSearchEvent;
import com.example.catalog.port.ProductCatalog;
import com.example.catalog.port.ProductSearchEventPublisher;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

@Service
@RequiredArgsConstructor
@Slf4j
public class ProductSearchReindexService {

    private static final int BATCH_SIZE = 100;

    private final ProductCatalog productCatalog;
    private final ProductSearchEventPublisher eventPublisher;

    public int reindex() {
        UUID lastId = null;
        int totalSent = 0;

        log.info("Starting product search reindexing");

        while (true) {
            List<Product> products =
                    productCatalog.findPublishedAfter(lastId, BATCH_SIZE);

            if (products.isEmpty()) {
                break;
            }

            List<CompletableFuture<Void>> futures = new ArrayList<>();

            for (Product product : products) {
                ProductSearchDocument document =
                        ProductSearchDocument.from(product);

                ProductSearchEvent event = new ProductSearchEvent(
                        ProductSearchEvent.Type.INDEX,
                        product.getId(),
                        document
                );

                futures.add(
                        eventPublisher.publish(event).toCompletableFuture()
                );
            }

            CompletableFuture.allOf(
                    futures.toArray(new CompletableFuture[0])
            ).join();

            totalSent += products.size();

            lastId = products.get(products.size() - 1).getId();

            log.info(
                    "Reindex batch sent: {}, total sent: {}",
                    products.size(),
                    totalSent
            );
        }

        log.info(
                "Product search reindexing completed. Total events sent: {}",
                totalSent
        );

        return totalSent;
    }
}