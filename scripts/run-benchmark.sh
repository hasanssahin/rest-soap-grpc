#!/usr/bin/env bash
#
# Starts the three services with identical JVM settings, runs the benchmark against them and
# shuts everything down again.
#
#   scripts/run-benchmark.sh [output-dir] [extra benchmark options...]
#
# Examples:
#   scripts/run-benchmark.sh                                  # full run -> results/latest
#   scripts/run-benchmark.sh results/smoke --rounds=1 --duration=3 --warmup=1 --global-warmup=3
#
# Environment:
#   SERVER_JVM_OPTS   JVM options for each service   (default: -Xms2g -Xmx2g)
#   CLIENT_JVM_OPTS   JVM options for the load generator (default: -Xms4g -Xmx4g)
#   SKIP_BUILD=1      reuse the jars in */target instead of rebuilding
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

OUT="${1:-results/latest}"
[ $# -gt 0 ] && shift
SERVER_JVM_OPTS="${SERVER_JVM_OPTS:--Xms2g -Xmx2g}"
CLIENT_JVM_OPTS="${CLIENT_JVM_OPTS:--Xms4g -Xmx4g}"

if [ -n "${JAVA_HOME:-}" ]; then JAVA="$JAVA_HOME/bin/java"; else JAVA="java"; fi

if [ -z "${SKIP_BUILD:-}" ]; then
  echo ">> Building"
  ./mvnw -q -DskipTests package
fi

mkdir -p "$OUT"
PIDS=()
cleanup() {
  for pid in "${PIDS[@]:-}"; do
    [ -n "$pid" ] && kill "$pid" 2>/dev/null || true
  done
  wait 2>/dev/null || true
}
trap cleanup EXIT

wait_for_port() {
  local port=$1
  for _ in $(seq 1 120); do
    if nc -z localhost "$port" 2>/dev/null; then return 0; fi
    sleep 0.25
  done
  echo "Port $port did not open in time" >&2
  return 1
}

start_service() {
  local name=$1 port=$2
  # shellcheck disable=SC2086
  "$JAVA" $SERVER_JVM_OPTS -jar "$name-service/target/$name-service-1.0.0.jar" > "$OUT/$name-service.log" 2>&1 &
  local pid=$!
  PIDS+=("$pid")
  wait_for_port "$port"
  eval "PID_$name=$pid"
}

echo ">> Starting services ($SERVER_JVM_OPTS)"
start_service rest 8081
start_service soap 8082
start_service grpc 9090
sleep 2

{
  echo "date: $(date -u +%Y-%m-%dT%H:%M:%SZ)"
  echo "os: $(uname -srm)"
  if command -v sw_vers >/dev/null; then echo "macos: $(sw_vers -productVersion)"; fi
  if command -v sysctl >/dev/null; then
    echo "cpu: $(sysctl -n machdep.cpu.brand_string 2>/dev/null || true)"
    echo "logical_cpus: $(sysctl -n hw.ncpu 2>/dev/null || true)"
    for level in 0 1; do
      level_name=$(sysctl -n "hw.perflevel$level.name" 2>/dev/null || true)
      level_cpus=$(sysctl -n "hw.perflevel$level.physicalcpu" 2>/dev/null || true)
      [ -n "$level_cpus" ] && echo "cores_perflevel$level: $level_cpus ${level_name:+($level_name)}"
    done
    echo "memory_bytes: $(sysctl -n hw.memsize 2>/dev/null || true)"
  fi
  echo "java: $("$JAVA" -version 2>&1 | head -1)"
  echo "server_jvm_opts: $SERVER_JVM_OPTS"
  echo "client_jvm_opts: $CLIENT_JVM_OPTS"
  echo "benchmark_args: $*"
} > "$OUT/environment.txt"

{
  echo "service,jar_bytes,startup_seconds,idle_rss_mb"
  for name in rest soap grpc; do
    pid_var="PID_$name"
    jar="$name-service/target/$name-service-1.0.0.jar"
    startup=$(sed -n 's/.*Started .* in \([0-9.]*\) seconds.*/\1/p' "$OUT/$name-service.log" | head -1)
    rss_kb=$(ps -o rss= -p "${!pid_var}" | tr -d ' ')
    rss_mb=$(echo "$rss_kb" | awk '{printf "%.1f", $1 / 1024}')
    jar_bytes=$(wc -c < "$jar" | tr -d ' ')
    echo "$name,$jar_bytes,${startup:-},$rss_mb"
  done
} > "$OUT/services.csv"

echo ">> Running benchmark -> $OUT"
# shellcheck disable=SC2086
"$JAVA" $CLIENT_JVM_OPTS -jar benchmark/target/benchmark-1.0.0.jar \
  --out="$OUT" \
  --pids="rest=$PID_rest,soap=$PID_soap,grpc=$PID_grpc" \
  "$@" | tee "$OUT/benchmark.log"
