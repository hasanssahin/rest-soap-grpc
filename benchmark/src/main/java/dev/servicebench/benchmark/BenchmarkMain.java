package dev.servicebench.benchmark;

import dev.servicebench.benchmark.client.GrpcProtocolClient;
import dev.servicebench.benchmark.client.ProtocolClient;
import dev.servicebench.benchmark.client.ProtocolClient.PayloadSize;
import dev.servicebench.benchmark.client.RestProtocolClient;
import dev.servicebench.benchmark.client.SoapProtocolClient;
import dev.servicebench.core.OrderConfirmation;
import dev.servicebench.core.OrderRequest;
import dev.servicebench.core.Product;
import dev.servicebench.core.ProductPage;
import java.io.IOException;
import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

/**
 * Runs the whole experiment against three already-running services.
 *
 * <pre>
 * java -jar benchmark.jar --out=results/run-1 --pids=rest=111,soap=222,grpc=333
 * </pre>
 *
 * Options (all {@code --key=value}): {@code rest}, {@code soap}, {@code grpc} (endpoints),
 * {@code protocols}, {@code scenarios}, {@code concurrency}, {@code warmup}, {@code duration},
 * {@code global-warmup}, {@code rounds}, {@code open-loop-fraction} (0 disables the open-loop
 * phase), {@code http-client} (apache or jdk) and {@code grpc-extra-channels} (additional gRPC
 * clients that spread calls over that many channels).
 *
 * Phases: functional equivalence check, payload sizes, JIT warm-up, closed-loop sweep over the
 * concurrency levels, then an open-loop run at a fixed rate derived from the closed-loop results.
 * Within every cell the protocols are measured back to back, and the whole sweep is repeated
 * {@code --rounds} times, so slow drifts of the machine affect all protocols alike.
 */
public final class BenchmarkMain {

    public static void main(String[] args) throws Exception {
        Map<String, String> options = parse(args);
        Path out = Path.of(options.getOrDefault("out", "results/run"));
        List<Integer> concurrencies = ints(options.getOrDefault("concurrency", "1,16,64,256"));
        List<Scenario> scenarios = scenarios(options.getOrDefault("scenarios", "get-product,list-100,list-1000,create-order"));
        Duration warmup = seconds(options.getOrDefault("warmup", "5"));
        Duration duration = seconds(options.getOrDefault("duration", "10"));
        Duration globalWarmup = seconds(options.getOrDefault("global-warmup", "20"));
        int rounds = Integer.parseInt(options.getOrDefault("rounds", "3"));
        double openLoopFraction = Double.parseDouble(options.getOrDefault("open-loop-fraction", "0.5"));
        List<Integer> extraGrpcChannels = ints(options.getOrDefault("grpc-extra-channels", ""));
        List<String> protocols = List.of(options.getOrDefault("protocols", "rest,soap,grpc").toLowerCase(Locale.ROOT).split(","));
        Map<String, Long> pids = pids(options.getOrDefault("pids", ""));

        String grpcTarget = options.getOrDefault("grpc", "localhost:9090");
        String httpClient = options.getOrDefault("http-client", "apache");
        List<ProtocolClient> clients = new ArrayList<>();
        if (protocols.contains("rest")) {
            clients.add(new RestProtocolClient(options.getOrDefault("rest", "http://localhost:8081"), httpClient));
        }
        if (protocols.contains("soap")) {
            clients.add(new SoapProtocolClient(options.getOrDefault("soap", "http://localhost:8082/ws"), httpClient));
        }
        if (protocols.contains("grpc")) {
            clients.add(new GrpcProtocolClient(grpcTarget, 1));
            for (int channels : extraGrpcChannels) {
                clients.add(new GrpcProtocolClient(grpcTarget, channels));
            }
        }

        Map<String, ProcessMonitor> servers = new HashMap<>();
        for (ProtocolClient client : clients) {
            String key = client.name().startsWith("gRPC") ? "grpc" : client.name().toLowerCase(Locale.ROOT);
            servers.put(client.name(), new ProcessMonitor(pids.getOrDefault(key, -1L)));
        }

        Files.createDirectories(out);
        LoadRunner runner = new LoadRunner();

        try (PrintWriter csv = new PrintWriter(Files.newBufferedWriter(out.resolve("results.csv")))) {
            csv.println(Measurement.CSV_HEADER);

            verifyEquivalence(clients);
            writePayloadSizes(out.resolve("payload-sizes.csv"), clients, scenarios);

            log("JIT warm-up: %ds per protocol and scenario", globalWarmup.toSeconds());
            for (Scenario scenario : scenarios) {
                for (ProtocolClient client : clients) {
                    runner.closedLoop(client, servers.get(client.name()), scenario, 32, globalWarmup, Duration.ofSeconds(1), 0);
                }
            }

            // best observed throughput per scenario and protocol, used to pick the open-loop rate
            Map<Scenario, Map<String, Double>> best = new LinkedHashMap<>();

            for (int round = 1; round <= rounds; round++) {
                for (Scenario scenario : scenarios) {
                    for (int concurrency : concurrencies) {
                        for (ProtocolClient client : clients) {
                            Measurement m = runner.closedLoop(
                                    client, servers.get(client.name()), scenario, concurrency, warmup, duration, round);
                            record(csv, m);
                            best.computeIfAbsent(scenario, s -> new HashMap<>()).merge(client.name(), m.throughputRps(), Math::max);
                        }
                    }
                }
            }

            if (openLoopFraction > 0) {
                for (int round = 1; round <= rounds; round++) {
                    for (Scenario scenario : scenarios) {
                        double slowest = best.get(scenario).values().stream().mapToDouble(Double::doubleValue).min().orElseThrow();
                        double rate = roundRate(slowest * openLoopFraction);
                        for (ProtocolClient client : clients) {
                            record(csv, runner.openLoop(
                                    client, servers.get(client.name()), scenario, rate, warmup, duration, round));
                        }
                    }
                }
            }
        } finally {
            clients.forEach(ProtocolClient::close);
        }
        log("Done. Results written to %s", out.toAbsolutePath());
    }

    /** All three services must return the same data, otherwise the comparison is meaningless. */
    private static void verifyEquivalence(List<ProtocolClient> clients) {
        ProtocolClient reference = clients.getFirst();
        Product product = reference.getProduct(42);
        ProductPage page = reference.listProducts(100, 100);
        OrderRequest order = Scenario.order(new Random(7));
        OrderConfirmation confirmation = reference.createOrder(order);

        for (ProtocolClient client : clients.subList(1, clients.size())) {
            require(product.equals(client.getProduct(42)), client, "getProduct");
            require(page.equals(client.listProducts(100, 100)), client, "listProducts");
            OrderConfirmation other = client.createOrder(order);
            require(confirmation.totalAmount() == other.totalAmount()
                    && confirmation.itemCount() == other.itemCount()
                    && confirmation.status().equals(other.status()), client, "createOrder");
        }
        log("Equivalence check passed: all protocols return identical data");
    }

    private static void require(boolean condition, ProtocolClient client, String operation) {
        if (!condition) {
            throw new IllegalStateException(client.name() + " returned different data for " + operation);
        }
    }

    private static void writePayloadSizes(Path file, List<ProtocolClient> clients, List<Scenario> scenarios) throws IOException {
        try (PrintWriter writer = new PrintWriter(Files.newBufferedWriter(file))) {
            writer.println("protocol,scenario,request_bytes,response_bytes");
            for (Scenario scenario : scenarios) {
                for (ProtocolClient client : clients) {
                    if (client.name().contains("-")) {
                        continue; // channel-count variants have the same payloads
                    }
                    PayloadSize size = scenario.size(client);
                    writer.printf("%s,%s,%d,%d%n", client.name(), scenario.id(), size.requestBytes(), size.responseBytes());
                    log("payload   %-5s %-13s request=%,8d B  response=%,9d B",
                            client.name(), scenario.id(), size.requestBytes(), size.responseBytes());
                }
            }
        }
    }

    private static void record(PrintWriter csv, Measurement measurement) {
        csv.println(measurement.toCsv());
        csv.flush();
        log("%s", measurement.summary());
    }

    /** Rounds a rate down to two significant digits so the reported load level is a clean number. */
    private static double roundRate(double rate) {
        if (rate < 10) {
            return Math.max(1, Math.floor(rate));
        }
        double magnitude = Math.pow(10, Math.floor(Math.log10(rate)) - 1);
        return Math.floor(rate / magnitude) * magnitude;
    }

    private static Map<String, String> parse(String[] args) {
        Map<String, String> options = new HashMap<>();
        for (String arg : args) {
            if (!arg.startsWith("--") || !arg.contains("=")) {
                throw new IllegalArgumentException("Expected --key=value but got: " + arg);
            }
            int eq = arg.indexOf('=');
            options.put(arg.substring(2, eq), arg.substring(eq + 1));
        }
        return options;
    }

    private static List<Integer> ints(String csv) {
        List<Integer> values = new ArrayList<>();
        for (String part : csv.split(",")) {
            if (!part.isBlank()) {
                values.add(Integer.parseInt(part.trim()));
            }
        }
        return values;
    }

    private static List<Scenario> scenarios(String csv) {
        List<Scenario> values = new ArrayList<>();
        for (String part : csv.split(",")) {
            values.add(Scenario.byId(part.trim()));
        }
        return values;
    }

    private static Map<String, Long> pids(String spec) {
        Map<String, Long> values = new HashMap<>();
        if (!spec.isBlank()) {
            for (String part : spec.split(",")) {
                String[] pair = part.split("=");
                values.put(pair[0].trim().toLowerCase(Locale.ROOT), Long.parseLong(pair[1].trim()));
            }
        }
        return values;
    }

    private static Duration seconds(String value) {
        return Duration.ofMillis(Math.round(Double.parseDouble(value) * 1000));
    }

    private static void log(String format, Object... args) {
        System.out.printf(Locale.ROOT, format + "%n", args);
    }

    private BenchmarkMain() {
    }
}
