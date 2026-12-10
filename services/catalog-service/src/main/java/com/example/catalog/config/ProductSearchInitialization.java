package com.example.catalog.config;

import com.example.catalog.service.ProductSearchReindexService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@Slf4j
public class ProductSearchInitialization {

    private final ProductSearchReindexService reindexService;

    @EventListener(ApplicationReadyEvent.class)
    public void initialize() {
        log.info("Starting initial product search reindex");

        int total = reindexService.reindex();

        log.info("Initial product search reindex completed: {} products", total);
    }
}
