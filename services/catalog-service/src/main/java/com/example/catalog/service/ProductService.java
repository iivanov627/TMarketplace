package com.example.catalog.service;

import com.example.catalog.application.ProductFeatures;
import com.example.catalog.adapter.storage.S3ProductImageStorage;
import com.example.catalog.dto.ProductImageContent;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.multipart.MultipartFile;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.util.ArrayList;
import java.util.HashMap;

import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Locale;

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
import com.example.catalog.port.ProductSearch;
import com.example.catalog.port.ProductSearchCatalog;
import com.example.catalog.exception.ElasticsearchUnavailableException;
import com.example.catalog.event.ProductSearchEvent;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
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
    private final ProductSearch elasticsearchSearch;
    private final ObjectMapper objectMapper;
    private final OutboxEventService outboxEventService;
    private final S3ProductImageStorage imageStorage;
    private final JdbcTemplate jdbc;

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
            var imageUrls = findImageUrls(results.stream().map(ProductSearchDocument::id).toList());
            return results.map(product -> toResponse(product, imageUrls.getOrDefault(product.id(), List.of())));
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
        var imageUrls = findImageUrls(fallbackResults.stream().map(ProductSearchAlias::getProductId).toList());
        return fallbackResults.map(product -> toResponse(
                product, imageUrls.getOrDefault(product.getProductId(), List.of())
        ));
    }

    @Transactional(readOnly = true)
    public ProductResponse getProductCard(UUID productId, UUID sellerId, boolean admin) {
        return toResponse(getVisibleProduct(productId, sellerId, admin));
    }

    private Product getVisibleProduct(UUID productId, UUID sellerId, boolean admin) {
        Product product = products.findById(productId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Product not found"));

        if (!admin && product.getStatus() != ProductStatus.PUBLISHED) {
            if (sellerId == null || !product.getSellerId().equals(sellerId)) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Product not found");
            }
        }

        return product;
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
        searchAliases.deleteByProductId(productId);

        outboxEventService.save(
                new ProductSearchEvent(
                        ProductSearchEvent.Type.REMOVE,
                        productId,
                        null
                )
        );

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

        searchAliases.save(ProductSearchAlias.from(product));

        ProductSearchEvent.Type eventType =
                product.getStatus() == ProductStatus.PUBLISHED
                        ? ProductSearchEvent.Type.INDEX
                        : ProductSearchEvent.Type.REMOVE;

        ProductSearchEvent event = new ProductSearchEvent(
                eventType,
                product.getId(),
                eventType == ProductSearchEvent.Type.INDEX
                        ? ProductSearchDocument.from(product)
                        : null
        );

        outboxEventService.save(event);

        return toResponse(product);
    }

    @Override
    public UUID uploadProductImage(
            UUID productId, UUID sellerId, boolean admin, MultipartFile file
    ) throws IOException {
        getProductForActor(productId, sellerId, admin);

        UUID imageId = UUID.randomUUID();
        String objectKey = "products/" + productId + "/" + imageId;
        uploadImageObject(objectKey, file);

        try {
            jdbc.update("""
                    INSERT INTO product_images (id, product_id, object_key)
                    VALUES (?, ?, ?)
                    """, imageId, productId, objectKey);
        } catch (RuntimeException exception) {
            discardImageObject(objectKey);
            throw exception;
        }

        return imageId;
    }

    @Override
    public void replaceProductImage(
            UUID productId, UUID imageId, UUID sellerId, boolean admin, MultipartFile file
    ) throws IOException {
        getProductForActor(productId, sellerId, admin);
        String previousKey = findImageObjectKey(productId, imageId);
        String replacementKey = "products/" + productId + "/" + UUID.randomUUID();
        uploadImageObject(replacementKey, file);

        try {
            int queued = jdbc.update("""
                    WITH replaced AS (
                        UPDATE product_images SET object_key = ?
                        WHERE product_id = ? AND id = ? AND object_key = ?
                        RETURNING id
                    )
                    INSERT INTO product_image_deletions (object_key)
                    SELECT ? FROM replaced
                    """, replacementKey, productId, imageId, previousKey, previousKey);

            if (queued == 0) {
                throw new ResponseStatusException(
                        HttpStatus.CONFLICT, "Product image changed during replacement"
                );
            }
        } catch (RuntimeException exception) {
            discardImageObject(replacementKey);
            throw exception;
        }
    }

    private void uploadImageObject(String objectKey, MultipartFile file) throws IOException {
        if (file.isEmpty() || file.getSize() > 5L * 1024 * 1024) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "Expected an image up to 5 MB"
            );
        }

        byte[] bytes = file.getBytes();
        String contentType = detectImageContentType(bytes);
        try {
            imageStorage.upload(objectKey, contentType, bytes);
        } catch (SdkException exception) {
            throw imageStorageUnavailable(exception);
        }
    }

    private void discardImageObject(String objectKey) {
        try {
            jdbc.update("""
                    INSERT INTO product_image_deletions (object_key)
                    SELECT ? WHERE NOT EXISTS (SELECT 1 FROM product_images WHERE object_key = ?)
                    ON CONFLICT DO NOTHING
                    """, objectKey, objectKey);
        } catch (RuntimeException exception) {
            log.warn("Could not queue cleanup for image {}", objectKey, exception);
        }
    }

    @Override
    public ProductImageContent getProductImage(
            UUID productId, UUID imageId, UUID sellerId, boolean admin
    ) {
        getVisibleProduct(productId, sellerId, admin);

        String objectKey = findImageObjectKey(productId, imageId);
        try {
            var object = imageStorage.read(objectKey);
            return new ProductImageContent(object.response().contentType(), object.asByteArray());
        } catch (NoSuchKeyException exception) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Product image not found");
        } catch (SdkException exception) {
            throw imageStorageUnavailable(exception);
        }
    }

    @Override
    public void deleteProductImage(UUID productId, UUID imageId, UUID sellerId, boolean admin) {
        getProductForActor(productId, sellerId, admin);

        int deleted = jdbc.update("""
                DELETE FROM product_images WHERE product_id = ? AND id = ?
                """, productId, imageId);
        if (deleted == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Product image not found");
        }
    }

    private String findImageObjectKey(UUID productId, UUID imageId) {
        return jdbc.query("""
                        SELECT object_key FROM product_images WHERE product_id = ? AND id = ?
                        """, (rs, row) -> rs.getString("object_key"), productId, imageId)
                .stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Product image not found"
                ));
    }

    private ResponseStatusException imageStorageUnavailable(SdkException exception) {
        log.warn("S3 product image operation failed", exception);
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Image storage is unavailable");
    }

    private String detectImageContentType(byte[] bytes) {
        try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) {
                throw new ResponseStatusException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Expected PNG or JPEG");
            }

            var reader = readers.next();
            try {
                String type = switch (reader.getFormatName().toLowerCase(Locale.ROOT)) {
                    case "png" -> "image/png";
                    case "jpeg" -> "image/jpeg";
                    default -> throw new ResponseStatusException(
                            HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Expected PNG or JPEG"
                    );
                };
                reader.setInput(input);
                if ((long) reader.getWidth(0) * reader.getHeight(0) > 16_000_000) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Image exceeds 16 megapixels");
                }
                reader.read(0).flush();
                return type;
            } finally {
                reader.dispose();
            }
        } catch (IOException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid image", exception);
        }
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
                product.getAttributes(),
                findImageUrls(List.of(product.getId())).getOrDefault(product.getId(), List.of())
        );
    }

    private Map<UUID, List<String>> findImageUrls(List<UUID> productIds) {
        if (productIds.isEmpty()) {
            return Map.of();
        }

        Map<UUID, List<String>> urls = new HashMap<>();
        new NamedParameterJdbcTemplate(jdbc).query("""
                SELECT product_id, id FROM product_images
                WHERE product_id IN (:ids)
                ORDER BY created_at, id
                """, Map.of("ids", productIds), rs -> {
            UUID productId = rs.getObject("product_id", UUID.class);
            urls.computeIfAbsent(productId, id -> new ArrayList<>())
                    .add("/api/products/" + productId + "/images/" + rs.getObject("id"));
        });
        return urls;
    }

    private ProductResponse toResponse(ProductSearchAlias product, List<String> imageUrls) {
        return new ProductResponse(
                product.getProductId(),
                product.getSellerId(),
                product.getCategoryId(),
                product.getName(),
                product.getDescription(),
                product.getPrice(),
                product.getStock(),
                product.getStatus(),
                product.getAttributes(),
                imageUrls
        );
    }

    private ProductResponse toResponse(ProductSearchDocument product, List<String> imageUrls) {
        return new ProductResponse(
                product.id(),
                product.sellerId(),
                product.categoryId(),
                product.name(),
                product.description(),
                product.price(),
                product.stock(),
                product.status(),
                product.attributes(),
                imageUrls
        );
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
