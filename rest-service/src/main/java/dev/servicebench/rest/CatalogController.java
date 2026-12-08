package dev.servicebench.rest;

import dev.servicebench.core.OrderConfirmation;
import dev.servicebench.core.OrderProcessor;
import dev.servicebench.core.OrderRequest;
import dev.servicebench.core.Product;
import dev.servicebench.core.ProductCatalog;
import dev.servicebench.core.ProductPage;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class CatalogController {

    private final ProductCatalog catalog;
    private final OrderProcessor orders;

    public CatalogController(ProductCatalog catalog, OrderProcessor orders) {
        this.catalog = catalog;
        this.orders = orders;
    }

    @GetMapping("/products/{id}")
    public Product getProduct(@PathVariable long id) {
        return catalog.get(id);
    }

    @GetMapping("/products")
    public ProductPage listProducts(
            @RequestParam(defaultValue = "0") int offset,
            @RequestParam(defaultValue = "20") int limit) {
        return catalog.list(offset, limit);
    }

    @PostMapping("/orders")
    @ResponseStatus(HttpStatus.CREATED)
    public OrderConfirmation createOrder(@RequestBody OrderRequest request) {
        return orders.place(request);
    }
}
