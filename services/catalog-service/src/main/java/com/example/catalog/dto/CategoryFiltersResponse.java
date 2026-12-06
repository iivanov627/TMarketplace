package com.example.catalog.dto;

import java.util.List;
import java.util.UUID;

public record CategoryFiltersResponse(
        UUID categoryId,
        List<AttributeFilterResponse> filters
) {
}
