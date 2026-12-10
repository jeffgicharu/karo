"""Turns a term-start rush run into the figures the engineering page shows.

Reads k6's summary, then asks the local database how many of the run's payments intake stored, how many the
ledger booked, and how long each took to get from one to the other. Run it from the repository root after
`k6 run load/term-start-rush.js`, against the same local stack:

    python3 load/report.py

It writes web/site/src/data/engineering/load-test.json.
"""

import json
import os
import platform
import subprocess
import time
from datetime import datetime, timezone

SUMMARY = "load/results/term-start-rush.json"
OUTPUT = "web/site/src/data/engineering/load-test.json"
CONTAINER = os.environ.get("KARO_DB_CONTAINER", "karo-dev-postgres-1")


def sql(query: str) -> list[list[str]]:
    result = subprocess.run(
        ["docker", "exec", "-i", CONTAINER, "psql", "-U", "karo_admin", "-d", "karo", "-At", "-F", "\t"],
        input=query,
        capture_output=True,
        text=True,
        check=True,
    )
    return [line.split("\t") for line in result.stdout.strip().splitlines() if line]


def counts(prefix: str) -> tuple[int, int]:
    rows = sql(f"""
        select (select count(*) from karo_intake.received_payment where external_reference like '{prefix}%'),
               (select count(*) from karo_ledger.payment where external_reference like '{prefix}%');
    """)
    return int(rows[0][0]), int(rows[0][1])


def machine() -> dict:
    model = "unknown"
    with open("/proc/cpuinfo") as cpu:
        for line in cpu:
            if line.startswith("model name"):
                model = line.split(":", 1)[1].strip()
                break
    with open("/proc/meminfo") as memory:
        total_kb = int(memory.readline().split()[1])
    return {
        "cpu": model,
        "cores": os.cpu_count(),
        "memoryGb": round(total_kb / 1024 / 1024),
        "os": platform.system() + " " + platform.release().split("-")[0],
    }


def main() -> None:
    with open(SUMMARY) as file:
        summary = json.load(file)
    run = summary["run"]
    prefix = "L" + run
    metrics = summary["metrics"]

    # Wait for the ledger to catch up with intake: Kafka delivers what intake announced.
    previous = -1
    for _ in range(60):
        stored, booked = counts(prefix)
        if booked == stored or booked == previous:
            break
        previous = booked
        time.sleep(3)
    stored, booked = counts(prefix)

    row = sql(f"""
        with run as (
            select i.received_at as accepted_at, p.received_at as booked_at, p.id
            from karo_intake.received_payment i
            join karo_ledger.payment p on p.external_reference = i.external_reference
            where i.external_reference like '{prefix}%')
        select percentile_cont(0.5) within group (order by extract(epoch from booked_at - accepted_at) * 1000),
               percentile_cont(0.95) within group (order by extract(epoch from booked_at - accepted_at) * 1000),
               percentile_cont(0.99) within group (order by extract(epoch from booked_at - accepted_at) * 1000),
               max(extract(epoch from booked_at - accepted_at) * 1000),
               (select count(*) from karo_ledger.payment_allocation a join run r on r.id = a.payment_id),
               extract(epoch from max(booked_at) - min(accepted_at)),
               extract(epoch from max(accepted_at) - min(accepted_at)),
               extract(epoch from max(booked_at) - min(booked_at)),
               extract(epoch from max(booked_at) - max(accepted_at)),
               (select count(distinct external_reference) from karo_ledger.payment where external_reference like '{prefix}%')
        from run;
    """)[0]
    commit = subprocess.run(["git", "rev-parse", "--short", "HEAD"], capture_output=True, text=True).stdout.strip()

    confirm = metrics["confirm_duration"]["values"]
    report = {
        "ranAt": datetime.now(timezone.utc).isoformat(timespec="seconds"),
        "commit": commit,
        "scenario": "Term-start rush: M-Pesa validation and confirmation callbacks through the gateway, "
        "ramping from 5 to 100 payments a second over two minutes, holding 100 a second for a minute",
        "machine": machine(),
        "payments": int(metrics["iterations"]["values"]["count"]),
        "peakPerSecond": 100,
        "failedRequestsPercent": round(metrics["http_req_failed"]["values"]["rate"] * 100, 3),
        "confirmationMs": {key: round(confirm[source], 1) for key, source in
                           [("p50", "med"), ("p95", "p(95)"), ("p99", "p(99)"), ("max", "max")]},
        "storedByIntake": stored,
        "bookedByLedger": booked,
        "appliedAutomatically": int(row[4]),
        "acceptedToBookedMs": {key: round(float(value), 0) for key, value in
                               zip(["p50", "p95", "p99", "max"], row[0:4])},
        "secondsUntilLastBooked": round(float(row[5]), 1),
        "sendingSeconds": round(float(row[6]), 1),
        "acceptedPerSecond": round(stored / float(row[6]), 1),
        "bookedPerSecond": round(booked / float(row[7]), 1),
        "catchUpSeconds": round(float(row[8]), 1),
        "bookedTwice": booked - int(row[9]),
    }
    os.makedirs(os.path.dirname(OUTPUT), exist_ok=True)
    with open(OUTPUT, "w") as file:
        json.dump(report, file, indent=2)
        file.write("\n")
    print(json.dumps(report, indent=2))


if __name__ == "__main__":
    main()
