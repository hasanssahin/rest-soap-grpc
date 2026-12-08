package dev.servicebench.core;

import java.util.List;

public record OrderRequest(long customerId, List<OrderItem> items, Address shippingAddress, String note) {
}
