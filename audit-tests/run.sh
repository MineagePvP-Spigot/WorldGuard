#!/usr/bin/env bash
set -euo pipefail
if [ "$#" != 6 ]; then
    echo 'Usage: bash audit-tests/run.sh <worldguard.jar> <worldedit.jar> <bukkit-1.11.2.jar> <server-1.8.8.jar> <commandbook-2.3.jar> <test-classpath>' >&2
    exit 2
fi
export PATH="${JAVA_HOME:?Use JDK 8}/bin:$PATH"
here=$(cd "$(dirname "$0")" && pwd)
tree=$(dirname "$here")
work=$(mktemp -d "${TMPDIR:-/tmp}/worldguard-tests.XXXXXXXX")
trap 'rm -rf -- "$work"' EXIT
mkdir -p "$work/src" "$work/classes"
cp -R "$tree/worldguard-legacy/src/test/java/." "$work/src/"
# The release build uses the same relocated dependencies as the WorldGuard 6.2 base.
find "$work/src" -name '*.java' -exec perl -pi -e '
    s/\bcom\.sk89q\.guavabackport\b/com.sk89q.worldguard.internal.guava/g;
    s/\bcom\.sk89q\.squirrelid\b/com.sk89q.worldguard.util.profile/g;
    s/\borg\.flywaydb\b/com.sk89q.worldguard.internal.flywaydb/g;
    s/\borg\.json\.simple\b/com.sk89q.worldguard.util.jsonsimple/g;
' {} +
cp="$1:$2:$4:$5:$6"
find "$work/src" -name '*.java' -print0 | xargs -0 javac -g -encoding UTF-8 -source 7 -target 7 -Xlint:-options -classpath "$cp" -d "$work/classes"
tests=$(cd "$work/src" && find . -name '*Test.java' | sort | xargs grep -l -E '^public (final )?class [A-Za-z0-9_]+Test' | sed -e 's#^./##' -e 's#/#.#g' -e 's/.java$//')
java -ea -Xmx512m -classpath "$work/classes:$cp" org.junit.runner.JUnitCore $tests
bash "$here/commands/run.sh" "$1" "$2" "$3" "$4"
bash "$here/gameplay/run.sh" "$1" "$2" "$4" "$5"
javac -encoding UTF-8 -cp "$cp" -d "$work/classes" "$here/geometry/PolygonMatrix.java"
java -ea -Xmx384m -cp "$work/classes:$cp" PolygonMatrix "${SEED:-62880812}" "${CASES:-3600}"
