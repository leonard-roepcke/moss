#!/usr/bin/env bash
set -euo pipefail
kind="$1"
shift
folder="${XDG_RUNTIME_DIR:-/tmp}/moss-slots"
mkdir -p "$folder"
exec flock -o "$folder/$kind-1" "$@"
