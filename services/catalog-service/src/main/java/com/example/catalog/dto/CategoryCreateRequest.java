package com.example.catalog.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.UUID;

public record CategoryCreateRequest(
        @NotBlank
        @Size(max = 100)
        String name,

        UUID parentId,

        List<@Valid CategoryAttribute> attributes
) {
}