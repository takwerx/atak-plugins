#!/usr/bin/env bash
# test-version-code-override: every plugin's PLUGIN_VERSION_CODE must (1) derive exactly the
# documented code when no property is given, (2) take -PversionCodeOverride=<int> when given,
# and (3) refuse a value that is not a whole number from 1 to 2100000000 (so not abc, empty,
# 1.5, -5, 0 or 2100000001), rather than build with a wrong code
# (ops #3149, takwerx/atak-plugins#52). Needs no ATAK SDK and no network: it takes the
# `buildscript { ... }` block that holds PLUGIN_VERSION_CODE out of each app/build.gradle and
# evaluates that block, and only that block, in an empty Gradle project.
#
#   scripts/test-version-code-override.sh [<Plugin> ...]    # default: every plugin
#
# Needs JDK 17 (JAVA_HOME, as scripts/env.sh) and a Gradle, in this order: $GRADLE, `gradle`
# on PATH, a cached ~/.gradle/wrapper/dists/gradle-*/ distribution. Exit 0 PASS, 1 a
# plugin is wrong, 2 the tools are missing.
set -uo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
export JAVA_HOME="${JAVA_HOME:-/opt/homebrew/opt/openjdk@17}"
export PATH="$JAVA_HOME/bin:$PATH"

GRADLE_BIN="${GRADLE:-}"
[ -n "$GRADLE_BIN" ] || GRADLE_BIN="$(command -v gradle || true)"
[ -n "$GRADLE_BIN" ] || GRADLE_BIN="$(ls -d "$HOME"/.gradle/wrapper/dists/gradle-*-bin/*/gradle-*/bin/gradle 2>/dev/null | sort -V | tail -1)"
[ -n "$GRADLE_BIN" ] && [ -x "$GRADLE_BIN" ] || { echo "test-version-code-override: no Gradle found (set GRADLE=/path/to/gradle)" >&2; exit 2; }
[ -x "$JAVA_HOME/bin/java" ] || { echo "test-version-code-override: no JDK at $JAVA_HOME (set JAVA_HOME)" >&2; exit 2; }

T="$(mktemp -d)"; trap '"$GRADLE_BIN" --stop >/dev/null 2>&1; rm -rf "$T"' EXIT
fail=0

if [ $# -gt 0 ]; then PLUGINS=("$@"); else PLUGINS=($(ls "$ROOT/plugins")); fi

# The code a plugin must derive, worked out here with awk from the version strings, not by
# the Gradle block under test: (MAJOR*10000+MINOR*100+PATCH)*10000 + ATAK major*1000+minor*10+patch.
expected_code() { # expected_code <build.gradle>
  local v a
  v="$(sed -nE 's/^[[:space:]]*ext\.PLUGIN_VERSION[[:space:]]*=[[:space:]]*"([^"]+)".*/\1/p' "$1" | head -1)"
  a="$(sed -nE "s/^[[:space:]]*ext\.ATAK_VERSION[[:space:]]*=[[:space:]]*['\"]([^'\"]+)['\"].*/\1/p" "$1" | head -1)"
  printf '%s %s' "$v" "$a" | awk '{ split($1, p, "."); split($2, a, ".");
    printf "%d", (p[1]*10000 + p[2]*100 + p[3]) * 10000 + a[1]*1000 + a[2]*10 + a[3] }'
}

probe() { # probe <dir> [gradle args]  -> prints the code, or nothing when the build fails
  local d="$1"; shift
  (cd "$d" && "$GRADLE_BIN" --offline -q --console=plain printCode "$@" 2>/dev/null) | sed -n 's/^CODE=//p'
}

for p in "${PLUGINS[@]}"; do
  G="$ROOT/plugins/$p/app/build.gradle"
  [ -f "$G" ] || { echo "FAIL $p: no app/build.gradle"; fail=1; continue; }
  D="$T/$p"; mkdir -p "$D"
  echo "rootProject.name = 'probe'" > "$D/settings.gradle"
  {
    sed -n '/^buildscript {/,/def takdevVersion/p' "$G" | sed '$d'
    echo "}"
    echo "tasks.register('printCode') { doLast { println 'CODE=' + project.ext.PLUGIN_VERSION_CODE } }"
  } > "$D/build.gradle"
  if ! grep -q 'PLUGIN_VERSION_CODE' "$D/build.gradle"; then echo "FAIL $p: no PLUGIN_VERSION_CODE in its buildscript block"; fail=1; continue; fi

  want="$(expected_code "$G")"
  got="$(probe "$D")"
  over="$(probe "$D" -PversionCodeOverride=1798400000)"
  lo="$(probe "$D" -PversionCodeOverride=1)"; hi="$(probe "$D" -PversionCodeOverride=2100000000)"
  bad=""
  for v in abc "" 1.5 2200000000 -5 0 2100000001; do
    [ -z "$(probe "$D" "-PversionCodeOverride=$v")" ] || bad="$bad '$v'"
  done

  msg=""
  [ "$got" = "$want" ]        || msg="$msg default code is '$got', wanted $want;"
  [ "$over" = "1798400000" ]  || msg="$msg override gave '$over', wanted 1798400000;"
  [ "$lo" = "1" ] && [ "$hi" = "2100000000" ] || msg="$msg the ends of the range gave '$lo' and '$hi', wanted 1 and 2100000000;"
  [ -z "$bad" ]               || msg="$msg a bad override still built:$bad;"
  if [ -z "$msg" ]; then echo "ok   $p (default $want, override 1798400000, bad values refused)"; else echo "FAIL $p:$msg"; fail=1; fi
done
exit "$fail"
