package dev.servicebench.rest;

import dev.servicebench.core.OrderProcessor;
import dev.servicebench.core.ProductCatalog;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

@SpringBootApplication
public class RestServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(RestServiceApplication.class, args);
    }

    @Bean
    ProductCatalog productCatalog() {
        return new ProductCatalog();
    }

    @Bean
    OrderProcessor orderProcessor(ProductCatalog catalog) {
        return new OrderProcessor(catalog);
    }
}
