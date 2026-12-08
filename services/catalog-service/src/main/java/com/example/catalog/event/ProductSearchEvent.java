package com.example.catalog.event;

import com.example.catalog.entity.ProductSearchDocument;

import java.util.UUID;

public record ProductSearchEvent(
        Type type,
        UUID productId,
        ProductSearchDocument document
) {
    public enum Type {
        INDEX,
        REMOVE
    }
}