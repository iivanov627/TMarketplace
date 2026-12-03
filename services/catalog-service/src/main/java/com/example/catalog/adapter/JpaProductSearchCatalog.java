package com.example.catalog.adapter;

import com.example.catalog.entity.ProductSearchAlias;
import com.example.catalog.port.ProductSearchCatalog;
import com.example.catalog.repository.ProductSearchAliasRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Component;
import java.math.BigDecimal;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class JpaProductSearchCatalog implements ProductSearchCatalog {
    private final ProductSearchAliasRepository repository;
    public Page<ProductSearchAlias> searchProducts(String status, UUID categoryId, BigDecimal minPrice,
            BigDecimal maxPrice, String query, String attributes, Pageable pageable) {
        return repository.searchProducts(status, categoryId, minPrice, maxPrice, query, attributes, pageable);
    }
    public ProductSearchAlias save(ProductSearchAlias alias) { return repository.save(alias); }
    public void deleteByProductId(UUID productId) { repository.deleteByProductId(productId); }
}
