package com.example.catalog.application;

import com.example.catalog.dto.CategoryCreateRequest;
import com.example.catalog.dto.CategoryUpdateRequest;
import com.example.catalog.dto.CategoryResponse;
import com.example.catalog.dto.CategoryTreeResponse;
import com.example.catalog.dto.CategoryFiltersResponse;

import java.util.List;
import java.util.UUID;

public interface CategoryFeatures {
    CategoryResponse createCategory(CategoryCreateRequest request);

    CategoryResponse updateCategory(UUID categoryId, CategoryUpdateRequest request);

    void deleteCategory(UUID categoryId);

    List<CategoryResponse> getCategories();

    CategoryResponse getCategoryById(UUID categoryId);

    List<CategoryTreeResponse> getCategoryTree();

    List<CategoryResponse> getCategoriesByAttribute(String name);

    CategoryFiltersResponse getCategoryFilters(UUID categoryId);
}
