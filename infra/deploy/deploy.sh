#!/usr/bin/env bash
# Deploys one Karo release on the production server.
#
# Installed as /srv/karo/deploy.sh (owned by root, readable and executable by the karo user) and set as
# the forced command of the CI deploy key, so running it is the only thing that key can do.
#
# CI calls:   ssh karo@<server> deploy <40-character git SHA>  < secrets
#             ssh karo@<server> status       (read-only: containers, health and memory)
#
# stdin carries KEY=VALUE lines, one per line. GHCR_USER and GHCR_TOKEN are required: a short-lived
# token the workflow uses to pull the release's images. Every other key must be on the allow-list
# below. Secrets come on stdin, never as arguments, because arguments show up in ps and in logs.
#
# What it does:
#   1. Checks the requested tag, and reads and checks the secrets.
#   2. Writes the application secrets to /srv/karo/secrets.env (mode 600).
#   3. Pulls the release bundle image and copies out its compose file.
#   4. Starts the release with docker compose and waits for every health check.
#   5. If the release does not become healthy, starts the previous release again and exits non-zero.
#   6. Keeps the five newest releases and removes Karo images older than a week.
set -Eeuo pipefail
umask 077

readonly KARO_HOME=/srv/karo
readonly RELEASES="$KARO_HOME/releases"
readonly CURRENT="$KARO_HOME/current"
readonly SERVER_ENV="$KARO_HOME/.env"
readonly SECRETS_ENV="$KARO_HOME/secrets.env"
readonly REGISTRY=ghcr.io
readonly IMAGE_PREFIX=ghcr.io/jeffgicharu/karo
readonly PROJECT=karo
readonly KEEP_RELEASES=5

# Application secrets CI may send. Anything else on stdin is refused.
readonly ALLOWED_SECRETS=(
  KARO_DARAJA_CALLBACK_TOKEN
  DARAJA_CONSUMER_KEY
  DARAJA_CONSUMER_SECRET
  DARAJA_PASSKEY
  KARO_ANTHROPIC_KEY
  KARO_ANTHROPIC_WORKSPACE_ID
  AT_API_KEY
  GRAFANA_OTLP_ENDPOINT
  GRAFANA_OTLP_TOKEN
  GRAFANA_INSTANCE_ID
  KARO_JWT_SIGNING_KEY
  KARO_DEMO_MPESA_SHORT_CODE
)

log() { printf '%s deploy: %s\n' "$(date -u +%Y-%m-%dT%H:%M:%SZ)" "$*" >&2; }
die() {
  log "error: $*"
  exit 1
}

is_allowed() {
  local name=$1 allowed
  for allowed in "${ALLOWED_SECRETS[@]}"; do
    [[ $name == "$allowed" ]] && return 0
  done
  return 1
}

# 1. The command and its single argument.
read -r -a words <<<"${SSH_ORIGINAL_COMMAND:-$*}"

if [[ ${#words[@]} -eq 1 && ${words[0]} == status ]]; then
  # Read-only report for capacity tracking. Touches only Karo's containers.
  docker ps --filter "label=com.docker.compose.project=$PROJECT" --format '{{.Names}}\t{{.Status}}'
  echo
  mapfile -t containers < <(docker ps --quiet --filter "label=com.docker.compose.project=$PROJECT")
  ((${#containers[@]})) || exit 0
  docker stats --no-stream --format '{{.Name}}\t{{.MemUsage}}\t{{.MemPerc}}\t{{.CPUPerc}}' "${containers[@]}"
  exit 0
fi

[[ ${#words[@]} -eq 2 && ${words[0]} == deploy ]] || die "usage: deploy <40-character git SHA> | status"
readonly TAG=${words[1]}
[[ $TAG =~ ^[0-9a-f]{40}$ ]] || die "the release tag must be a 40-character lowercase git SHA"

ghcr_user=""
ghcr_token=""
declare -A secrets=()
while IFS= read -r line || [[ -n $line ]]; do
  [[ -z $line ]] && continue
  [[ $line == *=* ]] || die "stdin lines must be KEY=VALUE"
  name=${line%%=*}
  value=${line#*=}
  [[ $name =~ ^[A-Z][A-Z0-9_]{0,63}$ ]] || die "invalid secret name"
  # Values are written single-quoted for compose, so a quote or control character could break out.
  [[ $value != *"'"* && ! $value =~ [[:cntrl:]] ]] || die "secret $name contains a character that is not allowed"
  case $name in
    GHCR_USER) ghcr_user=$value ;;
    GHCR_TOKEN) ghcr_token=$value ;;
    *)
      is_allowed "$name" || die "secret $name is not on the allow-list"
      secrets[$name]=$value
      ;;
  esac
done
[[ $ghcr_user =~ ^[A-Za-z0-9-]{1,39}$ ]] || die "GHCR_USER is missing or invalid"
[[ -n $ghcr_token ]] || die "GHCR_TOKEN is missing"
[[ -r $SERVER_ENV ]] || die "$SERVER_ENV is missing"

# One deploy at a time, even if CI's own concurrency control is bypassed.
exec 9>"$KARO_HOME/.deploy.lock"
flock --nonblock 9 || die "another deploy is running"

log "deploying release $TAG"

# 2. Application secrets. Written to a temporary file first so a failed deploy never leaves half a file.
tmp_secrets=$(mktemp "$KARO_HOME/.secrets.env.XXXXXX")
trap 'rm -f "$tmp_secrets"' EXIT
for name in "${!secrets[@]}"; do
  printf "%s='%s'\n" "$name" "${secrets[$name]}" >>"$tmp_secrets"
done
if [[ -f $SECRETS_ENV ]]; then
  # Keep secrets CI did not send this time (for example ones added by hand on the server).
  while IFS= read -r line; do
    name=${line%%=*}
    [[ -n ${secrets[$name]+set} ]] || printf '%s\n' "$line" >>"$tmp_secrets"
  done <"$SECRETS_ENV"
fi
mv "$tmp_secrets" "$SECRETS_ENV"

# 3. The release bundle.
printf '%s' "$ghcr_token" | docker login "$REGISTRY" --username "$ghcr_user" --password-stdin >/dev/null
trap 'docker logout "$REGISTRY" >/dev/null 2>&1 || true; rm -f "$tmp_secrets"' EXIT

release="$RELEASES/$TAG"
mkdir -p "$release"
docker pull --quiet "$IMAGE_PREFIX/deploy:$TAG" >/dev/null
container=$(docker create "$IMAGE_PREFIX/deploy:$TAG" bundle)
docker cp "$container:/bundle/." "$release/"
docker rm "$container" >/dev/null
[[ -f $release/compose.yaml ]] || die "the release bundle has no compose.yaml"

compose() {
  local dir=$1 version=$2
  shift 2
  KARO_VERSION=$version docker compose \
    --project-name "$PROJECT" \
    --project-directory "$dir" \
    --file "$dir/compose.yaml" \
    --env-file "$SERVER_ENV" \
    --env-file "$SECRETS_ENV" \
    "$@"
}

# 4. Start the release.
compose "$release" "$TAG" pull --quiet
if compose "$release" "$TAG" up --detach --wait --wait-timeout 300 --remove-orphans; then
  ln -sfn "$release" "$CURRENT"
  log "release $TAG is healthy"
else
  # 5. Roll back.
  log "release $TAG did not become healthy"
  compose "$release" "$TAG" ps --all >&2 || true
  if [[ -L $CURRENT ]]; then
    previous=$(readlink -f "$CURRENT")
    previous_tag=$(basename "$previous")
    log "starting previous release $previous_tag again"
    compose "$previous" "$previous_tag" up --detach --wait --wait-timeout 300 --remove-orphans ||
      log "the previous release did not become healthy either"
  fi
  exit 1
fi

# 6. Housekeeping. Only Karo's own releases and images are touched; the server is shared.
# Release directories are named by validated git SHAs, so ls output is safe to parse here.
# shellcheck disable=SC2012
mapfile -t old_releases < <(ls -1t "$RELEASES" | tail -n +$((KEEP_RELEASES + 1)))
for old in "${old_releases[@]}"; do
  [[ $old =~ ^[0-9a-f]{40}$ ]] && rm -rf "${RELEASES:?}/$old"
done
docker image prune --all --force --filter "label=dev.jeffgicharu.karo" --filter "until=168h" >/dev/null || true

log "done"
