package com.example.catalog.adapter.jpa;

import com.example.catalog.entity.Category;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

interface CategoryRepository extends JpaRepository<Category, UUID> {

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

    @Query(value = """
            WITH RECURSIVE category_tree(id) AS (
                SELECT id FROM categories WHERE id = :categoryId
                UNION
                SELECT child.id
                FROM categories child
                JOIN category_tree parent ON child.parent_id = parent.id
            )
            SELECT id FROM category_tree
            """, nativeQuery = true)
    List<UUID> findCategoryAndDescendantIds(@Param("categoryId") UUID categoryId);

    @Query(value = """
            WITH RECURSIVE category_tree(id) AS (
                SELECT id FROM categories WHERE strpos(lower(name), lower(:text)) > 0
                UNION
                SELECT child.id
                FROM categories child
                JOIN category_tree parent ON child.parent_id = parent.id
            )
            SELECT id FROM category_tree
            """, nativeQuery = true)
    List<UUID> findCategoryAndDescendantIdsByName(@Param("text") String text);
}
