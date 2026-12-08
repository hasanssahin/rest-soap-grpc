package dev.servicebench.benchmark.client;

import dev.servicebench.core.OrderConfirmation;
import dev.servicebench.core.OrderItem;
import dev.servicebench.core.OrderRequest;
import dev.servicebench.core.Product;
import dev.servicebench.core.ProductPage;
import dev.servicebench.grpc.contract.Address;
import dev.servicebench.grpc.contract.CatalogServiceGrpc;
import dev.servicebench.grpc.contract.CatalogServiceGrpc.CatalogServiceBlockingStub;
import dev.servicebench.grpc.contract.CreateOrderRequest;
import dev.servicebench.grpc.contract.CreateOrderResponse;
import dev.servicebench.grpc.contract.GetProductRequest;
import dev.servicebench.grpc.contract.GetProductResponse;
import dev.servicebench.grpc.contract.ListProductsRequest;
import dev.servicebench.grpc.contract.ListProductsResponse;
import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * gRPC over HTTP/2 (plaintext), Protocol Buffers, using grpc-java blocking stubs.
 *
 * <p>A gRPC channel multiplexes every call over a single HTTP/2 connection. {@code channelCount}
 * allows spreading calls across several channels round-robin, which is the usual remedy when a
 * single connection becomes the bottleneck.
 */
public final class GrpcProtocolClient implements ProtocolClient {

    /** Length-prefixed message framing: 1 byte compression flag + 4 bytes message length. */
    private static final int FRAME_PREFIX_BYTES = 5;

    private final String name;
    private final ManagedChannel[] channels;
    private final CatalogServiceBlockingStub[] stubs;
    private final AtomicInteger next = new AtomicInteger();

    public GrpcProtocolClient(String target, int channelCount) {
        this.name = channelCount == 1 ? "gRPC" : "gRPC-" + channelCount + "ch";
        this.channels = new ManagedChannel[channelCount];
        this.stubs = new CatalogServiceBlockingStub[channelCount];
        for (int i = 0; i < channelCount; i++) {
            channels[i] = ManagedChannelBuilder.forTarget(target).usePlaintext().build();
            stubs[i] = CatalogServiceGrpc.newBlockingStub(channels[i]);
        }
    }

    private CatalogServiceBlockingStub stub() {
        if (stubs.length == 1) {
            return stubs[0];
        }
        return stubs[Math.floorMod(next.getAndIncrement(), stubs.length)];
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public Product getProduct(long id) {
        GetProductResponse response = stub().getProduct(GetProductRequest.newBuilder().setId(id).build());
        return toDomain(response.getProduct());
    }

    @Override
    public ProductPage listProducts(int offset, int limit) {
        ListProductsResponse response = stub().listProducts(listRequest(offset, limit));
        List<Product> items = new ArrayList<>(response.getProductsCount());
        for (dev.servicebench.grpc.contract.Product product : response.getProductsList()) {
            items.add(toDomain(product));
        }
        return new ProductPage(items, response.getTotal(), response.getOffset(), response.getLimit());
    }

    @Override
    public OrderConfirmation createOrder(OrderRequest request) {
        CreateOrderResponse response = stub().createOrder(orderRequest(request));
        return new OrderConfirmation(
                response.getOrderId(),
                response.getStatus(),
                response.getItemCount(),
                response.getTotalAmount(),
                response.getCurrency(),
                response.getCreatedAt());
    }

    @Override
    public PayloadSize getProductSize(long id) {
        GetProductRequest request = GetProductRequest.newBuilder().setId(id).build();
        GetProductResponse response = stub().getProduct(request);
        return framed(request.getSerializedSize(), response.getSerializedSize());
    }

    @Override
    public PayloadSize listProductsSize(int offset, int limit) {
        ListProductsRequest request = listRequest(offset, limit);
        ListProductsResponse response = stub().listProducts(request);
        return framed(request.getSerializedSize(), response.getSerializedSize());
    }

    @Override
    public PayloadSize createOrderSize(OrderRequest order) {
        CreateOrderRequest request = orderRequest(order);
        CreateOrderResponse response = stub().createOrder(request);
        return framed(request.getSerializedSize(), response.getSerializedSize());
    }

    private static PayloadSize framed(int requestBytes, int responseBytes) {
        return new PayloadSize(requestBytes + FRAME_PREFIX_BYTES, responseBytes + FRAME_PREFIX_BYTES);
    }

    @Override
    public void close() {
        for (ManagedChannel channel : channels) {
            channel.shutdown();
        }
        for (ManagedChannel channel : channels) {
            try {
                channel.awaitTermination(5, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private static ListProductsRequest listRequest(int offset, int limit) {
        return ListProductsRequest.newBuilder().setOffset(offset).setLimit(limit).build();
    }

    private static CreateOrderRequest orderRequest(OrderRequest order) {
        CreateOrderRequest.Builder request = CreateOrderRequest.newBuilder()
                .setCustomerId(order.customerId())
                .setShippingAddress(Address.newBuilder()
                        .setStreet(order.shippingAddress().street())
                        .setCity(order.shippingAddress().city())
                        .setPostalCode(order.shippingAddress().postalCode())
                        .setCountry(order.shippingAddress().country()))
                .setNote(order.note());
        for (OrderItem item : order.items()) {
            request.addItems(dev.servicebench.grpc.contract.OrderItem.newBuilder()
                    .setProductId(item.productId())
                    .setQuantity(item.quantity()));
        }
        return request.build();
    }

    private static Product toDomain(dev.servicebench.grpc.contract.Product proto) {
        return new Product(
                proto.getId(),
                proto.getSku(),
                proto.getName(),
                proto.getDescription(),
                proto.getCategory(),
                proto.getPrice(),
                proto.getCurrency(),
                proto.getStock(),
                proto.getRating(),
                proto.getAvailable(),
                List.copyOf(proto.getTagsList()),
                proto.getCreatedAt());
    }
}
