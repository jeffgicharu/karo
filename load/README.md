# Load tests

`term-start-rush.js` is the first morning of term: M-Pesa C2B validation and confirmation callbacks through
the gateway, ramping from 5 to 100 payments a second over two minutes and holding 100 a second for a minute.
Most payments carry a demo student's admission number and their guardian's hashed phone; about one in seven is
typed "fees" and goes to the bursar's queue.

Run it against a local stack (or a staging copy), never against production, which shares its server with other
services:

```sh
docker compose -f infra/compose/compose.yaml up -d --wait
# Start the gateway, intake and the ledger, the ledger with SPRING_PROFILES_ACTIVE=demo and
# KARO_DEMO_SIMULATOR_FEED=true, so the script can read the demo families' admission numbers.
k6 run load/term-start-rush.js
python3 load/report.py
```

`report.py` waits for the ledger to catch up, then works out from the database how many of the run's payments
intake stored and the ledger booked, how fast, and how long it took to clear the queue. It writes
`web/site/src/data/engineering/load-test.json`, which the engineering page shows. Raw k6 output goes to
`load/results/`, which is not committed.

The script's thresholds fail the run if more than 1% of requests fail or if the 95th percentile of Safaricom's
wait for "Accepted" goes over 500 ms.
