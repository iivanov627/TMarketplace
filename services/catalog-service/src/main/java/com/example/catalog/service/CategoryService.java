package com.example.catalog.service;

import com.example.catalog.application.CategoryFeatures;
import com.example.catalog.dto.*;
import com.example.catalog.enums.AttributeType;
import com.example.catalog.entity.Category;
import com.example.catalog.port.CategoryCatalog;
import com.example.catalog.port.ProductCatalog;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
class CategoryService implements CategoryFeatures {

    private final CategoryCatalog categories;
    private final ProductCatalog products;
    private final ObjectMapper objectMapper;
    private final ElasticsearchProductSearchService elasticsearchSearch;

    @Transactional
    public CategoryResponse createCategory(CategoryCreateRequest request) {
        String name = normalizeName(request.name());

        if (categories.existsByNameIgnoreCase(name)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "Category with this name already exists"
            );
        }

        Category parent = request.parentId() == null
                ? null
                : getCategory(request.parentId());

        JsonNode attributes = toJson(request.attributes());

        Category category = Category.builder()
                .name(name)
                .parent(parent)
                .attributes(attributes)
                .build();

        return toResponse(categories.save(category));
    }

    @Transactional
    public CategoryResponse updateCategory(UUID categoryId, CategoryUpdateRequest request) {
        Category category = getCategory(categoryId);

        String name = normalizeName(request.name());

        if (categories.existsByNameIgnoreCaseAndIdNot(name, categoryId)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "Category with this name already exists"
            );
        }

        Category parent = request.parentId() == null
                ? null
                : getCategory(request.parentId());

        validateParent(category, parent);

        category.setName(name);
        category.setParent(parent);
        category.setAttributes(toJson(request.attributes()));

        return toResponse(categories.save(category));
    }

    @Transactional
    public void deleteCategory(UUID categoryId) {
        Category category = getCategory(categoryId);

        if (categories.existsByParentId(categoryId)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Cannot delete category with child categories"
            );
        }

        if (products.existsByCategoryId(categoryId)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Cannot delete category containing products"
            );
        }

        categories.delete(category);
    }

    @Transactional(readOnly = true)
    public List<CategoryResponse> getCategories() {
        return categories.findAllByOrderByNameAsc()
                .stream()
                .map(this::toResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public CategoryResponse getCategoryById(UUID categoryId) {
        return toResponse(getCategory(categoryId));
    }

    @Transactional(readOnly = true)
    public List<CategoryTreeResponse> getCategoryTree() {
        List<Category> categories = this.categories.findAllByOrderByNameAsc();

        Map<UUID, List<Category>> childrenByParent = categories.stream()
                .filter(category -> category.getParent() != null)
                .collect(Collectors.groupingBy(
                        category -> category.getParent().getId()
                ));

        return categories.stream()
                .filter(category -> category.getParent() == null)
                .map(category -> buildTree(category, childrenByParent))
                .toList();
    }

    private CategoryTreeResponse buildTree(
            Category category,
            Map<UUID, List<Category>> childrenByParent
    ) {
        List<CategoryTreeResponse> children = childrenByParent
                .getOrDefault(category.getId(), List.of())
                .stream()
                .map(child -> buildTree(child, childrenByParent))
                .toList();

        return new CategoryTreeResponse(
                category.getId(),
                category.getName(),
                category.getParent() == null ? null : category.getParent().getId(),
                category.getAttributes(),
                children
        );
    }

    @Transactional(readOnly = true)
    public List<CategoryResponse> getCategoriesByAttribute(String name) {
        if (name == null || name.isBlank()) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Attribute name must not be empty"
            );
        }

        return categories.findAllByAttributeName(name.trim())
                .stream()
                .map(this::toResponse)
                .toList();
    }


    @Transactional(readOnly = true)
    public CategoryFiltersResponse getCategoryFilters(UUID categoryId) {
        Category category = getCategory(categoryId);

        List<CategoryAttribute> attributes =
                category.getAttributes() == null
                        || category.getAttributes().isNull()
                        ? List.of()
                        : objectMapper.convertValue(
                        category.getAttributes(),
                        objectMapper.getTypeFactory()
                                .constructCollectionType(
                                        List.class,
                                        CategoryAttribute.class
                                )
                );

        List<UUID> categoryIds =
                categories.findCategoryAndDescendantIds(categoryId);

        List<AttributeFilterResponse> filters =
                elasticsearchSearch.getCategoryFilters(categoryIds, attributes);

        return new CategoryFiltersResponse(categoryId, filters);
    }

    private void validateParent(Category category, Category parent) {
        Category current = parent;

        while (current != null) {
            if (current.getId().equals(category.getId())) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Category cannot be moved into itself or its descendants"
                );
            }

            current = current.getParent();
        }
    }

    private Category getCategory(UUID categoryId) {
        return categories.findById(categoryId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Category not found"

                ));
    }

    private String normalizeName(String name) {
        return name == null ? null : name.trim();
    }

    private JsonNode toJson(List<CategoryAttribute> attributes) {
        return objectMapper.valueToTree(
                attributes == null ? List.of() : attributes
        );
    }

    private CategoryResponse toResponse(Category category) {
        return new CategoryResponse(
                category.getId(),
                category.getName(),
                category.getParent() == null ? null : category.getParent().getId(),
                category.getAttributes()
        );
    }

}
