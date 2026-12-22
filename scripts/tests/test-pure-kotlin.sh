#!/usr/bin/env bash
# Optional fast domain/rule smoke test. No Android SDK, Gradle daemon or ADB.
# Use a verified Gradle distribution's embedded Kotlin compiler and JUnit.
set -euo pipefail
shopt -s nullglob
root="$(cd "$(dirname "$0")/../.." && pwd)"
if [[ $# -gt 1 ]]; then
  echo "Usage: $0 [verified Gradle distribution lib directory]" >&2
  exit 2
fi
lib="${1:-${GRADLE_HOME:+$GRADLE_HOME/lib}}"
if [[ -z "$lib" || ! -d "$lib" ]]; then
  echo "Supply a verified Gradle distribution's lib directory (or set GRADLE_HOME)." >&2
  exit 2
fi
lib="$(cd "$lib" && pwd)"
compiler=("$lib"/kotlin-compiler-embeddable-*.jar)
stdlib=("$lib"/kotlin-stdlib-[0-9]*.jar)
junit=("$lib"/junit-4*.jar)
hamcrest=("$lib"/hamcrest-core-*.jar)
if [[ ${#compiler[@]} -ne 1 || ${#stdlib[@]} -ne 1 || ${#junit[@]} -ne 1 || ${#hamcrest[@]} -ne 1 ]]; then
  echo "Expected one embedded Kotlin compiler, stdlib, JUnit 4 and Hamcrest jar." >&2
  exit 2
fi
java="${JAVA_HOME:+$JAVA_HOME/bin/}java"
cp="${stdlib[0]}:${junit[0]}:${hamcrest[0]}"
out="$(mktemp -d)"
trap 'rm -rf "$out"' EXIT
cd "$root"
main=app/src/main/java/app/lumen/tv
test=app/src/test/java/app/lumen/tv
sources=(
  "$main"/domain/*.kt
  "$main"/data/{ArtworkRules,TvSourceRules,PreferenceChanges}.kt
  "$main"/service/HomeRedirectPolicy.kt
  "$main"/ui/{HomeLayout,PanelFocus}.kt
)
tests=(
  "$test"/domain/*Test.kt
  "$test"/data/{ArtworkRulesTest,DefaultAppDeclutterTest,TvSourceRulesTest}.kt
  "$test"/service/HomeRedirectPolicyTest.kt
  "$test"/ui/{HomeLayoutTest,MultiPresetLayoutTest,PanelFocusTest}.kt
)
classes=()
for file in "${tests[@]}"; do
  if [[ ! -f "$file" ]]; then
    echo "Expected test source missing: $file" >&2
    exit 2
  fi
  package="$(sed -n 's/^package \([[:alnum:]_.]*\).*$/\1/p' "$file" | head -n 1)"
  class="$(basename "$file" .kt)"
  classes+=("$package.$class")
done
"$java" -cp "$lib/*" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler \
  -no-stdlib -no-reflect -jvm-target 17 -classpath "$cp" -d "$out/tests.jar" \
  "${sources[@]}" "${tests[@]}"
"$java" -cp "$out/tests.jar:$cp" org.junit.runner.JUnitCore "${classes[@]}"
