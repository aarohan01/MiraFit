#!/bin/bash
# Fetches Android 14 and 15 for the tests into $ROBO_JARS. Robolectric would download them without trying again.
set -eu
mkdir -p "$ROBO_JARS" && cd "$ROBO_JARS"
for version in 14-robolectric-10818077-i7 15-robolectric-12650502-i7; do
  jar=android-all-instrumented-$version.jar
  [ -f "$jar" ] && continue
  for repo in https://maven-central.storage-download.googleapis.com/maven2 https://repo.maven.apache.org/maven2; do
    url=$repo/org/robolectric/android-all-instrumented/$version/$jar
    curl -fsSL --max-time 180 --retry 4 --retry-delay 10 --retry-all-errors -o new.sha512 "$url.sha512" &&
      curl -fsSL --max-time 180 --retry 4 --retry-delay 10 --retry-all-errors -o new.jar "$url" &&
      echo "$(cut -c1-128 new.sha512)  new.jar" | sha512sum -c && mv new.jar "$jar" && break
  done
  [ -f "$jar" ]
done
