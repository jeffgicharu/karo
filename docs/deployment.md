# Deployment

How Karo runs in production, as a model rather than a machine. The reasons are in
[ADR 13](adr/0013-deployment-with-compose-and-a-forced-command.md) and
[ADR 8](adr/0008-single-public-hostname.md).

## The shape

- **One Linux host behind Cloudflare.** Cloudflare sits in front of the single public hostname; the host's
  reverse proxy is the only thing that accepts connections from outside, and it terminates TLS.
- **Containers bound to localhost.** Every Karo container runs under Docker Compose
  ([`infra/deploy/compose.yaml`](../infra/deploy/compose.yaml)). Only the gateway and the web container publish
  a port, and only on the loopback interface. The reverse proxy sends `/` and `/app/` to the web container, and
  `/api/`, `/oauth2/` and `/.well-known/` to the gateway. Everything else talks over the stack's private
  network.
- **PostgreSQL reachable only from that private network.** One database, with a schema and a login per service
  (ADR 7). No service can read another's schema.
- **Outbound calls** go to Safaricom's Daraja sandbox, Africa's Talking, the Claude API, the metrics endpoint
  and the container registry, and nowhere else.

## Shipping a release

1. A push to `main` runs CI: a secret scan of the history, the build and every test (against real PostgreSQL,
   Kafka and Redis in containers), the site and dashboard build, and the images, tagged with the commit SHA and
   pushed to the registry as `ghcr.io/jeffgicharu/karo/<image>`, packages owned by the repository.
2. The deploy job connects to the host over SSH with a key that can run one forced command. That command
   accepts only a commit SHA as its argument, and the deployment's secrets on stdin; it refuses anything else.
3. [`infra/deploy/deploy.sh`](../infra/deploy/deploy.sh) validates its input, pulls the images for that SHA,
   starts the new release, and waits for every service to report healthy. If the release does not become
   healthy, it starts the previous one again. Each service applies its own database migrations as it starts.
4. The job writes the live memory figures of every container to the run's summary.

## Secrets

Secrets live in two places only: GitHub Actions secrets, sent to the deploy command on stdin at each deploy,
and an environment file on the host, readable only by the account that runs the stack. None are in the
repository. A missing optional value switches its feature off and nothing else breaks.

| Name | Used for |
|---|---|
| `KARO_DARAJA_CALLBACK_TOKEN` | The secret in the M-Pesa callback URLs |
| `KARO_DARAJA_SHORT_CODE` | The sandbox paybill, if not the demo's default |
| `DARAJA_CONSUMER_KEY`, `DARAJA_CONSUMER_SECRET` | Registering the callback URLs with Daraja |
| `AT_API_KEY` | Sending text messages through Africa's Talking |
| `KARO_ANTHROPIC_KEY`, `KARO_ANTHROPIC_WORKSPACE_ID` | The optional AI matching assistant |
| `KARO_JWT_SIGNING_KEY` | The gateway's key for signing the short-lived tokens services trust |

The deploy key and the deploy target (host, port and host key) are Actions secrets, masked in logs and used
only by the deploy job. Each service's database password lives only in the host's environment file.

## Memory

Karo has a budget of 4 GB on a shared host, with PostgreSQL outside it. Every container has a hard limit;
together they come to 3.08 GB. Usage was measured under the demo's load; see
[`runbooks/capacity.md`](runbooks/capacity.md).

| Container | Limit | Measured |
|---|---|---|
| kafka | 768 MB | 455 MB |
| ledger | 704 MB | 365 MB |
| gateway | 448 MB | 280 MB |
| intake | 448 MB | 261 MB |
| notify | 384 MB | 162 MB |
| bank (simulator) | 288 MB | 155 MB |
| redis | 64 MB | 8 MB |
| web | 48 MB | 6 MB |
| **Total** | **3.08 GB** | **1.69 GB** |

The [engineering page](https://karo.jeffgicharu.com/engineering/) reads the limits from the compose file each
time the site is built.
