# Capacity

Karo's production budget is **4 GB of memory** for everything it runs: the broker, Redis, every service and
the simulator. PostgreSQL runs on the host and is outside the budget. The server has 12 GB and is shared with
other projects.

Every container has a hard memory limit (`mem_limit` in `infra/deploy/compose.yaml`). After each deploy, CI
runs `deploy.sh status` on the server and writes container memory into the deploy job's summary, so changes
in usage show up release by release.

## Measured on the server

10 December 2026, after the release that added AI matching, with all eight containers healthy:

| Container | Used | Limit | Heap (`-Xmx`) |
|---|---|---|---|
| kafka | 455 MB | 768 MB | 384 MB |
| ledger | 365 MB | 704 MB | 256 MB |
| gateway | 280 MB | 448 MB | 224 MB |
| intake | 261 MB | 448 MB | 224 MB |
| notify | 162 MB | 384 MB | 160 MB |
| bank (simulator) | 155 MB | 288 MB | 128 MB |
| redis | 8 MB | 64 MB | n/a |
| web | 6 MB | 48 MB | n/a |
| **Total** | **1.69 GB** | **3.08 GB** | |

The whole server was at 2.4 GB of 11 GB.

Limits were raised the same day: the ledger and Kafka were at 71% of their old limits (512 and 640 MB). The
ledger's heap, metaspace and code cache alone can reach about 500 MB, and the simulator and load test still
to come will add pressure. Notify went from 320 to 384 MB when it gained a database and a Kafka consumer.
Kafka's retention (7 days, 64 MB segments) is held on disk and in page cache, which the kernel can reclaim,
so it does not count against the limit the way the heap does.

The ledger's class metadata grows with what it does. Measured on a running ledger after serving the
dashboard's GraphQL reads, PDF receipts and Excel exports: 154 MB of metaspace and 51 MB of compiled code. The
Anthropic SDK adds about 13 MB more once AI matching is in use (measured in a test JVM: 133 MB to 147 MB after
one real call). The ledger's metaspace cap is therefore 224 MB, with its container at 704 MB.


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
