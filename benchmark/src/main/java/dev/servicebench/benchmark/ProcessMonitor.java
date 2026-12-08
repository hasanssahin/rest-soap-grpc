package dev.servicebench.benchmark;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** Reads cumulative CPU time and resident memory of a process by pid. */
final class ProcessMonitor {

    private final long pid;

    ProcessMonitor(long pid) {
        this.pid = pid;
    }

    static ProcessMonitor self() {
        return new ProcessMonitor(ProcessHandle.current().pid());
    }

    /**
     * Total CPU time (user + system) consumed by the process so far, or -1 if it cannot be read.
     * Read through {@code ps} because {@code ProcessHandle.Info#totalCpuDuration()} is empty for
     * other processes on macOS. Resolution is 10 ms, which is ample for multi-second windows.
     */
    long cpuNanos() {
        String time = ps("time=");
        if (time.isEmpty()) {
            return -1;
        }
        try {
            // [[dd-]hh:]mm:ss[.cc]
            double seconds = 0;
            String rest = time;
            int dash = rest.indexOf('-');
            if (dash >= 0) {
                seconds += Long.parseLong(rest.substring(0, dash)) * 86_400.0;
                rest = rest.substring(dash + 1);
            }
            double clock = 0;
            for (String part : rest.split(":")) {
                clock = clock * 60 + Double.parseDouble(part);
            }
            return Math.round((seconds + clock) * 1e9);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** Resident set size in megabytes, or -1 if it cannot be read. */
    double rssMb() {
        String rss = ps("rss=");
        try {
            return rss.isEmpty() ? -1 : Long.parseLong(rss) / 1024.0;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private String ps(String column) {
        if (pid <= 0) {
            return "";
        }
        try {
            Process process = new ProcessBuilder("ps", "-o", column, "-p", Long.toString(pid))
                    .redirectErrorStream(true)
                    .start();
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
            return process.waitFor() == 0 ? output : "";
        } catch (IOException e) {
            return "";
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return "";
        }
    }

    /** Average number of cores used between two {@link #cpuNanos()} readings. */
    static double cores(long cpuStart, long cpuEnd, long wallNanos) {
        if (cpuStart < 0 || cpuEnd < 0 || wallNanos <= 0) {
            return -1;
        }
        return (cpuEnd - cpuStart) / (double) wallNanos;
    }
}
