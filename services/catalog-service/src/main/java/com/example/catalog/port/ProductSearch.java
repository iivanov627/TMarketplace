package com.example.catalog.port;

import com.example.catalog.entity.ProductSearchDocument;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public interface ProductSearch {
    Page<ProductSearchDocument> searchPublished(
            String text,
            List<UUID> categoryIds,
            BigDecimal minPrice,
            BigDecimal maxPrice,
            String attributes,
            Pageable pageable
    );
}