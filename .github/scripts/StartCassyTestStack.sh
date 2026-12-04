#!/usr/bin/env bash
# Starts the Docker test stack (cassy-docker Core/DockerComposeTest.yml) for live e2e jobs.
# Pins both dependencies so a green client check proves a reproducible candidate.
set -eu

REVISIONS="$(dirname "$0")/../TestStackRevisions.json"
WORK="${RUNNER_TEMP:-/tmp}/cassy-stack"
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

clone_repo cassy-docker Docker docker
clone_repo cassy-backend CassyBackend backend

# Build the pinned source even on main: a mutable GHCR tag cannot identify this candidate.
docker build --quiet --label "org.opencontainers.image.revision=$ref" -f "$WORK/CassyBackend/deploy/docker/Dockerfile" -t cassy-api:candidate "$WORK/CassyBackend"
export CASSY_API_IMAGE=cassy-api:candidate
python3 - "$REVISIONS" "$WORK/Candidate.json" "$(docker image inspect --format '{{.Id}}' "$CASSY_API_IMAGE")" "$(git rev-parse HEAD)" <<'PY'
import json, sys
candidate = json.load(open(sys.argv[1]))
candidate.update(api_image_id=sys.argv[3], client_checkout=sys.argv[4])
with open(sys.argv[2], "w") as output:
    json.dump(candidate, output, indent=2)
print(json.dumps(candidate))
PY

CASSY_BACKEND_DIR="$WORK/CassyBackend" docker compose -f "$WORK/Docker/Core/DockerComposeTest.yml" up -d --wait --wait-timeout 300
docker compose -f "$WORK/Docker/Core/DockerComposeTest.yml" ps
curl -fsS http://127.0.0.1:18080/api/v1/health
echo
curl -fsS http://127.0.0.1:9101/health
echo
