package dev.servicebench.soap;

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
import dev.servicebench.soap.contract.CreateOrderRequest;
import dev.servicebench.soap.contract.CreateOrderResponse;
import dev.servicebench.soap.contract.GetProductRequest;
import dev.servicebench.soap.contract.GetProductResponse;
import dev.servicebench.soap.contract.ListProductsRequest;
import dev.servicebench.soap.contract.ListProductsResponse;
import java.util.ArrayList;
import java.util.List;
import org.springframework.ws.server.endpoint.annotation.Endpoint;
import org.springframework.ws.server.endpoint.annotation.PayloadRoot;
import org.springframework.ws.server.endpoint.annotation.RequestPayload;
import org.springframework.ws.server.endpoint.annotation.ResponsePayload;

@Endpoint
public class CatalogEndpoint {

    private final ProductCatalog catalog;
    private final OrderProcessor orders;

    public CatalogEndpoint(ProductCatalog catalog, OrderProcessor orders) {
        this.catalog = catalog;
        this.orders = orders;
    }

    @PayloadRoot(namespace = WebServiceConfig.NAMESPACE, localPart = "getProductRequest")
    @ResponsePayload
    public GetProductResponse getProduct(@RequestPayload GetProductRequest request) {
        GetProductResponse response = new GetProductResponse();
        try {
            response.setProduct(toXml(catalog.get(request.getId())));
        } catch (ProductNotFoundException e) {
            throw new ClientFaultException(e.getMessage());
        }
        return response;
    }

    @PayloadRoot(namespace = WebServiceConfig.NAMESPACE, localPart = "listProductsRequest")
    @ResponsePayload
    public ListProductsResponse listProducts(@RequestPayload ListProductsRequest request) {
        ProductPage page = catalog.list(request.getOffset(), request.getLimit());
        ListProductsResponse response = new ListProductsResponse();
        List<dev.servicebench.soap.contract.Product> target = response.getProduct();
        for (Product product : page.items()) {
            target.add(toXml(product));
        }
        response.setTotal(page.total());
        response.setOffset(page.offset());
        response.setLimit(page.limit());
        return response;
    }

    @PayloadRoot(namespace = WebServiceConfig.NAMESPACE, localPart = "createOrderRequest")
    @ResponsePayload
    public CreateOrderResponse createOrder(@RequestPayload CreateOrderRequest request) {
        List<OrderItem> items = new ArrayList<>(request.getItem().size());
        for (dev.servicebench.soap.contract.OrderItem item : request.getItem()) {
            items.add(new OrderItem(item.getProductId(), item.getQuantity()));
        }
        dev.servicebench.soap.contract.Address xmlAddress = request.getShippingAddress();
        Address address = xmlAddress == null ? null : new Address(
                xmlAddress.getStreet(), xmlAddress.getCity(), xmlAddress.getPostalCode(), xmlAddress.getCountry());

        OrderConfirmation confirmation;
        try {
            confirmation = orders.place(new OrderRequest(request.getCustomerId(), items, address, request.getNote()));
        } catch (InvalidOrderException e) {
            throw new ClientFaultException(e.getMessage());
        }

        CreateOrderResponse response = new CreateOrderResponse();
        response.setOrderId(confirmation.orderId());
        response.setStatus(confirmation.status());
        response.setItemCount(confirmation.itemCount());
        response.setTotalAmount(confirmation.totalAmount());
        response.setCurrency(confirmation.currency());
        response.setCreatedAt(confirmation.createdAt());
        return response;
    }

    private static dev.servicebench.soap.contract.Product toXml(Product product) {
        dev.servicebench.soap.contract.Product xml = new dev.servicebench.soap.contract.Product();
        xml.setId(product.id());
        xml.setSku(product.sku());
        xml.setName(product.name());
        xml.setDescription(product.description());
        xml.setCategory(product.category());
        xml.setPrice(product.price());
        xml.setCurrency(product.currency());
        xml.setStock(product.stock());
        xml.setRating(product.rating());
        xml.setAvailable(product.available());
        xml.getTag().addAll(product.tags());
        xml.setCreatedAt(product.createdAt());
        return xml;
    }
}
