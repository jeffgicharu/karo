#!/usr/bin/env bash
# Builds every Karo image from jars that Gradle has already built (./gradlew bootJar).
# Usage: infra/deploy/build-images.sh <tag> [--push]
set -euo pipefail
cd "$(dirname "$0")/../.."

tag=${1:?usage: build-images.sh <tag> [--push]}
push=${2:-}
# Images live under the repository's own name, ghcr.io/jeffgicharu/karo/<image>, so the packages belong to it.
prefix=ghcr.io/jeffgicharu/karo

for service in gateway intake ledger notify; do
  docker build --quiet \
    --file infra/docker/service.Dockerfile \
    --build-arg "JAR=services/$service/build/libs/$service.jar" \
    --tag "$prefix/$service:$tag" .
done
docker build --quiet \
  --file infra/docker/service.Dockerfile \
  --build-arg "JAR=simulators/bank/build/libs/bank.jar" \
  --tag "$prefix/bank-simulator:$tag" .
docker build --quiet --file infra/docker/deploy-bundle.Dockerfile --tag "$prefix/deploy:$tag" .
if [[ -d web/dist ]]; then
  docker build --quiet --file infra/docker/web.Dockerfile --tag "$prefix/web:$tag" .
fi

if [[ $push == --push ]]; then
  for image in gateway intake ledger notify bank-simulator deploy web; do
    if docker image inspect "$prefix/$image:$tag" >/dev/null 2>&1; then
      docker push --quiet "$prefix/$image:$tag"
    fi
  done
fi
