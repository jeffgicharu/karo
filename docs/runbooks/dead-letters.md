# Dead letters

A Kafka record that a consumer cannot process is retried with exponential backoff: 5 attempts, starting at
0.5 seconds and capped at 10 seconds between tries. If it still fails, it is copied to the topic's
dead-letter topic, `<topic>.dlt`, on the same partition. The failure is recorded in its headers, and the
consumer moves on.

Records that can never succeed, such as missing Karo headers or a payload that does not parse, skip the
retries and go straight to the dead-letter topic.

Nothing in a dead-letter topic is lost or applied. It waits until someone decides what to do.

## See what is waiting

Each service that consumes events exposes a `deadletters` actuator endpoint on the private network. On the
server:

```bash
docker exec karo-ledger-1 wget -qO- http://127.0.0.1:8080/actuator/deadletters
```

The answer lists every dead-letter topic with the number of records not yet replayed:

```json
{"payments.received.v1.dlt": 3}
```

To read the records and their failure headers:

```bash
docker exec karo-kafka-1 /opt/kafka/bin/kafka-console-consumer.sh \
  --bootstrap-server localhost:9092 --topic payments.received.v1.dlt --from-beginning \
  --property print.headers=true --property print.key=true --timeout-ms 5000
```

The `kafka_dlt-exception-message` and `kafka_dlt-exception-stacktrace` headers say why each record failed.
Note that the console consumer starts a second JVM inside Kafka's memory limit. Use it briefly.

## Fix, then replay

1. Find the cause in the headers and the service's logs, and fix it. Typical causes:
   - a bug, fixed by deploying the correction;
   - a dependency that was down, and is back;
   - bad data, corrected at the source.
2. Replay:

   ```bash
   docker exec karo-ledger-1 wget -qO- --header='Content-Type: application/json' --post-data='{}' \
     http://127.0.0.1:8080/actuator/deadletters/payments.received.v1.dlt
   ```

   The answer says how many records were sent back:
   `{"topic":"payments.received.v1.dlt","replayedTo":"payments.received.v1","replayed":3}`

Replay sends each waiting record back to its original topic with its key, value and Karo headers (event ID,
type, version), plus a `karo-replayed-at` header. It remembers how far it got, using the consumer group
`karo-dead-letter-replay`, so running it again sends nothing twice.

Replaying is always safe: consumers de-duplicate by event ID, so a record that succeeded on a later retry is
skipped. A record that fails again goes back to the dead-letter topic, and the count shows it.

## Never

- Never delete a dead-letter topic or reset its offsets to make a number go down. Each record is a payment
  or a message that did not happen.
- Never edit a record's value by hand. If the data was wrong, fix it at the source and let the source send it
  again.
