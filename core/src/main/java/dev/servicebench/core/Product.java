package dev.servicebench.core;

import java.util.List;

public record Product(
        long id,
        String sku,
        String name,
        String description,
        String category,
        double price,
        String currency,
        int stock,
        double rating,
        boolean available,
        List<String> tags,
        long createdAt) {
}
