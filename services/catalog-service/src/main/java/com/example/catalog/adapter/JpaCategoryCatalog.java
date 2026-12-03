package com.example.catalog.adapter;

import com.example.catalog.entity.Category;
import com.example.catalog.port.CategoryCatalog;
import com.example.catalog.repository.CategoryRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class JpaCategoryCatalog implements CategoryCatalog {
    private final CategoryRepository repository;
    public Optional<Category> findById(UUID id) { return repository.findById(id); }
    public Category save(Category category) { return repository.save(category); }
    public void delete(Category category) { repository.delete(category); }
    public boolean existsByNameIgnoreCase(String name) { return repository.existsByNameIgnoreCase(name); }
    public boolean existsByNameIgnoreCaseAndIdNot(String name, UUID id) { return repository.existsByNameIgnoreCaseAndIdNot(name, id); }
    public boolean existsByParentId(UUID parentId) { return repository.existsByParentId(parentId); }
    public List<Category> findAllByOrderByNameAsc() { return repository.findAllByOrderByNameAsc(); }
    public List<Category> findAllByAttributeName(String name) { return repository.findAllByAttributeName(name); }
    public long count() { return repository.count(); }
}
