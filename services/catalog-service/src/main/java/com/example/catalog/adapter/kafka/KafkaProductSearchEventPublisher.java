package com.example.catalog.adapter.kafka;

import com.example.catalog.event.ProductSearchEvent;
import com.example.catalog.port.ProductSearchEventPublisher;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.kafka.core.KafkaTemplate;

import java.util.concurrent.CompletionStage;

@Component
@RequiredArgsConstructor
@Slf4j
public class KafkaProductSearchEventPublisher implements ProductSearchEventPublisher {

    private static final String TOPIC = "product-search-events";
    private final KafkaTemplate<String, ProductSearchEvent> kafkaTemplate;

    @Override
    public CompletionStage<Void> publish(ProductSearchEvent event) {
        return kafkaTemplate.send(
                TOPIC,
                event.productId().toString(),
                event
        ).thenApply(result -> {
            log.info(
                    "Product search event sent: {}, productId={}",
                    event.type(),
                    event.productId()
            );
            return null;
        });
    }
}
