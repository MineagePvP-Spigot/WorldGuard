#!/bin/bash
set -euo pipefail
if [ "$#" != 4 ]; then
    echo "Usage: bash $0 <WorldGuard.jar> <WorldEdit.jar> <server-1.8.8.jar> <CommandBook-2.3.jar>" >&2
    exit 2
fi
dir=$(cd "$(dirname "$0")" && pwd)
scratch=$(mktemp -d "${TMPDIR:-/tmp}/wg-gameplay.XXXXXXXX")
trap 'rm -rf -- "$scratch"' EXIT
mkdir "$scratch/config" "$scratch/classes"
cp="$4:$1:$2:$3"
"${JAVA_HOME:?Use a JDK 8}/bin/javac" -encoding UTF-8 -cp "$cp" -d "$scratch/classes" "$dir/GameplayProbe.java"
"$JAVA_HOME/bin/java" -ea -cp "$scratch/classes:$cp" com.sk89q.worldguard.bukkit.GameplayProbe "$scratch/config"
