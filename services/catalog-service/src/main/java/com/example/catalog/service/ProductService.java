package com.example.catalog.service;

import com.example.catalog.application.ProductFeatures;
import com.example.catalog.dto.ProductResponse;
import com.example.catalog.dto.ProductDraftRequest;
import com.example.catalog.dto.ProductInventoryUpdateRequest;
import com.example.catalog.entity.ProductSearchDocument;
import com.example.catalog.entity.Category;
import com.example.catalog.entity.Product;
import com.example.catalog.entity.ProductSearchAlias;
import com.example.catalog.entity.ProductStatus;
import com.example.catalog.port.CategoryCatalog;
import com.example.catalog.port.ProductCatalog;
import com.example.catalog.port.ProductSearchCatalog;
import com.example.catalog.exception.ElasticsearchUnavailableException;
import com.example.catalog.event.ProductSearchIndexRequested;
import com.example.catalog.event.ProductSearchRemovalRequested;
import org.springframework.context.ApplicationEventPublisher;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.time.LocalDateTime;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.Map;

@Service
@RequiredArgsConstructor
class ProductService implements ProductFeatures {

    private static final Logger log = LoggerFactory.getLogger(ProductService.class);

    private final ProductCatalog products;
    private final CategoryCatalog categories;
    private final ProductSearchCatalog searchAliases;
    private final ElasticsearchProductSearchService elasticsearchSearch;
    private final ObjectMapper objectMapper;
    private final ApplicationEventPublisher events;

    @Transactional(readOnly = true)
    public Page<ProductResponse> getProducts(
            String query,
            UUID categoryId,
            BigDecimal minPrice,
            BigDecimal maxPrice,
            String attributes,
            Pageable pageable
    ) {

        String normalizedAttributes = normalizeAttributes(attributes);

        if (minPrice != null && maxPrice != null
                && minPrice.compareTo(maxPrice) > 0) {
            throw new ResponseStatusException
                    (HttpStatus.BAD_REQUEST, "minPrice must be less than or equal to maxPrice"
                    );
        }

        String normalizedQuery = normalizeQuery(query);
        List<UUID> categoryIds = categoryId == null
                ? null
                : categories.findCategoryAndDescendantIds(categoryId);

        try {
            Page<ProductSearchDocument> results =
                    elasticsearchSearch.searchPublished(
                            normalizedQuery,
                            categoryIds,
                            minPrice,
                            maxPrice,
                            normalizedAttributes,
                            pageable
                    );
            return results.map(this::toResponse);
        } catch (ElasticsearchUnavailableException exception) {
            log.warn("Elasticsearch is unavailable; searching the SQL alias table instead");
        }

        Page<ProductSearchAlias> fallbackResults =
                searchAliases.searchProducts(
                        ProductStatus.PUBLISHED.name(),
                        categoryId,
                        minPrice,
                        maxPrice,
                        normalizedQuery,
                        normalizedAttributes,
                        pageable
                );
        return fallbackResults.map(this::toResponse);
    }

    @Transactional(readOnly = true)
    public ProductResponse getProductCard(UUID productId, UUID sellerId, boolean admin) {
        Product product = products.findById(productId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Product not found"));

        if (!admin && product.getStatus() != ProductStatus.PUBLISHED) {
            if (sellerId == null || !product.getSellerId().equals(sellerId)) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Product not found");
            }
        }

        return toResponse(product);
    }

    @Transactional
    public ProductResponse createDraft(ProductDraftRequest request) {
        Category category = getCategory(request.categoryId());
        Product product = Product.builder()
                .sellerId(request.sellerId()).category(category).name(request.name())
                .description(request.description()).price(request.price()).stock(request.stock())
                .status(ProductStatus.DRAFT)
                .attributes(objectMapper.valueToTree(
                        request.attributes() == null ? Map.of() : request.attributes()
                ))
                .build();

        return saveAndUpdateSearchAlias(product);
    }

    @Transactional
    public ProductResponse updateDraft(UUID productId, UUID sellerId, boolean admin, ProductDraftRequest request) {
        Product product = getProductForActor(productId, sellerId, admin);
        ensureDraftOrRejected(product);

        if (product.getStatus() == ProductStatus.REJECTED) {
            product.setStatus(ProductStatus.DRAFT);
        }

        if (!product.getSellerId().equals(request.sellerId())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "sellerId cannot be changed");
        }
        product.setCategory(getCategory(request.categoryId()));
        product.setName(request.name());
        product.setDescription(request.description());
        product.setPrice(request.price());
        product.setStock(request.stock());
        product.setAttributes(
                objectMapper.valueToTree(
                        request.attributes() == null ? Map.of() : request.attributes()
                )
        );
        return saveAndUpdateSearchAlias(product);
    }

    @Transactional
    public ProductResponse updatePriceAndStock(
            UUID productId,
            UUID sellerId,
            boolean admin,
            ProductInventoryUpdateRequest request
    ) {
        Product product = getProductForActor(productId, sellerId, admin);

        if (product.getStatus() != ProductStatus.DRAFT
                && product.getStatus() != ProductStatus.REJECTED
                && product.getStatus() != ProductStatus.HIDDEN
                && product.getStatus() != ProductStatus.PUBLISHED) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Price and stock cannot be changed for this product status"
            );
        }

        if (product.getStatus() == ProductStatus.REJECTED) {
            product.setStatus(ProductStatus.DRAFT);
        }

        product.setPrice(request.price());
        product.setStock(request.stock());

        return saveAndUpdateSearchAlias(product);
    }

    @Transactional
    public ProductResponse submitForModeration(UUID productId, UUID sellerId, boolean admin) {
        Product product = getProductForActor(productId, sellerId, admin);
        ensureDraftOrRejected(product);
        product.setStatus(ProductStatus.PENDING_MODERATION);
        return saveAndUpdateSearchAlias(product);
    }

    @Transactional
    public ProductResponse approveProduct(UUID producId) {
        Product product = products.findById(producId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Product not found"));

        if (product.getStatus() != ProductStatus.PENDING_MODERATION) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Only products pending moderation can be approved");
        }

        product.setStatus(ProductStatus.APPROVED);
        return saveAndUpdateSearchAlias(product);
    }

    @Transactional
    public ProductResponse publishProduct(UUID productId, UUID sellerId, boolean admin) {
        Product product = getProductForActor(productId, sellerId, admin);

        if (product.getStatus() != ProductStatus.APPROVED) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "Only approved products can be published"
            );
        }

        product.setStatus(ProductStatus.PUBLISHED);
        return saveAndUpdateSearchAlias(product);
    }

    @Transactional
    public ProductResponse rejectProduct(UUID productid) {
        Product product = products.findById(productid)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Product not found"));

        if (product.getStatus() != ProductStatus.PENDING_MODERATION) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Only products pending moderation can be rejected");
        }

        product.setStatus(ProductStatus.REJECTED);
        return saveAndUpdateSearchAlias(product);
    }

    @Transactional
    public ProductResponse hideProduct(UUID productId, UUID sellerId, boolean admin) {
        Product product = getProductForActor(productId, sellerId, admin);

        if (product.getStatus() != ProductStatus.PUBLISHED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Only published products can be hidden");
        }

        product.setStatus(ProductStatus.HIDDEN);
        return saveAndUpdateSearchAlias(product);
    }

    @Transactional
    public ProductResponse unhideProduct(UUID productId, UUID sellerId, boolean admin) {
        Product product = getProductForActor(productId, sellerId, admin);

        if (product.getStatus() != ProductStatus.HIDDEN) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Only hidden products can be unhidden");
        }

        product.setStatus(ProductStatus.PUBLISHED);
        return saveAndUpdateSearchAlias(product);
    }

    @Transactional
    public ProductResponse archiveProduct(UUID productId, UUID sellerId, boolean admin) {
        Product product = getProductForActor(productId, sellerId, admin);

        if (product.getStatus() != ProductStatus.PUBLISHED && product.getStatus() != ProductStatus.HIDDEN) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Only published or hidden products can be archived");
        }

        product.setStatus(ProductStatus.ARCHIVED);
        product.setArchivedAt(LocalDateTime.now());

        return saveAndUpdateSearchAlias(product);
    }

    @Transactional
    public ProductResponse unarchiveProduct(
            UUID productId,
            UUID sellerId,
            boolean admin
    ) {
        Product product = getProductForActor(productId, sellerId, admin);

        if (product.getStatus() != ProductStatus.ARCHIVED) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "Product is not archived");
        }

        product.setStatus(ProductStatus.DRAFT);
        product.setArchivedAt(null);

        return saveAndUpdateSearchAlias(product);
    }

    @Transactional
    public void deleteExpiredArchivedProduct(UUID productId) {
        Product product = products.findById(productId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Product not found"
                ));

        LocalDateTime expirationDate = LocalDateTime.now().minusDays(30);

        if (product.getStatus() != ProductStatus.ARCHIVED
                || product.getArchivedAt() == null
                || product.getArchivedAt().isAfter(expirationDate)) {
            return;
        }

        products.delete(product);
        events.publishEvent(new ProductSearchRemovalRequested(productId));

        log.info("Product permanently deleted after 30 days in archive: {}", productId);
    }

    @Transactional
    public ProductResponse deleteProduct(UUID productId, UUID sellerId, boolean admin) {
        Product product = getProductForActor(productId, sellerId, admin);

        if (product.getStatus() == ProductStatus.DELETED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Product is already deleted");
        }

        product.setStatus(ProductStatus.DELETED);
        return saveAndUpdateSearchAlias(product);
    }

    private ProductResponse saveAndUpdateSearchAlias(Product product) {
        product.attachPriceAndInventory();
        product = products.save(product);
        ProductResponse response = toResponse(product);
        events.publishEvent(new ProductSearchIndexRequested(
                ProductSearchAlias.from(product),
                ProductSearchDocument.from(product)
        ));
        return response;
    }

    private Category getCategory(UUID categoryId) {
        return categories.findById(categoryId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Category not found"));
    }

    private Product getSellerProduct(UUID productId, UUID sellerId) {
        return products.findByIdAndSellerId(productId, sellerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Product not found"));
    }

    private Product getProductForActor(UUID productId, UUID sellerId, boolean admin) {
        if (admin) {
            return products.findById(productId)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Product not found"));
        }
        return getSellerProduct(productId, sellerId);
    }

    private void ensureDraftOrRejected(Product product) {
        if (product.getStatus() != ProductStatus.DRAFT && product.getStatus() != ProductStatus.REJECTED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Only draft or rejected products can be edited");
        }
    }

    private ProductResponse toResponse(Product product) {
        return new ProductResponse(
                product.getId(),
                product.getSellerId(),
                product.getCategory().getId(),
                product.getName(),
                product.getDescription(),
                product.getPrice(),
                product.getStock(),
                product.getStatus(),
                product.getAttributes()
        );
    }

    private ProductResponse toResponse(ProductSearchAlias product) {
        return new ProductResponse(
                product.getProductId(),
                product.getSellerId(),
                product.getCategoryId(),
                product.getName(),
                product.getDescription(),
                product.getPrice(),
                product.getStock(),
                product.getStatus(),
                product.getAttributes()
        );
    }

    private ProductResponse toResponse(ProductSearchDocument product) {
        return new ProductResponse(
                product.id(),
                product.sellerId(),
                product.categoryId(),
                product.name(),
                product.description(),
                product.price(),
                product.stock(),
                product.status(),
                product.attributes()
        );
    }

    @EventListener(ApplicationReadyEvent.class)
    @Transactional(readOnly = true)
    public void reindexProductsOnStartup() {
        List<Product> allProducts = products.findAll();

        log.info("Starting Elasticsearch reindexing. Products found: {}", allProducts.size());

        allProducts.stream()
                .filter(product -> product.getStatus() == ProductStatus.PUBLISHED)
                .forEach(elasticsearchSearch::index);

        log.info("Elasticsearch reindexing completed");
    }

    private String normalizeQuery(String query) {
        return query == null || query.isBlank() ? null : query.trim();
    }

    private String normalizeAttributes(String attributes) {
        if (attributes == null || attributes.isBlank()) {
            return "{}";
        }

        try {
            var node = objectMapper.readTree(attributes);

            if (node == null || !node.isObject()) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Attributes must be a JSON object"
                );
            }

            return node.toString();
        } catch (com.fasterxml.jackson.core.JsonProcessingException exception) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Invalid attributes JSON"
            );
        }
    }
}
