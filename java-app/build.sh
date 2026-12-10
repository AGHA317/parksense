#!/usr/bin/env sh
# ParkSense build script for macOS / Linux / Git Bash. Needs JDK 11 or newer.
#   ./build.sh          compile and package out/parksense.jar
#   ./build.sh test     compile and run the self-test suite
#   ./build.sh run      build, then start the GUI (extra args are passed on, e.g. --sim)
set -e
cd "$(dirname "$0")"

TASK="${1:-build}"
[ $# -gt 0 ] && shift
JAVAC="${JAVA_HOME:+$JAVA_HOME/bin/}javac"
JAVA="${JAVA_HOME:+$JAVA_HOME/bin/}java"
JAR="${JAVA_HOME:+$JAVA_HOME/bin/}jar"
LIB="lib/jSerialComm-2.11.0.jar"
SEP=":"
case "$(uname -s)" in MINGW*|MSYS*|CYGWIN*) SEP=";" ;; esac

rm -rf out
mkdir -p out/classes out/test-classes out/lib
"$JAVAC" --release 11 -encoding UTF-8 -Xlint:all -cp "$LIB" -d out/classes $(find src/main/java -name '*.java')
cp -R src/main/resources/. out/classes/   # e.g. the wokwi.com bridge script
printf 'Main-Class: parksense.App\nClass-Path: lib/jSerialComm-2.11.0.jar\n' > out/manifest.txt
"$JAR" --create --file out/parksense.jar --manifest out/manifest.txt -C out/classes .
cp "$LIB" out/lib/
echo "Built out/parksense.jar"

case "$TASK" in
  test)
    "$JAVAC" --release 11 -encoding UTF-8 -cp "out/classes$SEP$LIB" -d out/test-classes $(find src/test/java -name '*.java')
    "$JAVA" -cp "out/classes${SEP}out/test-classes$SEP$LIB" parksense.SelfTest
    ;;
  run)
    "$JAVA" -jar out/parksense.jar "$@"
    ;;
esac
