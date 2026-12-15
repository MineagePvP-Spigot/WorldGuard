#!/usr/bin/env bash
set -euo pipefail
if [[ $# != 4 ]]; then
    echo "Usage: JAVA_HOME=/path/to/jdk8 bash $0 <worldguard.jar> <worldedit-6.jar> <bukkit-1.11.jar> <spigot-1.8.8.jar>" >&2
    exit 2
fi
here=$(cd "$(dirname "$0")" && pwd)
out=$(mktemp -d "${TMPDIR:-/tmp}/worldguard-commands.XXXXXXXX")
trap 'rm -rf -- "$out"' EXIT
# Place Bukkit first so the Server proxy sees only the current getOnlinePlayers signature.
cp="$1:$2:$3:$4"
"${JAVA_HOME:?Set JAVA_HOME to a Java 8 JDK}/bin/javac" -encoding UTF-8 -cp "$cp" -d "$out" "$here/CommandLifecycle.java"
"$JAVA_HOME/bin/java" -cp "$out:$cp" CommandLifecycle
