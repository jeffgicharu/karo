# Capacity

Karo's production budget is **4 GB of memory** for everything it runs: the broker, Redis, every service and
the simulator. PostgreSQL runs on the host and is outside the budget. The server has 12 GB and is shared with
other projects.

Every container has a hard memory limit (`mem_limit` in `infra/deploy/compose.yaml`). After each deploy, CI
runs `deploy.sh status` on the server and writes container memory into the deploy job's summary, so changes
in usage show up release by release.

## Measured on the server

10 December 2026, after the release that added sign-in. All containers idle and healthy:

| Container | Used | Limit | Heap (`-Xmx`) |
|---|---|---|---|
| kafka | 395 MB | 640 MB | 384 MB |
| gateway | 273 MB | 448 MB | 224 MB |
| ledger | 244 MB | 512 MB | 256 MB |
| intake | 235 MB | 448 MB | 224 MB |
| notify | 154 MB | 320 MB | 160 MB |
| web | 7 MB | 48 MB | n/a |
| redis | 6 MB | 64 MB | n/a |
| **Total** | **1.31 GB** | **2.48 GB** | |

The whole server was using 2.0 GB of 11 GB, with a load average of about 0.8.

## How the JVMs are sized

- Every service runs SerialGC. Its footprint is the smallest, and at these heap sizes its pauses are a few
  milliseconds.
- Heaps are fixed per service in the compose file. The container limit leaves room for metaspace (capped at
  112–176 MB), the code cache (64 MB) and thread stacks (512 KB each; most work runs on virtual threads).
- `-XX:+ExitOnOutOfMemoryError` makes a service exit, and Docker restart it, rather than limp on after an
  out-of-memory error.
- Kafka runs the JVM image with a 384 MB heap. Its health check is a port probe, because a Kafka CLI tool
  would start a second JVM inside the same limit.

## Headroom

About 2.7 GB of the budget is free at idle. Planned additions:

- the payment simulator (about 300 MB);
- burst usage under the term-start load test, when heaps fill and Kafka's page cache grows.

The gateway and Kafka sit closest to their limits, at about 61% of them. Watch them first if limits are
tightened.

## If memory runs short

In order of preference:

1. Lower heaps where measured usage leaves room. Services idle well below their `-Xmx`.
2. Move `notify` into `ledger`'s JVM as a module. That saves about 150 MB, at the cost of the separate
   failure domain for slow SMS providers.
3. Replace Kafka with RabbitMQ (about 100–150 MB instead of about 400 MB). ADR 5 describes this fallback
   and what replay would cost.
