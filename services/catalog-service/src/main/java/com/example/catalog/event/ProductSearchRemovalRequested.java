package com.example.catalog.event;

import java.util.UUID;

public record ProductSearchRemovalRequested(UUID productId) {}
