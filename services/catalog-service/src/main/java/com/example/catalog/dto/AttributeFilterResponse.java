package com.example.catalog.dto;

import com.example.catalog.enums.AttributeType;

import java.math.BigDecimal;
import java.util.List;

public record AttributeFilterResponse(
        String name,
        AttributeType type,
        List<String> options,
        List<String> values,
        BigDecimal min,
        BigDecimal max
) {
}
