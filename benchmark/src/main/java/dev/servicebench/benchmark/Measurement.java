package dev.servicebench.benchmark;

import java.util.Locale;
import org.HdrHistogram.Histogram;

/** One measured cell: a protocol running a scenario under a given load for one round. */
record Measurement(
        String mode,
        String protocol,
        String scenario,
        int concurrency,
        double targetRps,
        int round,
        long requests,
        long errors,
        double throughputRps,
        double meanMs,
        double p50Ms,
        double p90Ms,
        double p95Ms,
        double p99Ms,
        double p999Ms,
        double maxMs,
        double serverCpuCores,
        double clientCpuCores,
        double serverRssMb) {

    static final String CSV_HEADER = "mode,protocol,scenario,concurrency,target_rps,round,requests,errors,"
            + "throughput_rps,mean_ms,p50_ms,p90_ms,p95_ms,p99_ms,p999_ms,max_ms,"
            + "server_cpu_cores,client_cpu_cores,server_rss_mb";

    static Measurement of(
            String mode, String protocol, Scenario scenario, int concurrency, double targetRps, int round,
            Histogram histogram, long errors, long wallNanos,
            double serverCpuCores, double clientCpuCores, double serverRssMb) {
        long requests = histogram.getTotalCount();
        return new Measurement(
                mode, protocol, scenario.id(), concurrency, targetRps, round, requests, errors,
                requests / (wallNanos / 1e9),
                histogram.getMean() / 1e6,
                histogram.getValueAtPercentile(50) / 1e6,
                histogram.getValueAtPercentile(90) / 1e6,
                histogram.getValueAtPercentile(95) / 1e6,
                histogram.getValueAtPercentile(99) / 1e6,
                histogram.getValueAtPercentile(99.9) / 1e6,
                histogram.getMaxValue() / 1e6,
                serverCpuCores, clientCpuCores, serverRssMb);
    }

    String toCsv() {
        return String.format(Locale.ROOT,
                "%s,%s,%s,%d,%.1f,%d,%d,%d,%.1f,%.4f,%.4f,%.4f,%.4f,%.4f,%.4f,%.4f,%.3f,%.3f,%.1f",
                mode, protocol, scenario, concurrency, targetRps, round, requests, errors,
                throughputRps, meanMs, p50Ms, p90Ms, p95Ms, p99Ms, p999Ms, maxMs,
                serverCpuCores, clientCpuCores, serverRssMb);
    }

    String summary() {
        return String.format(Locale.ROOT,
                "%-11s %-8s %-13s c=%-4d r=%d  %,10.0f req/s  p50=%8.3f ms  p99=%8.3f ms  err=%d  cpu=%.2f",
                mode, protocol, scenario, concurrency, round, throughputRps, p50Ms, p99Ms, errors, serverCpuCores);
    }
}
