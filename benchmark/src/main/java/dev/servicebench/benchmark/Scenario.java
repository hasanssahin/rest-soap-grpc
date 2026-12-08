package dev.servicebench.benchmark;

import dev.servicebench.benchmark.client.ProtocolClient;
import dev.servicebench.benchmark.client.ProtocolClient.PayloadSize;
import dev.servicebench.core.Address;
import dev.servicebench.core.OrderItem;
import dev.servicebench.core.OrderRequest;
import dev.servicebench.core.ProductCatalog;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.ThreadLocalRandom;

/** The four workloads every protocol is measured with. */
public enum Scenario {

    /** Small request, small response: a single product by id. */
    GET_PRODUCT("get-product") {
        @Override
        Object run(ProtocolClient client) {
            return client.getProduct(1 + ThreadLocalRandom.current().nextInt(ProductCatalog.DEFAULT_SIZE));
        }

        @Override
        PayloadSize size(ProtocolClient client) {
            return client.getProductSize(42);
        }
    },

    /** Small request, medium response: a page of 100 products. */
    LIST_100("list-100") {
        @Override
        Object run(ProtocolClient client) {
            return client.listProducts(randomOffset(100), 100);
        }

        @Override
        PayloadSize size(ProtocolClient client) {
            return client.listProductsSize(0, 100);
        }
    },

    /** Small request, large response: a page of 1000 products. */
    LIST_1000("list-1000") {
        @Override
        Object run(ProtocolClient client) {
            return client.listProducts(randomOffset(1000), 1000);
        }

        @Override
        PayloadSize size(ProtocolClient client) {
            return client.listProductsSize(0, 1000);
        }
    },

    /** Medium request, small response: a write-style call carrying a 10-line order. */
    CREATE_ORDER("create-order") {
        @Override
        Object run(ProtocolClient client) {
            return client.createOrder(order(ThreadLocalRandom.current()));
        }

        @Override
        PayloadSize size(ProtocolClient client) {
            return client.createOrderSize(order(new Random(7)));
        }
    };

    private static final int ORDER_LINES = 10;
    private static final Address ADDRESS = new Address("Kaiserstrasse 12", "Frankfurt am Main", "60311", "DE");
    private static final String NOTE = "Please deliver between 09:00 and 17:00 on weekdays.";

    private final String id;

    Scenario(String id) {
        this.id = id;
    }

    public String id() {
        return id;
    }

    /** Executes one full round trip and returns the deserialized result. */
    abstract Object run(ProtocolClient client);

    /** Measures the payload size of one representative, deterministic call. */
    abstract PayloadSize size(ProtocolClient client);

    static Scenario byId(String id) {
        for (Scenario scenario : values()) {
            if (scenario.id.equals(id)) {
                return scenario;
            }
        }
        throw new IllegalArgumentException("Unknown scenario: " + id);
    }

    static OrderRequest order(Random random) {
        List<OrderItem> items = new ArrayList<>(ORDER_LINES);
        for (int i = 0; i < ORDER_LINES; i++) {
            items.add(new OrderItem(1 + random.nextInt(ProductCatalog.DEFAULT_SIZE), 1 + random.nextInt(5)));
        }
        return new OrderRequest(100_000 + random.nextInt(900_000), items, ADDRESS, NOTE);
    }

    private static int randomOffset(int pageSize) {
        return ThreadLocalRandom.current().nextInt(ProductCatalog.DEFAULT_SIZE - pageSize + 1);
    }
}
