package dev.servicebench.benchmark.client;

import dev.servicebench.core.OrderConfirmation;
import dev.servicebench.core.OrderRequest;
import dev.servicebench.core.Product;
import dev.servicebench.core.ProductPage;

/**
 * One implementation per protocol. Every call performs the full round trip a real consumer would:
 * map the domain object to the wire type, serialize, send, receive, deserialize and map back to
 * the domain object. Returning domain objects keeps the amount of client-side work comparable.
 */
public interface ProtocolClient extends AutoCloseable {

    String name();

    Product getProduct(long id);

    ProductPage listProducts(int offset, int limit);

    OrderConfirmation createOrder(OrderRequest request);

    /** Request and response body sizes in bytes for a single call of each operation. */
    PayloadSize getProductSize(long id);

    PayloadSize listProductsSize(int offset, int limit);

    PayloadSize createOrderSize(OrderRequest request);

    @Override
    void close();

    record PayloadSize(long requestBytes, long responseBytes) {
    }
}
