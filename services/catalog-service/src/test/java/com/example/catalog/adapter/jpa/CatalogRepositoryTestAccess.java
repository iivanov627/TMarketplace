package com.example.catalog.adapter.jpa;

import com.example.catalog.entity.Category;
import com.example.catalog.entity.Product;
import com.example.catalog.entity.ProductSearchAlias;
import org.springframework.stereotype.Component;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Component
public class CatalogRepositoryTestAccess {
    private final ProductRepository products;
    private final CategoryRepository categories;
    private final ProductSearchAliasRepository searchAliases;

    public CatalogRepositoryTestAccess(ProductRepository products,
            CategoryRepository categories, ProductSearchAliasRepository searchAliases) {
        this.products = products;
        this.categories = categories;
        this.searchAliases = searchAliases;
    }

    public void clear() {
        searchAliases.deleteAll();
        products.deleteAll();
        categories.deleteAll();
    }

    public Category save(Category category) { return categories.save(category); }
    public Product save(Product product) { return products.save(product); }
    public ProductSearchAlias save(ProductSearchAlias alias) { return searchAliases.save(alias); }
    public List<Category> categories() { return categories.findAll(); }
    public Optional<ProductSearchAlias> findAlias(UUID id) { return searchAliases.findById(id); }
}
