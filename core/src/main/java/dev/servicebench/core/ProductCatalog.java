package dev.servicebench.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * In-memory, deterministic product catalog.
 *
 * <p>The data set is generated from a fixed seed, so every service instance (REST, SOAP, gRPC)
 * holds byte-for-byte identical data. There is deliberately no database: the study isolates the
 * cost of the communication layer, and a database would add noise that is unrelated to it.
 */
public final class ProductCatalog {

    public static final int DEFAULT_SIZE = 10_000;
    public static final int MAX_PAGE_SIZE = 1_000;

    private static final long SEED = 42L;
    private static final long BASE_TIMESTAMP = 1_700_000_000_000L;

    private static final String[] CATEGORIES = {
        "electronics", "books", "home", "garden", "toys", "sports", "fashion", "grocery", "automotive", "office"
    };
    private static final String[] ADJECTIVES = {
        "Compact", "Wireless", "Premium", "Ergonomic", "Portable", "Classic", "Smart", "Durable", "Lightweight", "Modular"
    };
    private static final String[] NOUNS = {
        "Keyboard", "Lamp", "Backpack", "Blender", "Notebook", "Headphones", "Bottle", "Chair", "Monitor", "Charger"
    };
    private static final String[] TAGS = {
        "new", "bestseller", "eco", "limited", "sale", "imported", "handmade", "refurbished", "gift", "bundle"
    };
    private static final String[] WORDS = {
        "designed", "for", "everyday", "use", "with", "a", "focus", "on", "quality", "materials", "and", "long",
        "lasting", "performance", "in", "demanding", "environments", "tested", "by", "independent", "labs"
    };

    private final List<Product> products;

    public ProductCatalog() {
        this(DEFAULT_SIZE);
    }

    public ProductCatalog(int size) {
        Random random = new Random(SEED);
        List<Product> generated = new ArrayList<>(size);
        for (int i = 1; i <= size; i++) {
            generated.add(generate(i, random));
        }
        this.products = List.copyOf(generated);
    }

    public int size() {
        return products.size();
    }

    public Product get(long id) {
        if (id < 1 || id > products.size()) {
            throw new ProductNotFoundException(id);
        }
        return products.get((int) id - 1);
    }

    public ProductPage list(int offset, int limit) {
        int safeOffset = Math.clamp(offset, 0, products.size());
        int safeLimit = Math.clamp(limit, 1, MAX_PAGE_SIZE);
        int end = Math.min(products.size(), safeOffset + safeLimit);
        return new ProductPage(products.subList(safeOffset, end), products.size(), safeOffset, safeLimit);
    }

    private static Product generate(int id, Random random) {
        String category = CATEGORIES[random.nextInt(CATEGORIES.length)];
        String name = ADJECTIVES[random.nextInt(ADJECTIVES.length)] + " " + NOUNS[random.nextInt(NOUNS.length)] + " " + id;

        StringBuilder description = new StringBuilder(name).append(':');
        int words = 14 + random.nextInt(8);
        for (int w = 0; w < words; w++) {
            description.append(' ').append(WORDS[random.nextInt(WORDS.length)]);
        }

        int tagCount = 1 + random.nextInt(4);
        List<String> tags = new ArrayList<>(tagCount);
        for (int t = 0; t < tagCount; t++) {
            tags.add(TAGS[random.nextInt(TAGS.length)]);
        }

        double price = Math.round((5 + random.nextDouble() * 995) * 100) / 100.0;
        double rating = Math.round((1 + random.nextDouble() * 4) * 10) / 10.0;
        int stock = random.nextInt(500);

        return new Product(
                id,
                "SKU-%s-%06d".formatted(category.substring(0, 3).toUpperCase(), id),
                name,
                description.toString(),
                category,
                price,
                "EUR",
                stock,
                rating,
                stock > 0,
                List.copyOf(tags),
                BASE_TIMESTAMP + id * 60_000L);
    }
}
