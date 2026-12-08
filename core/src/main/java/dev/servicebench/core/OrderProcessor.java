package dev.servicebench.core;

import java.util.concurrent.atomic.AtomicLong;

/**
 * Validates an order against the catalog and prices it. Orders are not persisted; the work done
 * here (validation, lookups, arithmetic) is identical for every protocol.
 */
public final class OrderProcessor {

    private final ProductCatalog catalog;
    private final AtomicLong sequence = new AtomicLong();

    public OrderProcessor(ProductCatalog catalog) {
        this.catalog = catalog;
    }

    public OrderConfirmation place(OrderRequest request) {
        if (request.items() == null || request.items().isEmpty()) {
            throw new InvalidOrderException("An order must contain at least one item");
        }
        if (request.shippingAddress() == null) {
            throw new InvalidOrderException("A shipping address is required");
        }

        double total = 0;
        for (OrderItem item : request.items()) {
            if (item.quantity() <= 0) {
                throw new InvalidOrderException("Quantity must be positive for product " + item.productId());
            }
            Product product;
            try {
                product = catalog.get(item.productId());
            } catch (ProductNotFoundException e) {
                throw new InvalidOrderException(e.getMessage());
            }
            total += product.price() * item.quantity();
        }

        return new OrderConfirmation(
                "ORD-" + sequence.incrementAndGet(),
                "CONFIRMED",
                request.items().size(),
                Math.round(total * 100) / 100.0,
                "EUR",
                System.currentTimeMillis());
    }
}
