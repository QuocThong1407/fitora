#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
BASE_URL="${BASE_URL:-http://127.0.0.1:8082}"
SCENARIO="${SCENARIO:-smoke}"
MODE="${MODE:-mixed}"
DISTINCT_USERS="${DISTINCT_USERS:-25}"
RATE_RPS="${RATE_RPS:-5}"
DURATION="${DURATION:-60s}"
OVERLOAD_VUS="${OVERLOAD_VUS:-30}"
DOCKER_NETWORK="${DOCKER_NETWORK:-}"
SUMMARY_EXPORT="${SUMMARY_EXPORT:-}"

DOCKER_ARGS=(
  run --rm
  -v "${SCRIPT_DIR}:/scripts:ro"
  -e "BASE_URL=${BASE_URL}"
  -e "SCENARIO=${SCENARIO}"
  -e "MODE=${MODE}"
  -e "DISTINCT_USERS=${DISTINCT_USERS}"
  -e "RATE_RPS=${RATE_RPS}"
  -e "DURATION=${DURATION}"
  -e "OVERLOAD_VUS=${OVERLOAD_VUS}"
)

if [[ -n "${DOCKER_NETWORK}" ]]; then
  DOCKER_ARGS+=(--network "${DOCKER_NETWORK}")
else
  DOCKER_ARGS+=(--network host)
fi

if [[ -n "${SUMMARY_EXPORT}" ]]; then
  EXPORT_DIR="$(dirname "${SUMMARY_EXPORT}")"
  EXPORT_NAME="$(basename "${SUMMARY_EXPORT}")"
  mkdir -p "${EXPORT_DIR}"
  DOCKER_ARGS+=(-v "$(cd "${EXPORT_DIR}" && pwd):/out")
  DOCKER_ARGS+=(grafana/k6:0.57.0 run "--summary-export=/out/${EXPORT_NAME}" /scripts/chat-workload.js)
else
  DOCKER_ARGS+=(grafana/k6:0.57.0 run /scripts/chat-workload.js)
fi

docker "${DOCKER_ARGS[@]}"
