#!/usr/bin/env bash
set -euo pipefail

if [[ $# -ne 6 ]]; then
    echo "Usage: JAVA_HOME=/path/to/jdk8 bash build-legacy.sh <official-worldguard-6.2.jar> <worldedit-6.jar> <bukkit-1.11.jar> <spigot-1.8.8.jar> <jsr305.jar> <output.jar>" >&2
    exit 2
fi

source_dir=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)
upstream_jar=$1
worldedit_jar=$2
bukkit_jar=$3
spigot_jar=$4
annotations_jar=$5
output_jar=$6
command_book_jar=${COMMAND_BOOK_JAR:-}

for dependency in "$upstream_jar" "$worldedit_jar" "$bukkit_jar" "$spigot_jar" "$annotations_jar"; do
    if [[ ! -f "$dependency" ]]; then
        echo "Missing dependency: $dependency" >&2
        exit 2
    fi
done
if [[ -n "$command_book_jar" && ! -f "$command_book_jar" ]]; then
    echo "Missing CommandBook dependency: $command_book_jar" >&2
    exit 2
fi

published_md5=b2a7366c360b068b965e00744d7dab67
if command -v md5sum >/dev/null 2>&1; then
    upstream_md5=$(md5sum "$upstream_jar" | cut -d ' ' -f 1)
else
    upstream_md5=$(md5 -q "$upstream_jar")
fi
if [[ "$upstream_md5" != "$published_md5" ]]; then
    echo "The base JAR must be the official WorldGuard 6.2 release." >&2
    exit 2
fi

scratch_dir=$(mktemp -d "${TMPDIR:-/tmp}/worldguard-build.XXXXXXXX")
trap 'rm -rf -- "$scratch_dir"' EXIT
package_dir="$scratch_dir/package"
temporary_source="$scratch_dir/src"
mkdir -p "$package_dir" "$temporary_source"
unzip -q "$upstream_jar" -d "$package_dir"
cp -R "$source_dir/worldguard-legacy/src/main/java/." "$temporary_source"

# Reuse the official JAR's already-relocated libraries. The original source is
# left in its unshaded layout for the upstream Gradle build.
find "$temporary_source" -name '*.java' -exec perl -pi -e '
    s/\bcom\.sk89q\.guavabackport\b/com.sk89q.worldguard.internal.guava/g;
    s/\bcom\.sk89q\.squirrelid\b/com.sk89q.worldguard.util.profile/g;
    s/\borg\.flywaydb\b/com.sk89q.worldguard.internal.flywaydb/g;
    s/\borg\.json\.simple\b/com.sk89q.worldguard.util.jsonsimple/g;
' {} +

# The base JAR supplies the optional adapters when their compile dependency is absent.
legacy_javac=("${JAVA_HOME:?Set JAVA_HOME to a Java 8 JDK}/bin/javac" -encoding UTF-8 -source 7 -target 7 -Xlint:-options -g)
legacy_classpath="$upstream_jar:$worldedit_jar:$bukkit_jar:$spigot_jar:$annotations_jar"
find "$temporary_source" -name '*.java' ! -name GodMode.java ! -name WorldGuardCommandBookListener.java -print0 \
    | xargs -0 "${legacy_javac[@]}" -classpath "$legacy_classpath" -d "$package_dir"

if [[ -n "$command_book_jar" ]]; then
    "${legacy_javac[@]}" -classpath "$package_dir:$legacy_classpath:$command_book_jar" -d "$package_dir" \
        "$temporary_source/com/sk89q/worldguard/session/handler/GodMode.java" \
        "$temporary_source/com/sk89q/worldguard/bukkit/listener/WorldGuardCommandBookListener.java"
else
    echo "Warning: using stock CommandBook adapters. Set COMMAND_BOOK_JAR for all integration fixes." >&2
fi

cp -R "$source_dir/worldguard-legacy/src/main/resources/." "$package_dir"
cp "$source_dir/LICENSE.txt" "$package_dir/META-INF/WORLDGUARD-LICENSE.txt"
version=$(sed -n "s/^project\.version = '\([^']*\)'.*/\1/p" "$source_dir/worldguard-legacy/build.gradle")
if [[ -z "$version" ]]; then
    echo "Could not identify the release version." >&2
    exit 1
fi
VERSION="$version" perl -pi -e 's/\$\{project\.internalVersion\}/$ENV{VERSION}/g' "$package_dir/plugin.yml"
mkdir -p "$(dirname -- "$output_jar")"
jar_name=$(basename -- "$output_jar")
output_dir=$(cd -- "$(dirname -- "$output_jar")" && pwd)
"${JAVA_HOME}/bin/jar" cmf "$package_dir/META-INF/MANIFEST.MF" "$scratch_dir/$jar_name" -C "$package_dir" .
mv -- "$scratch_dir/$jar_name" "$output_dir/$jar_name"
