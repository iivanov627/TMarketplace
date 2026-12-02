package com.example.catalog.dto;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.UUID;

public record CategoryResponse(
        UUID id,
        String name,
        UUID parentId,
        JsonNode attributes
) {
}