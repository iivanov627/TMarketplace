package com.example.catalog.port;

import com.example.catalog.entity.ProductSearchAlias;
import com.example.catalog.entity.ProductStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import java.math.BigDecimal;
import java.util.UUID;

public interface ProductSearchCatalog {
    Page<ProductSearchAlias> searchProducts(String status, UUID categoryId, BigDecimal minPrice,
            BigDecimal maxPrice, String query, String attributes, Pageable pageable);
    ProductSearchAlias save(ProductSearchAlias alias);
    void deleteByProductId(UUID productId);
}
