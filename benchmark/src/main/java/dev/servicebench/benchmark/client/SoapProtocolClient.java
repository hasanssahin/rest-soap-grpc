package dev.servicebench.benchmark.client;

import dev.servicebench.core.OrderConfirmation;
import dev.servicebench.core.OrderItem;
import dev.servicebench.core.OrderRequest;
import dev.servicebench.core.Product;
import dev.servicebench.core.ProductPage;
import dev.servicebench.soap.contract.Address;
import dev.servicebench.soap.contract.CreateOrderRequest;
import dev.servicebench.soap.contract.CreateOrderResponse;
import dev.servicebench.soap.contract.GetProductRequest;
import dev.servicebench.soap.contract.GetProductResponse;
import dev.servicebench.soap.contract.ListProductsRequest;
import dev.servicebench.soap.contract.ListProductsResponse;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.http.HttpClient;
import java.util.ArrayList;
import java.util.List;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.springframework.oxm.jaxb.Jaxb2Marshaller;
import org.springframework.ws.WebServiceMessage;
import org.springframework.ws.client.core.WebServiceTemplate;
import org.springframework.ws.client.support.interceptor.ClientInterceptor;
import org.springframework.ws.context.MessageContext;
import org.springframework.ws.transport.WebServiceMessageSender;
import org.springframework.ws.transport.http.JdkHttpClientMessageSender;
import org.springframework.ws.transport.http.SimpleHttpComponents5MessageSender;

/**
 * SOAP 1.1 over HTTP/1.1 with keep-alive, XML via JAXB, using Spring WS's WebServiceTemplate.
 * Uses the same HTTP transport as the REST client so the HTTP layer is identical.
 */
public final class SoapProtocolClient implements ProtocolClient {

    private final AutoCloseable transport;
    private final WebServiceTemplate template;
    private final WebServiceTemplate sizingTemplate;
    private final SizeRecorder sizeRecorder = new SizeRecorder();

    public SoapProtocolClient(String endpointUrl, String httpClient) {
        WebServiceMessageSender sender;
        if ("jdk".equals(httpClient)) {
            HttpClient jdk = HttpTransports.jdk();
            this.transport = jdk;
            sender = new JdkHttpClientMessageSender(jdk);
        } else {
            CloseableHttpClient apache = HttpTransports.apache();
            this.transport = apache;
            sender = new SimpleHttpComponents5MessageSender(apache);
        }

        Jaxb2Marshaller marshaller = new Jaxb2Marshaller();
        marshaller.setContextPath("dev.servicebench.soap.contract");
        try {
            marshaller.afterPropertiesSet();
        } catch (Exception e) {
            throw new IllegalStateException("Could not initialise the JAXB context", e);
        }

        this.template = newTemplate(endpointUrl, marshaller, sender);
        this.sizingTemplate = newTemplate(endpointUrl, marshaller, sender);
        this.sizingTemplate.setInterceptors(new ClientInterceptor[] {sizeRecorder});
    }

    private static WebServiceTemplate newTemplate(
            String endpointUrl, Jaxb2Marshaller marshaller, WebServiceMessageSender sender) {
        WebServiceTemplate created = new WebServiceTemplate(marshaller);
        created.setDefaultUri(endpointUrl);
        created.setMessageSender(sender);
        created.afterPropertiesSet();
        return created;
    }

    @Override
    public String name() {
        return "SOAP";
    }

    @Override
    public Product getProduct(long id) {
        GetProductResponse response = (GetProductResponse) template.marshalSendAndReceive(getProductRequest(id));
        return toDomain(response.getProduct());
    }

    @Override
    public ProductPage listProducts(int offset, int limit) {
        ListProductsResponse response =
                (ListProductsResponse) template.marshalSendAndReceive(listProductsRequest(offset, limit));
        List<Product> items = new ArrayList<>(response.getProduct().size());
        for (dev.servicebench.soap.contract.Product product : response.getProduct()) {
            items.add(toDomain(product));
        }
        return new ProductPage(items, response.getTotal(), response.getOffset(), response.getLimit());
    }

    @Override
    public OrderConfirmation createOrder(OrderRequest request) {
        CreateOrderResponse response = (CreateOrderResponse) template.marshalSendAndReceive(createOrderRequest(request));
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
        return measure(getProductRequest(id));
    }

    @Override
    public PayloadSize listProductsSize(int offset, int limit) {
        return measure(listProductsRequest(offset, limit));
    }

    @Override
    public PayloadSize createOrderSize(OrderRequest request) {
        return measure(createOrderRequest(request));
    }

    private synchronized PayloadSize measure(Object request) {
        sizingTemplate.marshalSendAndReceive(request);
        return new PayloadSize(sizeRecorder.requestBytes, sizeRecorder.responseBytes);
    }

    @Override
    public void close() {
        HttpTransports.close(transport);
    }

    private static GetProductRequest getProductRequest(long id) {
        GetProductRequest request = new GetProductRequest();
        request.setId(id);
        return request;
    }

    private static ListProductsRequest listProductsRequest(int offset, int limit) {
        ListProductsRequest request = new ListProductsRequest();
        request.setOffset(offset);
        request.setLimit(limit);
        return request;
    }

    private static CreateOrderRequest createOrderRequest(OrderRequest order) {
        CreateOrderRequest request = new CreateOrderRequest();
        request.setCustomerId(order.customerId());
        for (OrderItem item : order.items()) {
            dev.servicebench.soap.contract.OrderItem xml = new dev.servicebench.soap.contract.OrderItem();
            xml.setProductId(item.productId());
            xml.setQuantity(item.quantity());
            request.getItem().add(xml);
        }
        Address address = new Address();
        address.setStreet(order.shippingAddress().street());
        address.setCity(order.shippingAddress().city());
        address.setPostalCode(order.shippingAddress().postalCode());
        address.setCountry(order.shippingAddress().country());
        request.setShippingAddress(address);
        request.setNote(order.note());
        return request;
    }

    private static Product toDomain(dev.servicebench.soap.contract.Product xml) {
        return new Product(
                xml.getId(),
                xml.getSku(),
                xml.getName(),
                xml.getDescription(),
                xml.getCategory(),
                xml.getPrice(),
                xml.getCurrency(),
                xml.getStock(),
                xml.getRating(),
                xml.isAvailable(),
                List.copyOf(xml.getTag()),
                xml.getCreatedAt());
    }

    /** Captures the exact envelope bytes that go over the wire in each direction. */
    private static final class SizeRecorder implements ClientInterceptor {

        private long requestBytes;
        private long responseBytes;

        @Override
        public boolean handleRequest(MessageContext context) {
            requestBytes = sizeOf(context.getRequest());
            return true;
        }

        @Override
        public boolean handleResponse(MessageContext context) {
            responseBytes = sizeOf(context.getResponse());
            return true;
        }

        @Override
        public boolean handleFault(MessageContext context) {
            return true;
        }

        @Override
        public void afterCompletion(MessageContext context, Exception ex) {
        }

        private static long sizeOf(WebServiceMessage message) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            try {
                message.writeTo(out);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            return out.size();
        }
    }
}
