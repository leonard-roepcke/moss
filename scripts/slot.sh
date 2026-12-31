#!/usr/bin/env bash
set -uo pipefail
kind="$1"
shift
folder="${XDG_RUNTIME_DIR:-/tmp}/moss-slots"
mkdir -p "$folder"
while true; do
    for i in 1 2; do
        exec {lock}> "$folder/$kind-$i"
        if flock -n "$lock"; then
            "$@" {lock}>&-
            exit $?
        fi
        exec {lock}>&-
    done
    sleep 2
done
