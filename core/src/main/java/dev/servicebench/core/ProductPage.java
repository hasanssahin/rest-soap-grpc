package dev.servicebench.core;

import java.util.List;

public record ProductPage(List<Product> items, int total, int offset, int limit) {
}
