package com.example.catalog.controller;

import com.example.catalog.dto.CategoryCreateRequest;
import com.example.catalog.dto.CategoryUpdateRequest;
import com.example.catalog.dto.CategoryResponse;
import com.example.catalog.dto.CategoryTreeResponse;
import com.example.catalog.dto.CategoryFiltersResponse;
import com.example.catalog.application.CategoryFeatures;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/categories")
@RequiredArgsConstructor
@Tag(name = "Категории", description = "Управление категориями каталога")
public class CategoryController {

    private final CategoryFeatures categoryService;

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Создать категорию")
    @SecurityRequirement(name = "bearerAuth")
    public CategoryResponse createCategory(
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody CategoryCreateRequest request
    ) {
        checkAdmin(jwt);
        return categoryService.createCategory(request);
    }

    @PutMapping("/{categoryId}")
    @Operation(summary = "Изменить категорию")
    @SecurityRequirement(name = "bearerAuth")
    public CategoryResponse updateCategory(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID categoryId,
            @Valid @RequestBody CategoryUpdateRequest request
    ) {
        checkAdmin(jwt);
        return categoryService.updateCategory(categoryId, request);
    }

    @DeleteMapping("/{categoryId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Удалить категорию")
    @SecurityRequirement(name = "bearerAuth")
    public void deleteCategory(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID categoryId
    ) {
        checkAdmin(jwt);
        categoryService.deleteCategory(categoryId);
    }

    @GetMapping
    @Operation(summary = "Получить список категорий")
    public List<CategoryResponse> getCategories() {
        return categoryService.getCategories();
    }

    @GetMapping("/tree")
    @Operation(summary = "Получить дерево категорий")
    public List<CategoryTreeResponse> getCategoryTree() {
        return categoryService.getCategoryTree();
    }

    @GetMapping("/{categoryId}")
    @Operation(summary = "Получить категорию по ID")
    public CategoryResponse getCategoryById(
            @PathVariable UUID categoryId
    ) {
        return categoryService.getCategoryById(categoryId);
    }

    @GetMapping("/by-attribute")
    @Operation(summary = "Получить категорию по атрибуту")
    public List<CategoryResponse> getCategoriesByAttribute(
            @RequestParam String name
    ) {
        return categoryService.getCategoriesByAttribute(name);
    }

    @GetMapping("/{categoryId}/filters")
    @Operation(summary = "Получить доступные фильтры категории",
            description = "Возвращает характеристики и реальные значения опубликованных товаров")
    public CategoryFiltersResponse getCategoryFilters(
            @PathVariable UUID categoryId
    ) {
        return categoryService.getCategoryFilters(categoryId);
    }

    private void checkAdmin(Jwt jwt) {
        if (jwt == null
                || jwt.getClaimAsStringList("roles") == null
                || !jwt.getClaimAsStringList("roles").contains("ADMIN")) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Only admins can manage categories"
            );
        }
    }
}