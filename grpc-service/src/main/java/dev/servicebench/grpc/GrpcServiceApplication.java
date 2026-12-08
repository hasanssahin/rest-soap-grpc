package dev.servicebench.grpc;

import dev.servicebench.core.OrderProcessor;
import dev.servicebench.core.ProductCatalog;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

@SpringBootApplication
public class GrpcServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(GrpcServiceApplication.class, args);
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
