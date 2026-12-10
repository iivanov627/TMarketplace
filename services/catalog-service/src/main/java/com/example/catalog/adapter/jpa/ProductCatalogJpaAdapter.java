package com.example.catalog.adapter.jpa;

import com.example.catalog.entity.Product;
import com.example.catalog.entity.ProductStatus;
import com.example.catalog.port.ProductCatalog;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.data.domain.PageRequest;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class ProductCatalogJpaAdapter implements ProductCatalog {
    private final ProductRepository repository;

    public Optional<Product> findById(UUID id) {
        return repository.findById(id);
    }

    public Optional<Product> findByIdAndSellerId(UUID id, UUID sellerId) {
        return repository.findByIdAndSellerId(id, sellerId);
    }

    public Product save(Product product) {
        return repository.save(product);
    }

    public List<Product> findAll() {
        return repository.findAll();
    }

    public List<Product> findAllByStatusAndArchivedAtBefore(ProductStatus status, LocalDateTime archivedAt) {
        return repository.findAllByStatusAndArchivedAtBefore(status, archivedAt);
    }

    public boolean existsByCategoryId(UUID categoryId) {
        return repository.existsByCategoryId(categoryId);
    }

    @Override
    public List<Product> findPublishedAfter(UUID lastId, int limit) {
        return repository.findPublishedAfter(
                ProductStatus.PUBLISHED,
                lastId,
                PageRequest.of(0, limit)
        );
    }

    public void delete(Product product) {
        repository.delete(product);
    }
}
