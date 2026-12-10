package com.example.catalog.port;

import com.example.catalog.event.ProductSearchEvent;
import java.util.concurrent.CompletionStage;

public interface ProductSearchEventPublisher {

    CompletionStage<Void> publish(ProductSearchEvent event);
}