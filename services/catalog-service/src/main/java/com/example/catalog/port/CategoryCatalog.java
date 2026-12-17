package com.example.catalog.port;

import com.example.catalog.entity.Category;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CategoryCatalog {
    Optional<Category> findById(UUID id);
    Category save(Category category);
    void delete(Category category);
    boolean existsByNameIgnoreCase(String name);
    boolean existsByNameIgnoreCaseAndIdNot(String name, UUID id);
    boolean existsByParentId(UUID parentId);
    List<Category> findAllByOrderByNameAsc();
    List<Category> findAllByAttributeName(String name);
    List<UUID> findCategoryAndDescendantIds(UUID categoryId);
    List<UUID> findCategoryAndDescendantIdsByName(String text);
    long count();
}
