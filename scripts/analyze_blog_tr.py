#!/usr/bin/env python3
"""Aggregates a benchmark run and renders the tables and charts used in the article.

    .venv/bin/python scripts/analyze_blog_tr.py results/main

Reads results.csv, payload-sizes.csv and services.csv from the run directory and writes
charts-blog/*.png and charts-blog/*.svg next to them (2x2 layout for narrow pages; no summary.md). Every reported value is the
median across rounds; the tables also show the min-max spread across rounds.
"""
import csv
import statistics
import sys
from collections import defaultdict
from pathlib import Path

import matplotlib

matplotlib.use("Agg")
import matplotlib.pyplot as plt  # noqa: E402
from matplotlib.ticker import FuncFormatter  # noqa: E402

PROTOCOLS = ["REST", "SOAP", "gRPC"]
COLORS = {"REST": "#257de0", "SOAP": "#f47230", "gRPC": "#00b894"}
MARKERS = {"REST": "o", "SOAP": "s", "gRPC": "^"}
SCENARIOS = ["get-product", "list-100", "list-1000", "create-order"]
SCENARIO_TITLES = {
    "get-product": "get-product\ntek ürün (küçük yanıt)",
    "list-100": "list-100\n100 ürün (orta yanıt)",
    "list-1000": "list-1000\n1000 ürün (büyük yanıt)",
    "create-order": "create-order\n10 kalemli sipariş (yazma)",
}
INK = "#191919"
INK_SECONDARY = "#666666"
GRID = "#e7e7e7"
AXIS = "#c2c2c2"

plt.rcParams.update({
    "font.family": "DejaVu Sans",
    "font.size": 10,
    "text.color": INK,
    "axes.edgecolor": AXIS,
    "axes.labelcolor": INK_SECONDARY,
    "axes.titlesize": 10,
    "axes.titleweight": "bold",
    "axes.spines.top": False,
    "axes.spines.right": False,
    "axes.grid": True,
    "axes.grid.axis": "y",
    "axes.axisbelow": True,
    "grid.color": GRID,
    "grid.linewidth": 0.8,
    "xtick.color": INK_SECONDARY,
    "ytick.color": INK_SECONDARY,
    "legend.frameon": False,
    "figure.facecolor": "white",
    "savefig.facecolor": "white",
    "svg.fonttype": "none",
})


def read_csv(path):
    with open(path, newline="") as handle:
        return list(csv.DictReader(handle))


def fmt_int(value):
    return f"{value:,.0f}".replace(",", ".")


def fmt_num(value, digits=2):
    return f"{value:,.{digits}f}".replace(",", "X").replace(".", ",").replace("X", ".")


def short(value, _pos=None):
    if value >= 1000:
        text = f"{value / 1000:.1f}".rstrip("0").rstrip(".")
        return f"{text}k"
    return f"{value:g}"


class Run:
    def __init__(self, directory):
        self.dir = Path(directory)
        self.rows = read_csv(self.dir / "results.csv")
        self.payloads = read_csv(self.dir / "payload-sizes.csv")
        services = self.dir / "services.csv"
        self.services = read_csv(services) if services.exists() else []
        self.protocols = [p for p in PROTOCOLS if any(r["protocol"] == p for r in self.rows)]
        self.extra = sorted({r["protocol"] for r in self.rows} - set(PROTOCOLS))
        self.scenarios = [s for s in SCENARIOS if any(r["scenario"] == s for r in self.rows)]
        self.concurrencies = sorted({int(r["concurrency"]) for r in self.rows if r["mode"] == "closed-loop"})
        self.rounds = len({r["round"] for r in self.rows})

    def values(self, mode, protocol, scenario, metric, concurrency=None):
        return [
            float(r[metric]) for r in self.rows
            if r["mode"] == mode and r["protocol"] == protocol and r["scenario"] == scenario
            and (concurrency is None or int(r["concurrency"]) == concurrency)
        ]

    def median(self, *args, **kwargs):
        values = self.values(*args, **kwargs)
        return statistics.median(values) if values else float("nan")

    def spread(self, *args, **kwargs):
        values = self.values(*args, **kwargs)
        return (min(values), max(values)) if values else (float("nan"), float("nan"))

    def total(self, metric):
        return sum(float(r[metric]) for r in self.rows)

    def open_rate(self, scenario):
        rates = {float(r["target_rps"]) for r in self.rows if r["mode"] == "open-loop" and r["scenario"] == scenario}
        return rates.pop() if rates else None


def save(fig, run, name):
    out = run.dir / "charts-blog"
    out.mkdir(exist_ok=True)
    fig.savefig(out / f"{name}.png", dpi=160, bbox_inches="tight")
    fig.savefig(out / f"{name}.svg", bbox_inches="tight")
    plt.close(fig)


def legend(fig, protocols, kind="line"):
    handles = []
    for protocol in protocols:
        if kind == "line":
            handles.append(plt.Line2D([], [], color=COLORS[protocol], marker=MARKERS[protocol], linewidth=2, markersize=7, label=protocol))
        else:
            handles.append(plt.Rectangle((0, 0), 1, 1, color=COLORS[protocol], label=protocol))
    fig.legend(handles=handles, loc="upper center", ncol=len(protocols), bbox_to_anchor=(0.5, 0.955))


def line_panels(run, metric, title, ylabel, name, log_y=False, mode="closed-loop"):
    fig, axes = plt.subplots(2, 2, figsize=(8.6, 7.8))
    positions = range(len(run.concurrencies))
    for ax, scenario in zip(axes.flat, run.scenarios):
        for protocol in run.protocols:
            ys = [run.median(mode, protocol, scenario, metric, c) for c in run.concurrencies]
            ax.plot(positions, ys, color=COLORS[protocol], marker=MARKERS[protocol], linewidth=2, markersize=7,
                    markeredgecolor="white", markeredgewidth=1.5, clip_on=False)
            ax.annotate(fmt_int(ys[-1]) if ys[-1] >= 100 else fmt_num(ys[-1], 1), (len(ys) - 1, ys[-1]),
                        textcoords="offset points", xytext=(8, 0), va="center", fontsize=8.5, color=INK)
        ax.set_title(SCENARIO_TITLES[scenario], loc="left")
        ax.set_xticks(list(positions))
        ax.set_xticklabels([str(c) for c in run.concurrencies])
        ax.set_xlim(-0.25, len(run.concurrencies) - 0.3)
        ax.set_xlabel("eşzamanlı istemci sayısı")
        if log_y:
            ax.set_yscale("log")
        else:
            ax.set_ylim(bottom=0)
        ax.yaxis.set_major_formatter(FuncFormatter(short))
    [a.set_ylabel(None) for a in axes.flat]; [a.set_ylabel(ylabel) for a in axes[:, 0]]
    fig.suptitle(title, x=0.01, ha="left", fontsize=13, fontweight="bold", y=0.985)
    legend(fig, run.protocols)
    fig.tight_layout(rect=(0, 0, 1, 0.92))
    save(fig, run, name)


def bar_panels(run, getter, title, ylabel, name, label_fmt, subtitle=None, panel_title=None):
    fig, axes = plt.subplots(2, 2, figsize=(8.6, 7.4))
    for ax, scenario in zip(axes.flat, run.scenarios):
        values = [getter(protocol, scenario) for protocol in run.protocols]
        bars = ax.bar(range(len(values)), values, width=0.62, color=[COLORS[p] for p in run.protocols])
        for bar, value in zip(bars, values):
            ax.annotate(label_fmt(value), (bar.get_x() + bar.get_width() / 2, value), textcoords="offset points",
                        xytext=(0, 4), ha="center", fontsize=9, color=INK)
        ax.set_xticks(range(len(values)))
        ax.set_xticklabels(run.protocols)
        ax.set_title(panel_title(scenario) if panel_title else SCENARIO_TITLES[scenario], loc="left")
        ax.set_ylim(0, max(values) * 1.15 if max(values) > 0 else 1)
        ax.yaxis.set_major_formatter(FuncFormatter(short))
        ax.tick_params(axis="x", length=0)
    [a.set_ylabel(None) for a in axes.flat]; [a.set_ylabel(ylabel) for a in axes[:, 0]]
    fig.suptitle(title, x=0.01, ha="left", fontsize=13, fontweight="bold", y=0.985)
    if subtitle:
        fig.text(0.01, 0.94, subtitle, ha="left", fontsize=9.5, color=INK_SECONDARY)
    fig.tight_layout(rect=(0, 0, 1, 0.955))
    save(fig, run, name)


def open_loop_latency(run):
    percentiles = [("p50_ms", "p50"), ("p95_ms", "p95"), ("p99_ms", "p99")]
    fig, axes = plt.subplots(2, 2, figsize=(8.6, 7.8))
    width = 0.26
    for ax, scenario in zip(axes.flat, run.scenarios):
        top = 0
        for index, protocol in enumerate(run.protocols):
            values = [run.median("open-loop", protocol, scenario, metric) for metric, _ in percentiles]
            xs = [i + (index - 1) * width for i in range(len(percentiles))]
            bars = ax.bar(xs, values, width=width - 0.03, color=COLORS[protocol])
            top = max(top, max(values))
            for bar, value in zip(bars, values):
                ax.annotate((f"{value:.2f}" if value < 10 else f"{value:.1f}").replace(".", ","), (bar.get_x() + bar.get_width() / 2, value),
                            textcoords="offset points", xytext=(0, 3), ha="center", fontsize=7.5, color=INK, rotation=90)
        rate = run.open_rate(scenario)
        ax.set_title(f"{SCENARIO_TITLES[scenario]}\n@ {fmt_int(rate)} istek/sn", loc="left")
        ax.set_xticks(range(len(percentiles)))
        ax.set_xticklabels([label for _, label in percentiles])
        ax.set_ylim(0, top * 1.25)
        ax.tick_params(axis="x", length=0)
    [a.set_ylabel(None) for a in axes.flat]; axes[0][0].set_ylabel("gecikme (ms)")
    fig.suptitle("Sabit yük altında gecikme (açık döngü, düşük olan iyi)", x=0.01, ha="left", fontsize=13,
                 fontweight="bold", y=0.985)
    legend(fig, run.protocols, kind="bar")
    fig.tight_layout(rect=(0, 0, 1, 0.92))
    save(fig, run, "open-loop-latency")


def payload_of(run, protocol, scenario, column):
    for row in run.payloads:
        if row["protocol"] == protocol and row["scenario"] == scenario:
            return int(row[column])
    return 0


def cpu_ms_per_request(run, protocol, scenario, column="server_cpu_cores"):
    cores = run.median("open-loop", protocol, scenario, column)
    throughput = run.median("open-loop", protocol, scenario, "throughput_rps")
    return cores / throughput * 1000 if throughput else float("nan")


def charts(run):
    line_panels(run, "throughput_rps", "Azami verim (kapalı döngü, yüksek olan iyi)", "istek / saniye", "throughput")
    line_panels(run, "p99_ms", "p99 gecikme (kapalı döngü, logaritmik eksen, düşük olan iyi)", "p99 gecikme (ms)",
                "closed-loop-p99", log_y=True)
    if any(r["mode"] == "open-loop" for r in run.rows):
        open_loop_latency(run)
        bar_panels(run, lambda p, s: cpu_ms_per_request(run, p, s) * 1000,
                   "İstek başına sunucu CPU süresi (eşit yükte, düşük olan iyi)", "CPU mikrosaniye / istek",
                   "server-cpu-per-request", lambda v: f"{v:.0f}" if v >= 10 else f"{v:.1f}",
                   panel_title=lambda s: f"{SCENARIO_TITLES[s]}\n@ {fmt_int(run.open_rate(s))} istek/sn")
    bar_panels(run, lambda p, s: payload_of(run, p, s, "response_bytes"),
               "Yanıt gövdesi boyutu (düşük olan iyi)", "bayt", "payload-response",
               lambda v: fmt_int(v))


def table(header, rows):
    lines = ["| " + " | ".join(header) + " |", "|" + "|".join(["---"] + ["---:"] * (len(header) - 1)) + "|"]
    lines += ["| " + " | ".join(row) + " |" for row in rows]
    return "\n".join(lines)


def ratio(value, base):
    return f"{value / base:.2f}×".replace(".", ",") if base else "-"


def summary(run):
    out = ["# Sonuç özeti", ""]
    out.append(f"Tur sayısı: {run.rounds}. Tüm değerler turların medyanıdır; parantez içi turlar arası en düşük-en yüksek.")
    out.append(f"Toplam ölçülen istek: {fmt_int(run.total('requests'))}, toplam hata: {fmt_int(run.total('errors'))}.")
    out.append("")

    if run.services:
        out += ["## Servis özellikleri", ""]
        out.append(table(["Servis", "Jar boyutu (MB)", "Açılış süresi (sn)", "Boşta RSS (MB)"], [
            [s["service"], fmt_num(int(s["jar_bytes"]) / 1e6, 1), s["startup_seconds"].replace(".", ","),
             s["idle_rss_mb"].replace(".", ",")] for s in run.services]))
        out.append("")

    out += ["## Mesaj boyutları (bayt)", ""]
    rows = []
    for scenario in run.scenarios:
        base = payload_of(run, "gRPC", scenario, "response_bytes")
        for protocol in run.protocols:
            response = payload_of(run, protocol, scenario, "response_bytes")
            rows.append([f"{scenario} / {protocol}", fmt_int(payload_of(run, protocol, scenario, "request_bytes")),
                         fmt_int(response), ratio(response, base)])
    out.append(table(["Senaryo / Protokol", "İstek gövdesi", "Yanıt gövdesi", "Yanıt, gRPC'ye göre"], rows))
    out.append("")

    protocols = run.protocols + run.extra
    for metric, title, digits in [("throughput_rps", "Azami verim, kapalı döngü (istek/sn)", 0),
                                  ("p50_ms", "p50 gecikme, kapalı döngü (ms)", 3),
                                  ("p99_ms", "p99 gecikme, kapalı döngü (ms)", 3),
                                  ("server_cpu_cores", "Sunucu CPU kullanımı, kapalı döngü (çekirdek)", 2),
                                  ("client_cpu_cores", "İstemci CPU kullanımı, kapalı döngü (çekirdek)", 2)]:
        out += [f"## {title}", ""]
        rows = []
        for scenario in run.scenarios:
            for concurrency in run.concurrencies:
                cells = [f"{scenario} / c={concurrency}"]
                for protocol in protocols:
                    value = run.median("closed-loop", protocol, scenario, metric, concurrency)
                    low, high = run.spread("closed-loop", protocol, scenario, metric, concurrency)
                    if digits == 0:
                        cells.append(f"{fmt_int(value)} ({fmt_int(low)}-{fmt_int(high)})")
                    else:
                        cells.append(f"{fmt_num(value, digits)} ({fmt_num(low, digits)}-{fmt_num(high, digits)})")
                rows.append(cells)
        out.append(table(["Senaryo / eşzamanlılık"] + protocols, rows))
        out.append("")

    # Derived from the closed-loop medians. The open-loop client figure is not used for this
    # because the pacing thread busy-waits and would be counted as client CPU.
    out += ["## İstek başına CPU süresi, kapalı döngü (mikrosaniye)", ""]
    rows = []
    for scenario in run.scenarios:
        for concurrency in run.concurrencies:
            cells = [f"{scenario} / c={concurrency}"]
            for column in ("server_cpu_cores", "client_cpu_cores"):
                for protocol in protocols:
                    cores = run.median("closed-loop", protocol, scenario, column, concurrency)
                    throughput = run.median("closed-loop", protocol, scenario, "throughput_rps", concurrency)
                    cells.append(fmt_num(cores / throughput * 1e6, 1))
            rows.append(cells)
    out.append(table(["Senaryo / eşzamanlılık"] + [f"Sunucu {p}" for p in protocols] + [f"İstemci {p}" for p in protocols], rows))
    out.append("")

    if any(r["mode"] == "open-loop" for r in run.rows):
        out += ["## Sabit yük altında (açık döngü)", ""]
        rows = []
        for scenario in run.scenarios:
            for protocol in protocols:
                get = lambda metric: run.median("open-loop", protocol, scenario, metric)  # noqa: E731
                rows.append([
                    f"{scenario} @ {fmt_int(run.open_rate(scenario))}/sn / {protocol}",
                    fmt_int(get("throughput_rps")), fmt_num(get("p50_ms"), 3), fmt_num(get("p95_ms"), 3),
                    fmt_num(get("p99_ms"), 3), fmt_num(get("p999_ms"), 3), fmt_num(get("server_cpu_cores"), 2),
                    fmt_num(cpu_ms_per_request(run, protocol, scenario) * 1000, 1),
                    fmt_int(get("server_rss_mb")), fmt_int(sum(run.values("open-loop", protocol, scenario, "errors")))])
        out.append(table(["Senaryo / Protokol", "Gerçekleşen istek/sn", "p50 ms", "p95 ms", "p99 ms", "p99,9 ms",
                          "Sunucu CPU (çekirdek)", "Sunucu CPU µs/istek", "Sunucu RSS (MB)",
                          "Hata"], rows))
        out.append("")

    pass


def main():
    run = Run(sys.argv[1] if len(sys.argv) > 1 else "results/latest")
    charts(run)
    summary(run)
    print(f"Wrote {run.dir / 'charts-blog'}")


if __name__ == "__main__":
    main()
