package com.example.catalog.controller;

import com.example.catalog.dto.ProductResponse;
import com.example.catalog.dto.ProductImageContent;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.net.URI;
import com.example.catalog.dto.ProductDraftRequest;
import com.example.catalog.dto.ProductInventoryUpdateRequest;
import com.example.catalog.application.ProductFeatures;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.server.ResponseStatusException;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.PageRequest;

import java.math.BigDecimal;
import java.util.UUID;
import java.util.List;


@RestController
@RequestMapping("/api/products")
@RequiredArgsConstructor
@Tag(name = "Товары", description = "Публичный каталог товаров")
public class ProductController {

    private final ProductFeatures productService;

    @GetMapping
    @Operation(summary = "Список опубликованных товаров")
    public Page<ProductResponse> getProducts(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) UUID categoryId,
            @RequestParam(required = false) BigDecimal minPrice,
            @RequestParam(required = false) BigDecimal maxPrice,
            @RequestParam(required = false) String attributes,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String sort
    ) {
        if (page < 0) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Page must not be negative"
            );
        }

        if (size < 1 || size > 100) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Page size must be between 1 and 100"
            );
        }

        Sort sorting = Sort.unsorted();

        if (sort != null && !sort.isBlank()) {
            String normalizedSort = sort
                    .replace("[", "")
                    .replace("]", "")
                    .replace("\"", "")
                    .trim();

            String[] parts = normalizedSort.split(",");

            if (parts.length < 1 || parts.length > 2) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Invalid sort format. Expected: field,direction"
                );
            }

            String property = parts[0].trim();

            Sort.Direction direction;

            try {
                direction = parts.length == 2
                        ? Sort.Direction.fromString(parts[1].trim())
                        : Sort.Direction.ASC;
            } catch (IllegalArgumentException exception) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Invalid sort direction"
                );
            }

            if (!List.of("price", "createdAt", "name").contains(property)) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Unsupported sort field: " + property
                );
            }

            sorting = Sort.by(direction, property);
        }

        Pageable pageable = PageRequest.of(page, size, sorting);

        return productService.getProducts(
                q,
                categoryId,
                minPrice,
                maxPrice,
                attributes,
                pageable
        );
    }

    @GetMapping("/{productId}")
    @Operation(summary = "Получить карточку товара по ID")
    @SecurityRequirement(name = "bearerAuth")
    public ProductResponse getProductCard(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID productId) {
        boolean admin = jwt != null && isAdmin(jwt);
        UUID sellerId = (jwt != null && !admin) ? currentUserId(jwt) : null;

        return productService.getProductCard(productId, sellerId, admin);
    }

    @PostMapping("/drafts")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Создать черновик товара")
    @SecurityRequirement(name = "bearerAuth")
    public ProductResponse createDraft(
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody ProductDraftRequest request) {
        boolean admin = isAdmin(jwt);
        UUID sellerId = admin ? request.sellerId() : currentUserId(jwt);
        if (!admin && !sellerId.equals(request.sellerId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Seller can create products only for their own account");
        }
        ProductDraftRequest ownedRequest = new ProductDraftRequest(
                sellerId,
                request.categoryId(),
                request.name(),
                request.description(),
                request.price(),
                request.stock(),
                request.attributes());

        return productService.createDraft(ownedRequest);
    }

    @PutMapping("/{productId}/draft")
    @Operation(summary = "Изменить черновик товара")
    @SecurityRequirement(name = "bearerAuth")
    public ProductResponse updateDraft(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID productId,
            @Valid @RequestBody ProductDraftRequest request) {
        boolean admin = isAdmin(jwt);
        UUID sellerId = admin ? null : currentUserId(jwt);
        return productService.updateDraft(productId, sellerId, admin, request);
    }

    @PatchMapping("/{productId}/price-stock")
    @Operation(summary = "Изменить цену и остаток товара")
    @SecurityRequirement(name = "bearerAuth")
    public ProductResponse updatePriceAndStock(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID productId,
            @Valid @RequestBody ProductInventoryUpdateRequest request) {
        boolean admin = isAdmin(jwt);
        UUID sellerId = admin ? null : currentUserId(jwt);
        return productService.updatePriceAndStock(productId, sellerId, admin, request);
    }

    @PostMapping("/{productId}/submit-for-moderation")
    @Operation(summary = "Отправить черновик на модерацию")
    @SecurityRequirement(name = "bearerAuth")
    public ProductResponse submitForModeration(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID productId) {
        boolean admin = isAdmin(jwt);
        UUID sellerId = admin ? null : currentUserId(jwt);
        return productService.submitForModeration(productId, sellerId, admin);
    }

    @PostMapping("/{productId}/approve")
    @Operation(summary = "Одобрить товар")
    @SecurityRequirement(name = "bearerAuth")
    public ProductResponse approveProduct(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID productId) {
        boolean admin = isAdmin(jwt);
        if (!admin) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only admins can approve products");
        }
        return productService.approveProduct(productId);
    }

    @PostMapping("/{productId}/reject")
    @Operation(summary = "Отклонить товар")
    @SecurityRequirement(name = "bearerAuth")
    public ProductResponse rejectProduct(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID productId) {
        boolean admin = isAdmin(jwt);
        if (!admin) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only admins can reject products");
        }
        return productService.rejectProduct(productId);
    }

    @PostMapping("/{productId}/publish")
    @Operation(summary = "Опубликовать товар")
    @SecurityRequirement(name = "bearerAuth")
    public ProductResponse publishProduct(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID productId) {

        boolean admin = isAdmin(jwt);
        UUID sellerId = admin ? null : currentUserId(jwt);

        return productService.publishProduct(productId, sellerId, admin);
    }

    @PatchMapping("/{productId}/archive")
    @Operation(summary = "Отправить товар в архив")
    @SecurityRequirement(name = "bearerAuth")
    public ProductResponse archiveProduct(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID productId) {
        boolean admin = isAdmin(jwt);
        UUID sellerId = admin ? null : currentUserId(jwt);
        return productService.archiveProduct(productId, sellerId, admin);
    }

    @PatchMapping("/{productId}/unarchive")
    @Operation(summary = "Восстановить товар из архива")
    @SecurityRequirement(name = "bearerAuth")
    public ProductResponse unarchiveProduct(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID productId) {
        boolean admin = isAdmin(jwt);
        UUID sellerId = admin ? null : currentUserId(jwt);
        return productService.unarchiveProduct(productId, sellerId, admin);
    }

    @PatchMapping("/{productId}/hide")
    @Operation(summary = "Скрыть опубликованный товар")
    @SecurityRequirement(name = "bearerAuth")
    public ProductResponse hideProduct(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID productId) {
        boolean admin = isAdmin(jwt);
        UUID sellerId = admin ? null : currentUserId(jwt);
        return productService.hideProduct(productId, sellerId, admin);
    }

    @PatchMapping("/{productId}/unhide")
    @Operation(summary = "Вернуть скрытый товар в публикацию")
    @SecurityRequirement(name = "bearerAuth")
    public ProductResponse unhideProduct(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID productId) {
        boolean admin = isAdmin(jwt);
        UUID sellerId = admin ? null : currentUserId(jwt);
        return productService.unhideProduct(productId, sellerId, admin);
    }

    @DeleteMapping("/{productId}")
    @Operation(summary = "Удалить товар")
    @SecurityRequirement(name = "bearerAuth")
    public ProductResponse deleteProduct(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID productId) {
        boolean admin = isAdmin(jwt);
        UUID sellerId = admin ? null : currentUserId(jwt);
        return productService.deleteProduct(productId, sellerId, admin);
    }

    @PostMapping(
            value = "/{productId}/images",
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE
    )
    @Operation(summary = "Загрузить изображение товара")
    @SecurityRequirement(name = "bearerAuth")
    public ResponseEntity<Void> uploadProductImage(
            @PathVariable UUID productId,
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam("file") MultipartFile file
    ) throws IOException {
        boolean admin = isAdmin(jwt);
        UUID sellerId = admin ? null : currentUserId(jwt);

        UUID imageId = productService.uploadProductImage(productId, sellerId, admin, file);

        URI location = URI.create("/api/products/" + productId + "/images/" + imageId);
        return ResponseEntity.created(location).build();
    }

    @PutMapping(
            value = "/{productId}/images/{imageId}",
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE
    )
    @Operation(summary = "Заменить изображение товара")
    @SecurityRequirement(name = "bearerAuth")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void replaceProductImage(
            @PathVariable UUID productId,
            @PathVariable UUID imageId,
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam("file") MultipartFile file
    ) throws IOException {
        boolean admin = isAdmin(jwt);
        UUID sellerId = admin ? null : currentUserId(jwt);
        productService.replaceProductImage(productId, imageId, sellerId, admin, file);
    }

    @DeleteMapping("/{productId}/images/{imageId}")
    @Operation(summary = "Удалить изображение товара")
    @SecurityRequirement(name = "bearerAuth")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteProductImage(
            @PathVariable UUID productId,
            @PathVariable UUID imageId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        boolean admin = isAdmin(jwt);
        UUID sellerId = admin ? null : currentUserId(jwt);
        productService.deleteProductImage(productId, imageId, sellerId, admin);
    }

    @GetMapping("/{productId}/images/{imageId}")
    @Operation(summary = "Получить изображение по ID")
    public ResponseEntity<byte[]> getProductImage(
            @PathVariable UUID productId,
            @PathVariable UUID imageId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        boolean admin = jwt != null && isAdmin(jwt);
        UUID sellerId = jwt != null && !admin ? currentUserId(jwt) : null;

        ProductImageContent image =
                productService.getProductImage(productId, imageId, sellerId, admin);

        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(image.contentType()))
                .body(image.bytes());
    }

    @GetMapping("/health")
    public String health() {
        return "catalog-service is running";
    }

    private boolean isAdmin(Jwt jwt) {
        return jwt != null
                && jwt.getClaimAsStringList("roles") != null
                && jwt.getClaimAsStringList("roles").contains("ADMIN");
    }

    private UUID currentUserId(Jwt jwt) {
        String id = jwt.getClaimAsString("userId");
        if (id == null || id.isBlank()) {
            id = jwt.getSubject();
        }
        try {
            return UUID.fromString(id);
        } catch (IllegalArgumentException | NullPointerException exception) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "JWT must contain a UUID userId claim or UUID subject");
        }
    }
}
