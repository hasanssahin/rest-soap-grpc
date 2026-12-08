package dev.servicebench.benchmark.client;

import dev.servicebench.core.OrderConfirmation;
import dev.servicebench.core.OrderRequest;
import dev.servicebench.core.Product;
import dev.servicebench.core.ProductPage;
import java.net.http.HttpClient;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.springframework.http.MediaType;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.http.client.HttpComponentsClientHttpRequestFactory;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

/** REST over HTTP/1.1 with keep-alive, JSON via Jackson, using Spring's RestClient. */
public final class RestProtocolClient implements ProtocolClient {

    private final AutoCloseable transport;
    private final RestClient rest;
    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    public RestProtocolClient(String baseUrl, String httpClient) {
        ClientHttpRequestFactory requestFactory;
        if ("jdk".equals(httpClient)) {
            HttpClient jdk = HttpTransports.jdk();
            this.transport = jdk;
            requestFactory = new JdkClientHttpRequestFactory(jdk);
        } else {
            CloseableHttpClient apache = HttpTransports.apache();
            this.transport = apache;
            requestFactory = new HttpComponentsClientHttpRequestFactory(apache);
        }
        this.rest = RestClient.builder().baseUrl(baseUrl).requestFactory(requestFactory).build();
    }

    @Override
    public String name() {
        return "REST";
    }

    @Override
    public Product getProduct(long id) {
        return rest.get().uri("/api/products/{id}", id).retrieve().body(Product.class);
    }

    @Override
    public ProductPage listProducts(int offset, int limit) {
        return rest.get()
                .uri("/api/products?offset={offset}&limit={limit}", offset, limit)
                .retrieve()
                .body(ProductPage.class);
    }

    @Override
    public OrderConfirmation createOrder(OrderRequest request) {
        return rest.post()
                .uri("/api/orders")
                .contentType(MediaType.APPLICATION_JSON)
                .body(request)
                .retrieve()
                .body(OrderConfirmation.class);
    }

    @Override
    public PayloadSize getProductSize(long id) {
        byte[] response = rest.get().uri("/api/products/{id}", id).retrieve().body(byte[].class);
        return new PayloadSize(0, response.length);
    }

    @Override
    public PayloadSize listProductsSize(int offset, int limit) {
        byte[] response = rest.get()
                .uri("/api/products?offset={offset}&limit={limit}", offset, limit)
                .retrieve()
                .body(byte[].class);
        return new PayloadSize(0, response.length);
    }

    @Override
    public PayloadSize createOrderSize(OrderRequest request) {
        byte[] body = jsonMapper.writeValueAsBytes(request);
        byte[] response = rest.post()
                .uri("/api/orders")
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(byte[].class);
        return new PayloadSize(body.length, response.length);
    }

    @Override
    public void close() {
        HttpTransports.close(transport);
    }
}
