#!/usr/bin/env bash
# Starts the pinned Cassy integration stack with Podman.
# Pins both dependencies so a green client check proves a reproducible candidate.
set -eu

REVISIONS="$(dirname "$0")/../TestStackRevisions.json"
WORK="${RUNNER_TEMP:-/tmp}/cassy-stack"
export CASSY_BACKEND_DIR="$WORK/CassyBackend"
export CASSY_API_IMAGE=localhost/cassy-api:candidate
compose_file="$WORK/Docker/Core/DockerComposeTest.yml"

compose() {
  podman-compose -p cassy-test -f "$compose_file" "$@"
}

case "${1:-start}" in
  logs|down)
    [ -f "$compose_file" ] || exit 0
    compose "$@"
    exit
    ;;
  start) ;;
  *) echo "Usage: $0 [start|logs|down]" >&2; exit 2 ;;
esac
if ! command -v podman >/dev/null || ! command -v podman-compose >/dev/null; then
  if [ "${CI:-}" != true ]; then
    echo "Install Podman and podman-compose in WSL before starting the test stack." >&2
    exit 1
  fi
  sudo apt-get update -qq
  sudo apt-get install -y -qq podman podman-compose
fi
mkdir -p "$WORK"

clone_repo() {
  repo="$1"
  dir="$WORK/$2"
  ref="$(python3 -c 'import json,re,sys; v=json.load(open(sys.argv[1]))[sys.argv[2]]; assert re.fullmatch("[0-9a-f]{40}", v); print(v)' "$REVISIONS" "$3")"
  echo "$repo @ $ref"
  git init --quiet "$dir"
  git -C "$dir" remote add origin "https://github.com/s9mcqytn4y-sys/$repo.git"
  git -C "$dir" fetch --quiet --depth 1 origin "$ref"
  git -C "$dir" checkout --quiet --detach FETCH_HEAD
  test "$(git -C "$dir" rev-parse HEAD)" = "$ref"
}

local_checkout=false
if [ -n "${CASSY_TEST_WORKSPACE:-}" ]; then
  [ "${CI:-}" != true ] || { echo "CI requires pinned checkouts." >&2; exit 1; }
  ln -sfnT "$CASSY_TEST_WORKSPACE/Docker" "$WORK/Docker"
  ln -sfnT "$CASSY_TEST_WORKSPACE/CassyBackend" "$WORK/CassyBackend"
  ref="$(git -C "$WORK/CassyBackend" rev-parse HEAD)"
  local_checkout=true
else
  clone_repo cassy-podman Docker docker
  clone_repo cassy-backend CassyBackend backend
fi

# Build the pinned source even on main: a mutable GHCR tag cannot identify this candidate.
build_file="$WORK/CassyBackend/deploy/Containerfile"
podman build --quiet --format oci --label "org.opencontainers.image.revision=$ref" -f "$build_file" -t "$CASSY_API_IMAGE" "$WORK/CassyBackend"
python3 - "$REVISIONS" "$WORK/Candidate.json" "$(podman image inspect --format '{{.Id}}' "$CASSY_API_IMAGE")" "$(git rev-parse HEAD)" "$local_checkout" <<'PY'
import json, sys
candidate = json.load(open(sys.argv[1]))
candidate.update(api_image_id=sys.argv[3], client_checkout=sys.argv[4], local_checkout=sys.argv[5] == "true")
if candidate["local_checkout"]:
    candidate.pop("backend")
    candidate.pop("docker")
with open(sys.argv[2], "w") as output:
    json.dump(candidate, output, indent=2)
print(json.dumps(candidate))
PY

# Older Compose providers do not enforce completion dependencies or implement --wait.
wait_for() {
  for _ in $(seq 1 100); do
    if "$@" >/dev/null 2>&1; then
      return
    fi
    sleep 2
  done
  echo "Timed out waiting for a test service: $*" >&2
  compose logs
  return 1
}
compose up -d --no-deps postgres redis escpos-sink midtrans-stub
wait_for podman exec cassy-test_postgres_1 pg_isready -h 127.0.0.1 -U cassy_migrator -d cassy_test
wait_for podman exec cassy-test_redis_1 redis-cli ping
wait_for curl -fsS http://127.0.0.1:9200/_stub/health
wait_for curl -fsS http://127.0.0.1:9101/health
compose up -d --no-deps migrate
if [ "$(podman wait cassy-test_migrate_1)" != 0 ]; then
  podman logs cassy-test_migrate_1
  exit 1
fi
compose up -d --no-deps api
wait_for podman exec cassy-test_api_1 curl -fsS http://127.0.0.1:8080/health/ready
compose up -d --no-deps toxiproxy nginx print-agent
wait_for curl -fsS http://127.0.0.1:18080/api/v1/health
wait_for curl -fsS http://127.0.0.1:18090/nginx-health
wait_for curl -fsS http://127.0.0.1:18090/api/v1/public/stores/e2e-kasir/catalog
wait_for curl -fsS http://127.0.0.1:18090/api/v1/public/stores/e2e-kasir/cms
compose ps
