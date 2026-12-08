package dev.servicebench.core;

public record OrderConfirmation(
        String orderId,
        String status,
        int itemCount,
        double totalAmount,
        String currency,
        long createdAt) {
}
