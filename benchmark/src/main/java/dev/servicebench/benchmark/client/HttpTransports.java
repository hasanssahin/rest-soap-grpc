package dev.servicebench.benchmark.client;

import java.net.http.HttpClient;
import java.time.Duration;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.core5.http.HttpHeaders;

/**
 * HTTP/1.1 keep-alive transports shared by the REST and SOAP clients, so that both are measured
 * over exactly the same HTTP layer.
 */
final class HttpTransports {

    /** Large enough that the pool never limits the highest concurrency level. */
    private static final int MAX_CONNECTIONS = 2048;

    /**
     * Apache HttpClient 5 (classic, pooled, blocking I/O).
     *
     * <p>The request interceptor drops any Content-Length / Transfer-Encoding header set by the
     * caller, because HttpClient insists on computing them itself. Spring WS sets Content-Length
     * explicitly; for REST the interceptor is a no-op.
     */
    static CloseableHttpClient apache() {
        return HttpClients.custom()
                .setConnectionManager(PoolingHttpClientConnectionManagerBuilder.create()
                        .setMaxConnTotal(MAX_CONNECTIONS)
                        .setMaxConnPerRoute(MAX_CONNECTIONS)
                        .build())
                .addRequestInterceptorFirst((request, entity, context) -> {
                    request.removeHeaders(HttpHeaders.CONTENT_LENGTH);
                    request.removeHeaders(HttpHeaders.TRANSFER_ENCODING);
                })
                .disableCookieManagement()
                .disableAutomaticRetries()
                .build();
    }

    /** The JDK's built-in java.net.http.HttpClient. */
    static HttpClient jdk() {
        return HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(5))
                .build();
    }

    static void close(AutoCloseable transport) {
        try {
            transport.close();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private HttpTransports() {
    }
}
