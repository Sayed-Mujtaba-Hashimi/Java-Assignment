#!/usr/bin/env sh
set -eu
HOST="${1:-${SERVER_HOST:-localhost}}"
PORT="${2:-${SERVER_PORT:-5555}}"
exec java -jar client/target/client-1.0.0.jar "$HOST" "$PORT"
