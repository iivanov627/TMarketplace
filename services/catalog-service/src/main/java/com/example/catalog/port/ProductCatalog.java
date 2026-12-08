package com.example.catalog.port;

import com.example.catalog.entity.Product;
import com.example.catalog.entity.ProductStatus;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ProductCatalog {
    Optional<Product> findById(UUID id);
    Optional<Product> findByIdAndSellerId(UUID id, UUID sellerId);
    Product save(Product product);
    List<Product> findAll();
    List<Product> findPublishedAfter(UUID lastId, int limit);
    List<Product> findAllByStatusAndArchivedAtBefore(ProductStatus status, LocalDateTime archivedAt);
    boolean existsByCategoryId(UUID categoryId);
    void delete(Product product);
}
