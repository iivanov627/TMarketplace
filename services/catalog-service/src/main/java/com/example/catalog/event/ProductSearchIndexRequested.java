package com.example.catalog.event;

import com.example.catalog.entity.ProductSearchAlias;
import com.example.catalog.entity.ProductSearchDocument;

public record ProductSearchIndexRequested(
        ProductSearchAlias alias,
        ProductSearchDocument document
) {}
