package com.example.catalog.adapter.jpa;

import com.example.catalog.entity.ProductSearchAlias;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.math.BigDecimal;
import java.util.UUID;

interface ProductSearchAliasRepository extends JpaRepository<ProductSearchAlias, UUID> {

    void deleteByProductId(UUID productId);
}