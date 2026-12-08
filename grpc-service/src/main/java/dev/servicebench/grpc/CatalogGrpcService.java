package dev.servicebench.grpc;

import dev.servicebench.core.Address;
import dev.servicebench.core.InvalidOrderException;
import dev.servicebench.core.OrderConfirmation;
import dev.servicebench.core.OrderItem;
import dev.servicebench.core.OrderProcessor;
import dev.servicebench.core.OrderRequest;
import dev.servicebench.core.Product;
import dev.servicebench.core.ProductCatalog;
import dev.servicebench.core.ProductNotFoundException;
import dev.servicebench.core.ProductPage;
import dev.servicebench.grpc.contract.CatalogServiceGrpc;
import dev.servicebench.grpc.contract.CreateOrderRequest;
import dev.servicebench.grpc.contract.CreateOrderResponse;
import dev.servicebench.grpc.contract.GetProductRequest;
import dev.servicebench.grpc.contract.GetProductResponse;
import dev.servicebench.grpc.contract.ListProductsRequest;
import dev.servicebench.grpc.contract.ListProductsResponse;
import io.grpc.Status;
import io.grpc.stub.StreamObserver;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class CatalogGrpcService extends CatalogServiceGrpc.CatalogServiceImplBase {

    private final ProductCatalog catalog;
    private final OrderProcessor orders;

    public CatalogGrpcService(ProductCatalog catalog, OrderProcessor orders) {
        this.catalog = catalog;
        this.orders = orders;
    }

    @Override
    public void getProduct(GetProductRequest request, StreamObserver<GetProductResponse> observer) {
        Product product;
        try {
            product = catalog.get(request.getId());
        } catch (ProductNotFoundException e) {
            observer.onError(Status.NOT_FOUND.withDescription(e.getMessage()).asRuntimeException());
            return;
        }
        observer.onNext(GetProductResponse.newBuilder().setProduct(toProto(product)).build());
        observer.onCompleted();
    }

    @Override
    public void listProducts(ListProductsRequest request, StreamObserver<ListProductsResponse> observer) {
        ProductPage page = catalog.list(request.getOffset(), request.getLimit());
        ListProductsResponse.Builder response = ListProductsResponse.newBuilder()
                .setTotal(page.total())
                .setOffset(page.offset())
                .setLimit(page.limit());
        for (Product product : page.items()) {
            response.addProducts(toProto(product));
        }
        observer.onNext(response.build());
        observer.onCompleted();
    }

    @Override
    public void createOrder(CreateOrderRequest request, StreamObserver<CreateOrderResponse> observer) {
        List<OrderItem> items = new ArrayList<>(request.getItemsCount());
        for (dev.servicebench.grpc.contract.OrderItem item : request.getItemsList()) {
            items.add(new OrderItem(item.getProductId(), item.getQuantity()));
        }
        Address address = null;
        if (request.hasShippingAddress()) {
            dev.servicebench.grpc.contract.Address proto = request.getShippingAddress();
            address = new Address(proto.getStreet(), proto.getCity(), proto.getPostalCode(), proto.getCountry());
        }

        OrderConfirmation confirmation;
        try {
            confirmation = orders.place(new OrderRequest(request.getCustomerId(), items, address, request.getNote()));
        } catch (InvalidOrderException e) {
            observer.onError(Status.INVALID_ARGUMENT.withDescription(e.getMessage()).asRuntimeException());
            return;
        }

        observer.onNext(CreateOrderResponse.newBuilder()
                .setOrderId(confirmation.orderId())
                .setStatus(confirmation.status())
                .setItemCount(confirmation.itemCount())
                .setTotalAmount(confirmation.totalAmount())
                .setCurrency(confirmation.currency())
                .setCreatedAt(confirmation.createdAt())
                .build());
        observer.onCompleted();
    }

    private static dev.servicebench.grpc.contract.Product toProto(Product product) {
        return dev.servicebench.grpc.contract.Product.newBuilder()
                .setId(product.id())
                .setSku(product.sku())
                .setName(product.name())
                .setDescription(product.description())
                .setCategory(product.category())
                .setPrice(product.price())
                .setCurrency(product.currency())
                .setStock(product.stock())
                .setRating(product.rating())
                .setAvailable(product.available())
                .addAllTags(product.tags())
                .setCreatedAt(product.createdAt())
                .build();
    }
}
