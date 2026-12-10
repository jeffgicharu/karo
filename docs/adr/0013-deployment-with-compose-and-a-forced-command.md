# 13. Deploying with Docker Compose through a forced-command SSH key

- Status: accepted
- Date: 2026-12-10

## Context

Production is a single shared server that Karo does not administer. Releases must be repeatable, roll back
by themselves when unhealthy, and give CI as little power on the server as possible. The repository is
private while it is being built.

## Decision

- CI builds one image per service, the web image, and a small **bundle image** holding the production
  `compose.yaml`. All are tagged with the commit SHA and pushed to GitHub's container registry.
- CI reaches the server over SSH with a key whose only permitted command is `/srv/karo/deploy.sh`.
  - The script accepts exactly `deploy <sha>`.
  - It reads secrets from stdin, never arguments, and checks each name against an allow-list.
  - It logs in to the registry with the workflow's short-lived token, then logs out.
- The script copies the compose file out of the bundle image for that SHA. The server always runs the
  compose file that was reviewed with the code.
- `docker compose up --wait` waits for every health check. If the release does not become healthy, the
  previous release is started again and the deploy fails.
- Every container has a memory limit and publishes ports only on `127.0.0.1`. Each service gets only the
  secrets it needs.

## Alternatives considered

- **Kubernetes on the server (k3s).** Closer to what large teams run, but its control plane costs memory
  the 4 GB budget cannot spare. Kubernetes is covered instead by a Helm chart in the repository, deployed
  to a throwaway cluster in CI.
- **Copying files and running commands over an unrestricted SSH key.** Simpler, but a leaked key would be
  a shell on a shared server.
- **Pulling the compose file from the repository at deploy time.** That needs a repository credential on
  the server; the bundle image needs only the registry token that is already there for the deploy.

## Consequences

- Membership of the `docker` group is effectively root on the host. The forced command narrows what the
  CI key can ask for, but the script and the images it runs are part of the trusted base.
- Rolling back to an older release is a re-deploy of that release's SHA.
