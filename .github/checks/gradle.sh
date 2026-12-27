#!/bin/bash
# Runs Gradle for the checks on GitHub. A run that hangs, mostly in a download, is ended after 12 minutes and started
# once more. A failed check is not repeated.
for try in 1 2; do
  # Gradle gives up on a refused download after 3 seconds unless it is told to wait longer.
  timeout -k 30 12m ./gradlew --no-daemon --console=plain -I .github/checks/checks.gradle \
    -Dorg.gradle.internal.repository.max.tentatives=8 -Dorg.gradle.internal.repository.initial.backoff=2000 "$@"
  code=$?
  [ $code = 124 ] || [ $code = 137 ] || exit $code
  echo "::warning::Gradle hung for 12 minutes and was ended (try $try)."
  pkill -9 -f 'GradleDaemon|GradleWorkerMain|GradleWrapperMain'
  sleep 5
done
exit 1
