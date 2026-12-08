#!/bin/bash
# Binary-compat smoke test: ONE crazyshifts jar (built on 26.1.2) on real dedicated Fabric servers of each MC version.
# Starts the server, waits for "Done", feeds /crazy commands through stdin, then checks the log.
set -u
export JAVA_HOME=${JAVA_HOME:-$HOME/.hermes/tools/jdk25/jdk-25.0.5.1+2/Contents/Home}
export PATH=$JAVA_HOME/bin:$PATH
BASE=$HOME/.hermes/cache/scratch/crazy_servers
JAR=$HOME/.hermes/cache/scratch/crazy_jar/crazyshifts-0.1.0-built-on-26.1.2.jar
GRADLE=$HOME/.gradle/caches/modules-2/files-2.1/net.fabricmc.fabric-api/fabric-api
api_for() { case "$1" in 26.1|26.1.1|26.1.2) echo "0.155.3+26.1.2";; 26.2) echo "0.161.0+26.2";; 26.3) echo "0.167.0+26.3";; esac; }
for v in "$@"; do
  d=$BASE/run-$v; rm -rf "$d"; mkdir -p "$d/mods"; cd "$d" || exit 1
  cp "$JAR" mods/; cp "$(find $GRADLE/$(api_for $v) -name 'fabric-api-*.jar' ! -name '*sources*' | head -1)" mods/
  echo "eula=true" > eula.txt
  PORT=$((25600 + $(echo "$v" | tr -d ".") % 300))
  printf 'server-port=%s\nonline-mode=false\nlevel-seed=1\nview-distance=4\nsimulation-distance=4\nspawn-protection=0\nmotd=crazytest\n' "$PORT" > server.properties
  mkfifo in.pipe 2>/dev/null
  ( sleep 1; exec 3>in.pipe; sleep 75
    for c in "crazy status" "crazy once 6" "crazy once 40" "crazy pool blocks" "crazy once 50" "crazy once 50" "crazy pool all" "crazy status" "crazy start 2 3 1.5" ; do echo "$c" >&3; sleep 2; done
    sleep 7; echo "crazy stop" >&3; sleep 1; echo "crazy reset" >&3; sleep 1; echo "crazy status" >&3; sleep 1; echo "stop" >&3; sleep 1; exec 3>&- ) &
  java -Xmx1500M -jar "$BASE/fabric-server-$v.jar" nogui < in.pipe > server.log 2>&1
  echo "=== MC $v: exit=$? | $(grep -c 'Crazy Shifts' server.log) Crazy Shifts lines | errors: $(grep -c -E 'NoSuchMethodError|NoSuchFieldError|ClassNotFound|IncompatibleClassChange|Exception|MixinApplyError|InvalidMixin|InvalidAccessor' server.log)"
  grep -E "Crazy Shifts: [0-9]+ saved|Done \(|Loading Minecraft|crazyshifts" server.log | head -4
  grep -E "NoSuchMethodError|NoSuchFieldError|ClassNotFound|IncompatibleClassChange|Exception" server.log | head -5
  wait 2>/dev/null
done
