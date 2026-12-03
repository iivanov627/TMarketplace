package com.example.catalog.dto;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.List;
import java.util.UUID;

public record CategoryTreeResponse(
        UUID id,
        String name,
        UUID parentId,
        JsonNode attributes,
        List<CategoryTreeResponse> children
) {
}
