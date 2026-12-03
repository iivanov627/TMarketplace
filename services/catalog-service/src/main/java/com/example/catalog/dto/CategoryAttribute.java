package com.example.catalog.dto;

import com.example.catalog.enums.AttributeType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.util.List;

public record CategoryAttribute(
        @NotBlank String name,
        @NotNull AttributeType type,
        boolean required,
        String unit,
        List<String> options
) {}