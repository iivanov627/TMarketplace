
package com.example.catalog.adapter.jpa;

import com.example.catalog.entity.ProductSearchAlias;
import com.example.catalog.port.ProductSearchCatalog;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Query;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Component;
import org.hibernate.type.StandardBasicTypes;

import java.math.BigDecimal;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class ProductSearchCatalogJpaAdapter implements ProductSearchCatalog {

    private final ProductSearchAliasRepository repository;

    @PersistenceContext
    private EntityManager entityManager;

    private static final String FROM_WHERE = """
            FROM product_search_aliases p
            WHERE p.status = :status
              AND (
                  CAST(:categoryId AS uuid) IS NULL
                  OR p.category_id IN (
                      WITH RECURSIVE category_tree(id) AS (
                          SELECT id FROM categories WHERE id = CAST(:categoryId AS uuid)
                          UNION
                          SELECT child.id
                          FROM categories child
                          JOIN category_tree parent ON child.parent_id = parent.id
                      )
                      SELECT id FROM category_tree
                  )
              )
              AND (
                  CAST(:minPrice AS numeric) IS NULL
                  OR p.price >= :minPrice
              )
              AND (
                  CAST(:maxPrice AS numeric) IS NULL
                  OR p.price <= :maxPrice
              )
            
               AND (
                   CAST(:query AS text) IS NULL
                   OR LOWER(p.name) LIKE LOWER(CONCAT('%', CAST(:query AS text), '%'))
                   OR LOWER(p.description) LIKE LOWER(CONCAT('%', CAST(:query AS text), '%'))
                   OR (
                       char_length(CAST(:query AS text)) >= 4
                       AND (
                           word_similarity(CAST(:query AS text), p.name) >= 0.45
                           OR word_similarity(CAST(:query AS text), p.description) >= 0.45
                       )
                   )
                   OR p.category_id IN (
                       WITH RECURSIVE matching_categories(id) AS (
                           SELECT id FROM categories
                           WHERE strpos(lower(name), lower(CAST(:query AS text))) > 0
                           UNION
                           SELECT child.id
                           FROM categories child
                           JOIN matching_categories parent ON child.parent_id = parent.id
                       )
                       SELECT id FROM matching_categories
                   )
               )
              AND (
                  CAST(:attributes AS jsonb) = '{}'::jsonb
                  OR p.attributes @> CAST(:attributes AS jsonb)
              )
            """;


    public Page<ProductSearchAlias> searchProducts(
            String status,
            UUID categoryId,
            BigDecimal minPrice,
            BigDecimal maxPrice,
            String query,
            String attributes,
            Pageable pageable
    ) {
        String orderBy = buildOrderBy(pageable.getSort());

        Query dataQuery = entityManager.createNativeQuery(
                "SELECT p.* " + FROM_WHERE + orderBy,
                ProductSearchAlias.class
        );

        setParameters(
                dataQuery,
                status,
                categoryId,
                minPrice,
                maxPrice,
                query,
                attributes
        );

        dataQuery.setFirstResult((int) pageable.getOffset());
        dataQuery.setMaxResults(pageable.getPageSize());

        @SuppressWarnings("unchecked")

        var content = dataQuery.getResultList();

        Query countQuery = entityManager.createNativeQuery(
                "SELECT COUNT(*) " + FROM_WHERE
        );

        setParameters(
                countQuery,
                status,
                categoryId,
                minPrice,
                maxPrice,
                query,
                attributes
        );

        long total = ((Number) countQuery.getSingleResult()).longValue();

        return new PageImpl<>(content, pageable, total);
    }

    private String buildOrderBy(Sort sort) {
        if (sort.isUnsorted()) {
            return " ORDER BY p.created_at DESC";
        }

        Sort.Order order = sort.iterator().next();

        String column = switch (order.getProperty()) {
            case "createdAt" -> "p.created_at";
            case "price" -> "p.price";
            case "name" -> "p.name";
            default -> throw new IllegalArgumentException(
                    "Unsupported sort field: " + order.getProperty()
            );
        };

        String direction = order.isAscending() ? "ASC" : "DESC";

        return " ORDER BY " + column + " " + direction;
    }

    private void setParameters(
            Query query,
            String status,
            UUID categoryId,
            BigDecimal minPrice,
            BigDecimal maxPrice,
            String search,
            String attributes
    ) {
        org.hibernate.query.Query<?> hq =
                query.unwrap(org.hibernate.query.Query.class);

        hq.setParameter(
                "status",
                status,
                StandardBasicTypes.STRING
        );

        hq.setParameter(
                "categoryId",
                categoryId,
                StandardBasicTypes.UUID
        );

        hq.setParameter(
                "minPrice",
                minPrice,
                StandardBasicTypes.BIG_DECIMAL
        );

        hq.setParameter(
                "maxPrice",
                maxPrice,
                StandardBasicTypes.BIG_DECIMAL
        );

        hq.setParameter(
                "query",
                search,
                StandardBasicTypes.STRING
        );

        hq.setParameter(
                "attributes",
                attributes,
                StandardBasicTypes.STRING
        );
    }

    public ProductSearchAlias save(ProductSearchAlias alias) {
        return repository.save(alias);
    }

    public void deleteByProductId(UUID productId) {
        repository.deleteByProductId(productId);
    }
}
