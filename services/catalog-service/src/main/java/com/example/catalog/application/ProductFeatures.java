package com.example.catalog.application;

import com.example.catalog.dto.ProductDraftRequest;
import com.example.catalog.dto.ProductInventoryUpdateRequest;
import com.example.catalog.dto.ProductResponse;
import com.example.catalog.dto.ProductImageContent;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.math.BigDecimal;
import java.util.UUID;

public interface ProductFeatures {
    Page<ProductResponse> getProducts(String query, UUID categoryId, BigDecimal minPrice,
                                      BigDecimal maxPrice, String attributes, Pageable pageable);

    ProductResponse getProductCard(UUID productId, UUID sellerId, boolean admin);

    UUID uploadProductImage(UUID productId, UUID sellerId, boolean admin, MultipartFile file)
            throws IOException;

    void replaceProductImage(UUID productId, UUID imageId, UUID sellerId, boolean admin, MultipartFile file)
            throws IOException;

    ProductImageContent getProductImage(UUID productId, UUID imageId, UUID sellerId, boolean admin);

    void deleteProductImage(UUID productId, UUID imageId, UUID sellerId, boolean admin);

    ProductResponse createDraft(ProductDraftRequest request);

    ProductResponse updateDraft(UUID productId, UUID sellerId, boolean admin, ProductDraftRequest request);

    ProductResponse updatePriceAndStock(UUID productId, UUID sellerId, boolean admin,
                                        ProductInventoryUpdateRequest request);

    ProductResponse submitForModeration(UUID productId, UUID sellerId, boolean admin);

    ProductResponse approveProduct(UUID productId);

    ProductResponse rejectProduct(UUID productId);

    ProductResponse publishProduct(UUID productId, UUID sellerId, boolean admin);

    ProductResponse archiveProduct(UUID productId, UUID sellerId, boolean admin);

    ProductResponse unarchiveProduct(UUID productId, UUID sellerId, boolean admin);

    ProductResponse hideProduct(UUID productId, UUID sellerId, boolean admin);

    ProductResponse unhideProduct(UUID productId, UUID sellerId, boolean admin);

    ProductResponse deleteProduct(UUID productId, UUID sellerId, boolean admin);

    void deleteExpiredArchivedProduct(UUID productId);
}
