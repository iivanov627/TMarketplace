package com.example.catalog.repository;

import com.example.catalog.entity.Category;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface CategoryRepository extends JpaRepository<Category, UUID> {

    boolean existsByNameIgnoreCase(String name);

    boolean existsByNameIgnoreCaseAndIdNot(String name, UUID id);

    boolean existsByParentId(UUID parent_id);

    List<Category> findAllByOrderByNameAsc();

    @Query(value = """
    SELECT *
    FROM categories c
    WHERE EXISTS (
        SELECT 1
        FROM jsonb_array_elements(c.attributes) attr
        WHERE LOWER(attr->>'name') = LOWER(:name)
    )
    ORDER BY c.name
    """, nativeQuery = true)
    List<Category> findAllByAttributeName(@Param("name") String name);
}