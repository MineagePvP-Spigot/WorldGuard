# WorldGuard legacy regression checks

The compiled plugin runs on the server without any test libraries. To reproduce the offline tests, use JDK 8, an ordinary copy of the server JAR with SQLite JDBC, the full build from build-legacy.sh (with COMMAND_BOOK_JAR set), and the dependencies shown below. Use temporary working files, never production world data.

```bash
export JAVA_HOME=/path/to/jdk8
export COMMAND_BOOK_JAR=/path/to/commandbook-2.3.jar
bash build-legacy.sh WorldGuard-6.2.jar WorldEdit.jar bukkit-1.11.2.jar spigot-1.8.8.jar jsr305.jar WorldGuard.jar
node generate-lang.js --check
bash audit-tests/run.sh WorldGuard.jar WorldEdit.jar bukkit-1.11.2.jar spigot-1.8.8.jar "$COMMAND_BOOK_JAR" 'jsr305.jar:junit-4.13.2.jar:hamcrest-core-1.3.jar:hamcrest-library-1.3.jar'
```

The script compiles the JUnit suite against the packaged plugin, checks command and simulated player lifecycles, then compares randomly generated polygons against explicit block counts. Change the SEED and CASES environment variables for a different geometry sample. It uses Bash, Perl and the Java 8 compiler. The separate offline probes use JDK 8 internals for test doubles. Warnings about these APIs only affect the test harness. The SQL tests use embedded SQLite with a test schema, and are skipped when the driver is unavailable. This does not validate MySQL deployment or simulate production load.
