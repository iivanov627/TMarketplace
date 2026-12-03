package com.example.catalog.adapter.jpa;

import com.example.catalog.entity.ProductSearchAlias;
import com.example.catalog.entity.ProductStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

interface ProductSearchAliasRepository extends JpaRepository<ProductSearchAlias, UUID> {

    @Query("""
            select p from ProductSearchAlias p
            where p.status = :status
              and (:categoryId is null or p.categoryId = :categoryId)
              and (:minPrice is null or p.price >= :minPrice)
              and (:maxPrice is null or p.price <= :maxPrice)
            order by p.createdAt desc
            """)
    Page<ProductSearchAlias> searchWithoutText(
            @Param("status") ProductStatus status,
            @Param("categoryId") UUID categoryId,
            @Param("minPrice") BigDecimal minPrice,
            @Param("maxPrice") BigDecimal maxPrice,
            Pageable pageable);

    @Query("""
            select p from ProductSearchAlias p
            where p.status = :status
              and (:categoryId is null or p.categoryId = :categoryId)
              and (:minPrice is null or p.price >= :minPrice)
              and (:maxPrice is null or p.price <= :maxPrice)
              and (lower(p.name) like lower(concat('%', :query, '%'))
                   or lower(p.description) like lower(concat('%', :query, '%')))
            order by p.createdAt desc
            """)
    Page<ProductSearchAlias> searchWithText(
            @Param("status") ProductStatus status,
            @Param("categoryId") UUID categoryId,
            @Param("minPrice") BigDecimal minPrice,
            @Param("maxPrice") BigDecimal maxPrice,
            @Param("query") String query,
            Pageable pageable);

    @Query(
            value = """
        SELECT p.*
        FROM product_search_aliases p
        WHERE p.status = :status
          AND (
              :categoryId IS NULL
              OR p.category_id IN (
                  WITH RECURSIVE category_tree(id) AS (
                      SELECT id FROM categories WHERE id = :categoryId
                      UNION
                      SELECT child.id
                      FROM categories child
                      JOIN category_tree parent ON child.parent_id = parent.id
                  )
                  SELECT id FROM category_tree
              )
          )
          AND (:minPrice IS NULL OR p.price >= :minPrice)
          AND (:maxPrice IS NULL OR p.price <= :maxPrice)
          AND (
              :query IS NULL
              OR LOWER(p.name) LIKE LOWER(CONCAT('%', :query, '%'))
              OR LOWER(p.description) LIKE LOWER(CONCAT('%', :query, '%'))
          )
          AND (
              CAST(:attributes AS jsonb) = '{}'::jsonb
              OR p.attributes @> CAST(:attributes AS jsonb)
          )
        ORDER BY p.created_at DESC
        """,
            countQuery = """
        SELECT COUNT(*)
        FROM product_search_aliases p
        WHERE p.status = :status
          AND (
              :categoryId IS NULL
              OR p.category_id IN (
                  WITH RECURSIVE category_tree(id) AS (
                      SELECT id FROM categories WHERE id = :categoryId
                      UNION
                      SELECT child.id
                      FROM categories child
                      JOIN category_tree parent ON child.parent_id = parent.id
                  )
                  SELECT id FROM category_tree
              )
          )
          AND (:minPrice IS NULL OR p.price >= :minPrice)
          AND (:maxPrice IS NULL OR p.price <= :maxPrice)
          AND (
              :query IS NULL
              OR LOWER(p.name) LIKE LOWER(CONCAT('%', :query, '%'))
              OR LOWER(p.description) LIKE LOWER(CONCAT('%', :query, '%'))
          )
          AND (
              CAST(:attributes AS jsonb) = '{}'::jsonb
              OR p.attributes @> CAST(:attributes AS jsonb)
          )
        """,
            nativeQuery = true
    )
    Page<ProductSearchAlias> searchProducts(
            @Param("status") String status,
            @Param("categoryId") UUID categoryId,
            @Param("minPrice") BigDecimal minPrice,
            @Param("maxPrice") BigDecimal maxPrice,
            @Param("query") String query,
            @Param("attributes") String attributes,
            Pageable pageable
    );

    void deleteByProductId(UUID productId);

}
