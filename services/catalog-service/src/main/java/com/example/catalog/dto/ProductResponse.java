package com.example.catalog.dto;

import com.example.catalog.entity.ProductStatus;

import java.math.BigDecimal;
import java.util.UUID;
import java.util.List;
import com.fasterxml.jackson.databind.JsonNode;

public record ProductResponse(
        UUID id,
        UUID sellerId,
        UUID categoryId,
        String name,
        String description,
        BigDecimal price,
        Integer stock,
        ProductStatus status,
        JsonNode attributes,
        List<String> imageUrls
) {
}
