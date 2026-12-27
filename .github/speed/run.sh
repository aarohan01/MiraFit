#!/bin/bash
# TESTING ONLY.
cat > "$RUNNER_TEMP/i.gradle" <<'END'
gradle.beforeSettings { it.dependencyResolutionManagement.repositories {
  maven { url = "https://maven-central.storage-download.googleapis.com/maven2" } } }
def forks = (System.getenv('FORKS') ?: '1') as int
allprojects { tasks.withType(Test).configureEach { maxParallelForks = forks; if (System.getenv('FORK_HEAP')) maxHeapSize = System.getenv('FORK_HEAP')
  if (System.getenv('TJVM')) jvmArgs(System.getenv('TJVM').split(' ') as List)
  if (System.getenv('SHARD')) { def n = System.getenv('SHARD') as int; exclude { e -> !e.directory && Math.abs(e.name.tokenize('$.')[0].hashCode()) % 2 != n } } } }
if (System.getenv('UNSIGNED')) allprojects { plugins.withId('com.android.application') { androidComponents.finalizeDsl { it.buildTypes.getByName('personal').signingConfig = null } } }
def started = [:]
gradle.taskGraph.beforeTask { started[it.path] = System.nanoTime() }
gradle.taskGraph.afterTask { def s = (System.nanoTime() - started[it.path]) / 1e9; if (s > 1.5) println "TASK ${String.format('%.1f', s as double)} ${it.path}" }
END
G="./gradlew -I $RUNNER_TEMP/i.gradle -Dorg.gradle.internal.repository.max.tentatives=8 -Dorg.gradle.internal.repository.initial.backoff=2000 --console=plain"
t() { local n=$1 s=$(date +%s); shift; "$@" > "$RUNNER_TEMP/out" 2>&1; local c=$?; echo "STEP $n exit $c $(( $(date +%s) - s )) s"; grep -E '^TASK|FROM-CACHE|FAILED|went wrong|^BUILD|OutOfMemory' -A1 "$RUNNER_TEMP/out" | grep -vE '^--|^$' | head -90; }
nproc; free -g | sed -n 2p
case $1 in
boot) s=$(date +%s)
  echo 'KERNEL=="kvm", GROUP="kvm", MODE="0666", OPTIONS+="static_node=kvm"' | sudo tee /etc/udev/rules.d/99-kvm.rules > /dev/null
  sudo udevadm control --reload-rules && sudo udevadm trigger --name-match=kvm
  export PATH="$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools:$PATH"
  (yes || true) | sdkmanager --install emulator platform-tools "system-images;android-34;google_apis;x86_64" > /dev/null; echo "STEP image $(( $(date +%s) - s )) s"
  mkdir -p "$ANDROID_AVD_HOME"; echo no | avdmanager create avd -n phone -k "system-images;android-34;google_apis;x86_64" -d pixel_7 > /dev/null
  printf 'hw.keyboard=no\nhw.ramSize=4096\n' >> "$ANDROID_AVD_HOME/phone.avd/config.ini"
  nohup "$ANDROID_HOME/emulator/emulator" -avd phone -no-window -no-audio -no-boot-anim -no-snapshot -gpu swiftshader_indirect -memory 4096 -cores 4 > "$RUNNER_TEMP/emulator.log" 2>&1 &
  timeout 300 adb wait-for-device shell 'while [ "$(getprop sys.boot_completed)" != 1 ]; do sleep 2; done'; echo "STEP booted exit $? $(( $(date +%s) - s )) s" ;;
c1_*) t compile $G --no-daemon compileDebugUnitTestKotlin packageDebugUnitTestForUnitTest
  for n in $(echo ${1#c1_} | tr - ' '); do rm -rf app/build/test-results; FORKS=$n TJVM="-XX:TieredStopAtLevel=1" t c1-forks-$n $G --no-daemon --continue testDebugUnitTest; python3 $OLDPWD/.github/speed/times.py | head -4; done ;;
combotests_*) SHARD=${1#*_} t tests $G --no-daemon --build-cache --continue testDebugUnitTest; python3 $OLDPWD/.github/speed/times.py; du -sh ~/.gradle/caches ;;
combolint) t lint $G --no-daemon --build-cache lintDebug ; du -sh ~/.gradle/caches ;;
comboapk) t apk $G --no-daemon --build-cache -Pphone assembleDebug; du -sh ~/.gradle/caches ;;
unsigned) UNSIGNED=1 t unsigned $G --no-daemon -x verifyPersonalSigning assemblePersonal; tail -30 "$RUNNER_TEMP/out"; find app/build/outputs -name '*.apk' | xargs ls -l ;;
tests-*) t compile $G --no-daemon compileDebugUnitTestKotlin packageDebugUnitTestForUnitTest
  FORKS=${1#tests-} t tests $G --no-daemon --continue testDebugUnitTest; python3 $OLDPWD/.github/speed/times.py ;;
lint) t lint $G --no-daemon lintDebug; t apk $G --no-daemon -Pphone assembleDebug ;;
pc-settings) t resources $G --no-daemon mergeReleaseResources
  t release-like-pc $G --no-daemon --max-workers=2 -Pkotlin.compiler.execution.strategy=in-process -Dorg.gradle.jvmargs=-Xmx1536m assembleRelease ;;
more-memory) t resources $G --no-daemon mergeReleaseResources
  t release-3g $G --no-daemon --max-workers=4 -Pkotlin.compiler.execution.strategy=in-process -Dorg.gradle.jvmargs=-Xmx4g assembleRelease ;;
cache) t first $G --no-daemon --build-cache testDebugUnitTest lintDebug assembleDebug
  rm -rf app/build build .gradle; du -sh ~/.gradle/caches/build-cache-1
  t same-code-again $G --no-daemon --build-cache testDebugUnitTest lintDebug assembleDebug ;;
loop) t first $G testDebugUnitTest --tests '*UnitsTest'
  f=app/src/main/java/dev/mirafit/Reports.kt; printf '\nprivate fun speedTrial(a: Int) = a + 1\n' >> $f
  t change-one-file-one-test $G testDebugUnitTest --tests '*UnitsTest'
  printf '\nprivate fun speedTrial2(a: Int) = a + 2\n' >> app/src/main/java/dev/mirafit/Controls.kt
  t change-shared-file-one-test $G testDebugUnitTest --tests '*UnitsTest'
  printf '\nprivate fun speedTrial3(a: Int) = a + 3\n' >> app/src/test/java/dev/mirafit/UnitsTest.kt
  t change-test-only $G testDebugUnitTest --tests '*UnitsTest'
  printf '\nprivate fun speedTrial4(a: Int) = a + 2\n' >> $f; t apk-after-change $G assembleDebug ;;
esac
exit 0
