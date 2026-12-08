package dev.servicebench.benchmark;

import dev.servicebench.benchmark.client.ProtocolClient;
import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.LongAdder;
import java.util.concurrent.locks.LockSupport;
import org.HdrHistogram.Histogram;
import org.HdrHistogram.Recorder;

/**
 * Generates load in two complementary ways.
 *
 * <ul>
 *   <li><b>Closed loop</b>: N concurrent callers, each sending the next request as soon as the
 *       previous one returns. Answers "how much can the service handle at this concurrency?".
 *   <li><b>Open loop</b>: requests are started at a fixed rate regardless of how fast responses
 *       come back, and latency is measured from the <em>intended</em> start time. This avoids
 *       coordinated omission and answers "what latency does a caller see at this load?".
 * </ul>
 *
 * Callers run on virtual threads, so the blocking clients do not limit concurrency.
 */
final class LoadRunner {

    /** Open-loop safety valve: beyond this many in-flight calls the service is clearly saturated. */
    private static final int MAX_IN_FLIGHT = 10_000;

    private final ProcessMonitor self = ProcessMonitor.self();

    Measurement closedLoop(
            ProtocolClient client, ProcessMonitor server, Scenario scenario,
            int concurrency, Duration warmup, Duration duration, int round) throws InterruptedException {
        Recorder recorder = new Recorder(3);
        LongAdder errors = new LongAdder();
        AtomicBoolean stop = new AtomicBoolean();
        Thread[] callers = new Thread[concurrency];

        for (int i = 0; i < concurrency; i++) {
            callers[i] = Thread.ofVirtual().start(() -> {
                while (!stop.get()) {
                    long start = System.nanoTime();
                    try {
                        scenario.run(client);
                        recorder.recordValue(System.nanoTime() - start);
                    } catch (RuntimeException e) {
                        errors.increment();
                    }
                }
            });
        }

        Thread.sleep(warmup);
        recorder.getIntervalHistogram();
        errors.reset();
        long serverCpuStart = server.cpuNanos();
        long clientCpuStart = self.cpuNanos();
        long wallStart = System.nanoTime();

        Thread.sleep(duration);

        Histogram histogram = recorder.getIntervalHistogram();
        long wall = System.nanoTime() - wallStart;
        long serverCpuEnd = server.cpuNanos();
        long clientCpuEnd = self.cpuNanos();
        long errorCount = errors.sum();
        double rss = server.rssMb();

        stop.set(true);
        for (Thread caller : callers) {
            caller.join();
        }

        return Measurement.of("closed-loop", client.name(), scenario, concurrency, 0, round,
                histogram, errorCount, wall,
                ProcessMonitor.cores(serverCpuStart, serverCpuEnd, wall),
                ProcessMonitor.cores(clientCpuStart, clientCpuEnd, wall),
                rss);
    }

    Measurement openLoop(
            ProtocolClient client, ProcessMonitor server, Scenario scenario,
            double ratePerSecond, Duration warmup, Duration duration, int round) {
        Recorder recorder = new Recorder(3);
        LongAdder errors = new LongAdder();
        AtomicInteger inFlight = new AtomicInteger();
        long intervalNanos = Math.max(1, Math.round(1e9 / ratePerSecond));

        long serverCpuStart = -1;
        long clientCpuStart = -1;
        long serverCpuEnd;
        long clientCpuEnd;
        double rss;
        long wall;

        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            long start = System.nanoTime();
            long measureFrom = start + warmup.toNanos();
            long end = measureFrom + duration.toNanos();
            boolean measuring = false;

            for (long i = 0; ; i++) {
                long intended = start + i * intervalNanos;
                if (intended >= end) {
                    break;
                }
                waitUntil(intended);

                if (!measuring && intended >= measureFrom) {
                    measuring = true;
                    serverCpuStart = server.cpuNanos();
                    clientCpuStart = self.cpuNanos();
                }
                boolean record = measuring;

                if (inFlight.incrementAndGet() > MAX_IN_FLIGHT) {
                    inFlight.decrementAndGet();
                    if (record) {
                        errors.increment();
                    }
                    continue;
                }
                executor.execute(() -> {
                    try {
                        scenario.run(client);
                        if (record) {
                            recorder.recordValue(System.nanoTime() - intended);
                        }
                    } catch (RuntimeException e) {
                        if (record) {
                            errors.increment();
                        }
                    } finally {
                        inFlight.decrementAndGet();
                    }
                });
            }

            wall = duration.toNanos();
            serverCpuEnd = server.cpuNanos();
            clientCpuEnd = self.cpuNanos();
            rss = server.rssMb();
        }
        // Leaving the try block waits for every in-flight call, so late responses are still recorded.

        return Measurement.of("open-loop", client.name(), scenario, 0, ratePerSecond, round,
                recorder.getIntervalHistogram(), errors.sum(), wall,
                ProcessMonitor.cores(serverCpuStart, serverCpuEnd, wall),
                ProcessMonitor.cores(clientCpuStart, clientCpuEnd, wall),
                rss);
    }

    /** Sleeps coarsely, then spins for the last stretch so request start times stay on schedule. */
    private static void waitUntil(long deadlineNanos) {
        long remaining;
        while ((remaining = deadlineNanos - System.nanoTime()) > 0) {
            if (remaining > 2_000_000) {
                LockSupport.parkNanos(remaining - 1_000_000);
            } else {
                Thread.onSpinWait();
            }
        }
    }
}
