#!/usr/bin/env bash
set -euo pipefail

DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
JAR="${TLA2TOOLS_JAR:-/home/valentin/.local/share/tla/tla2tools.jar}"

if [ ! -f "$JAR" ]; then
    echo "TLA+ tools not found at $JAR" >&2
    echo "Set TLA2TOOLS_JAR to the tla2tools.jar path." >&2
    exit 2
fi

METADIR="$(mktemp -d "${TMPDIR:-/tmp}/tlc-metadir.XXXXXX")"
cleanup() { rm -rf "$METADIR"; }
trap cleanup EXIT

java -cp "$JAR" tlc2.TLC -workers 1 -cleanup \
    -metadir "$METADIR" \
    -config "$DIR/MicDictationMachine.cfg" \
    "$DIR/MicDictationMachine.tla"
