#!/bin/bash
# check-version-code: a plugin release must be a real Android upgrade, or the
# fleet's MDM (Watchtower) will not push it over the build already installed.
# Cam Depot 1.2 was refused as an update to 1.1 on 2026-09-06 because every
# tak.gov-signed build carried versionCode 1 (no .git at tak.gov, so the SDK's
# git-derived code fell back); 1.3 exists only to carry the fix. Android and
# the MDM compare the integer versionCode; versionName is display only.
#
# What "an update" needs, checked here:
#   - app/build.gradle derives versionCode from PLUGIN_VERSION and the ATAK
#     target, (MAJOR*10000 + MINOR*100 + PATCH) * 10000 + ATAK major*1000 +
#     minor*10 + patch (1.3 on 5.8.0 -> 103005080), never from git. One code
#     per target: an MDM handed two targets of one release under one code and
#     two hashes reports an incompatible build (takwerx/feature-layer#1,
#     2026-09-20); before that every target of a release carried one code
#   - the version is above every release already signed (dist/signed/ keeps
#     every tak.gov-signed APK), so a resubmission is a NEW version, not the
#     same one again. --target narrows "already signed" to one ATAK target: a
#     target that failed at tak.gov may be resubmitted under the same version
#     while no signed APK exists for it
#   - --signed: this version's signed APKs are all present, one per target the
#     README links (a missing target strands every device on that ATAK), each
#     carries that target's code, above the code in the last signed APK for
#     that target, no two targets sharing one, the same package name and the
#     same signing certificate as the last signed release
#   - --live: no release on the plugin's public repo is this version or newer
#   - --live --adds-target: a new ATAK target for a version already shipped
#     (ops #1963). The release v<version> must be live (the new APK goes into
#     it with gh release upload); no release may be newer
#
#   scripts/check-version-code.sh <Plugin>                    # tree + dist/signed, no network
#   scripts/check-version-code.sh <Plugin> --target 5.7.0     # what submission-zip.sh runs
#   scripts/check-version-code.sh <Plugin> --signed [--live]  # ship pre-flight and the release hook
#   scripts/check-version-code.sh <Plugin> --signed --live --adds-target  # a new target, shipped version
#
# Exit 1 on any finding, 2 on usage.
set -u
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
PLUGIN="${1:-}"; [ $# -gt 0 ] && shift
SIGNED=0; LIVE=0; TARGET=""; ADDS=0
USAGE="usage: $0 <Plugin> [--target <atak>] [--signed] [--live [--adds-target]]"
while [ $# -gt 0 ]; do
  case "$1" in
    --signed) SIGNED=1 ;;
    --live)   LIVE=1 ;;
    --adds-target) ADDS=1 ;;
    --target) TARGET="${2:-}"; shift ;;
    *) echo "$USAGE" >&2; exit 2 ;;
  esac
  shift
done
[ -n "$PLUGIN" ] || { echo "$USAGE" >&2; exit 2; }
[ "$ADDS" = 0 ] || [ "$LIVE" = 1 ] || { echo "check-version-code: --adds-target only changes --live" >&2; echo "$USAGE" >&2; exit 2; }
DIR="$ROOT/plugins/$PLUGIN"
GRADLE="$DIR/app/build.gradle"
[ -f "$GRADLE" ] || { echo "check-version-code: no plugin at plugins/$PLUGIN" >&2; exit 2; }

VER="$(sed -nE 's/^[[:space:]]*ext\.PLUGIN_VERSION[[:space:]]*=[[:space:]]*"([^"]+)".*/\1/p' "$GRADLE" | head -1)"
[ -n "$VER" ] || { echo "check-version-code: PLUGIN_VERSION not found in plugins/$PLUGIN/app/build.gradle" >&2; exit 2; }

# "1.3" -> 10300, "1.3.1" -> 10301; anything but digits -> empty, status 1.
# The same arithmetic as PLUGIN_VERSION_CODE in app/build.gradle.
code_of() {
  printf '%s' "$1" | awk -F. '{
    if ($1 !~ /^[0-9]+$/ || ($2 != "" && $2 !~ /^[0-9]+$/) || ($3 != "" && $3 !~ /^[0-9]+$/) || NF > 3) exit 1
    printf "%d", $1*10000 + $2*100 + $3 }'
}

# "5.8.0" -> 5080: the ATAK target's share of the code. ATAK major <= 9,
# minor <= 99, patch <= 9, or the digits run into each other.
atak_code_of() {
  printf '%s' "$1" | awk -F. '{
    if ($1 !~ /^[0-9]+$/ || $1 > 9 || ($2 != "" && ($2 !~ /^[0-9]+$/ || $2 > 99)) || ($3 != "" && ($3 !~ /^[0-9]+$/ || $3 > 9))) exit 1
    printf "%d", $1*1000 + $2*10 + $3 }'
}
# "1.3" on "5.8.0" -> 103005080: what the APK built for that target carries.
full_code_of() {
  local p a
  p="$(code_of "$1")" || return 1
  a="$(atak_code_of "$2")" || return 1
  printf '%d' "$((p * 10000 + a))"
}
ATAKV="$(sed -nE "s/^[[:space:]]*ext\.ATAK_VERSION[[:space:]]*=[[:space:]]*['\"]([^'\"]+)['\"].*/\1/p" "$GRADLE" | head -1)"

EXPECT="$(code_of "$VER")" || EXPECT=""
if [ -z "$EXPECT" ] || [ "$EXPECT" -le 1 ]; then
  echo "check-version-code: FAIL ($PLUGIN): PLUGIN_VERSION '$VER' is not MAJOR.MINOR[.PATCH] digits" >&2; exit 1
fi

fail=0
finding() { echo "  FAIL: $*"; fail=1; }
codes_desc=""

# 1. The tree derives the code from PLUGIN_VERSION. submission-zip.sh proves the
#    built APK agrees; this catches a plugin that never got the change.
grep -qE '^[[:space:]]*defaultConfig\.versionCode[[:space:]]*=[[:space:]]*PLUGIN_VERSION_CODE\b' "$GRADLE" \
  || finding "app/build.gradle does not set defaultConfig.versionCode = PLUGIN_VERSION_CODE (the SDK's getVersionCode() is 1 at tak.gov)"
grep -qE '^[[:space:]]*ext\.PLUGIN_VERSION_CODE[[:space:]]*=' "$GRADLE" \
  || finding "app/build.gradle does not define ext.PLUGIN_VERSION_CODE"
grep -qE 'ATAK_VERSION\.tokenize' "$GRADLE" \
  || finding "app/build.gradle's PLUGIN_VERSION_CODE does not fold in ATAK_VERSION: every target of a release would carry one code, and an MDM handed two of them reports an incompatible build (takwerx/feature-layer#1)"

# 2. Above every release already signed. The version in the file name is the
#    truth for builds from before the fix: they all read versionCode 1.
# Every signed APK is filed in ONE place outside every checkout, $ATAK_DIST/signed
# (env.sh; ~/atak-dist). Before 2026-09-07 each worktree had its own dist/, and
# the main checkout's held no Map Depot 1.4, PLSS 0.5 or Traffic 0.5 -- this
# check would have passed a version below them.
SIGNED_DIR="${ATAK_SIGNED_DIR:-${ATAK_DIST:-$HOME/atak-dist}/signed}"
[ -d "$SIGNED_DIR" ] || finding "no signed-release folder at $SIGNED_DIR (set ATAK_SIGNED_DIR); cannot tell whether $VER is an update"
seen=0
prev_max=0; prev_ver=""; prev_apk=""
for a in "$SIGNED_DIR"/ATAK-Plugin-"$PLUGIN"-*--*-civ-release.apk; do
  [ -f "$a" ] || continue
  b="$(basename "$a")"
  v="$(printf '%s' "$b" | sed -nE "s/^ATAK-Plugin-$PLUGIN-([0-9.]+)--([0-9.]+)-civ-release\.apk$/\1/p")"
  t="$(printf '%s' "$b" | sed -nE "s/^ATAK-Plugin-$PLUGIN-([0-9.]+)--([0-9.]+)-civ-release\.apk$/\2/p")"
  [ -n "$v" ] || continue
  c="$(code_of "$v")" || c=""
  [ -n "$c" ] || continue
  seen=$((seen + 1))
  if [ "$v" = "$VER" ]; then
    if [ "$SIGNED" = 0 ] && { [ -z "$TARGET" ] || [ "$t" = "$TARGET" ]; }; then
      finding "$VER is already signed for ATAK $t (dist/signed/$b): a resubmission is a NEW version, bump PLUGIN_VERSION"
    fi
    continue
  fi
  if [ "$c" -ge "$EXPECT" ]; then
    finding "$VER (code $EXPECT) is not above the signed $v (code $c, dist/signed/$b): no MDM would see an update"
  fi
  if [ "$c" -gt "$prev_max" ]; then prev_max=$c; prev_ver=$v; prev_apk=$a; fi
done
if [ "$seen" = 0 ]; then
  echo "  note  no signed $PLUGIN release under $SIGNED_DIR: treating $VER as the first release"
else
  echo "  ok    $seen signed $PLUGIN APK(s) under $SIGNED_DIR, newest other version ${prev_ver:-none}"
fi

# 3. --signed: this version's signed APKs, one per target, right code, same
#    package and same certificate as the last signed release.
BT="$(ls -d "${ANDROID_HOME:-/opt/homebrew/share/android-commandlinetools}"/build-tools/* 2>/dev/null | sort -V | tail -1)"
AAPT="${BT:-/nonexistent}/aapt"
KEYTOOL="${JAVA_HOME:-/opt/homebrew/opt/openjdk@17}/bin/keytool"
pkg_of()  { "$AAPT" dump badging "$1" 2>/dev/null | sed -n "s/^package: name='\([^']*\)'.*/\1/p"; }
# The newest signed APK of another version for one ATAK target: the build an
# MDM already holds for that target, whose code this release has to beat.
prev_signed_for_target() {
  local best="" bestc=0 a b v t c
  for a in "$SIGNED_DIR"/ATAK-Plugin-"$PLUGIN"-*--"$1"-civ-release.apk; do
    [ -f "$a" ] || continue
    b="$(basename "$a")"
    v="$(printf '%s' "$b" | sed -nE "s/^ATAK-Plugin-$PLUGIN-([0-9.]+)--([0-9.]+)-civ-release\.apk$/\1/p")"
    [ -n "$v" ] && [ "$v" != "$VER" ] || continue
    c="$(code_of "$v")" || continue
    if [ "$c" -gt "$bestc" ]; then bestc=$c; best=$a; fi
  done
  printf '%s' "$best"
}
code_in() { "$AAPT" dump badging "$1" 2>/dev/null | sed -n "s/.*versionCode='\([0-9]*\)'.*/\1/p"; }
cert_of() { "$KEYTOOL" -printcert -jarfile "$1" 2>/dev/null | sed -n 's/^[[:space:]]*SHA256: //p' | head -1; }

if [ "$SIGNED" = 1 ]; then
  [ -x "$AAPT" ] || finding "no aapt under ${BT:-\$ANDROID_HOME/build-tools}; cannot read the signed APKs"
  [ -x "$KEYTOOL" ] || finding "no keytool at $KEYTOOL; cannot compare signing certificates"
  targets="$(grep -oE "/releases/download/v$VER/ATAK-Plugin-$PLUGIN-$VER--[0-9.]+-civ-release\.apk" "$DIR/README.md" 2>/dev/null \
             | sed -E 's/.*--([0-9.]+)-civ.*/\1/' | sort -u)"
  [ -n "$targets" ] || finding "README.md links no v$VER assets; nothing says which targets this release ships"
  prev_pkg=""; prev_cert=""
  if [ -n "$prev_apk" ] && [ -x "$AAPT" ]; then
    prev_pkg="$(pkg_of "$prev_apk")"
    [ -x "$KEYTOOL" ] && prev_cert="$(cert_of "$prev_apk")"
  fi
  certs=""; codes=""
  for t in $targets; do
    a="$SIGNED_DIR/ATAK-Plugin-$PLUGIN-$VER--$t-civ-release.apk"
    if [ ! -f "$a" ]; then
      finding "no signed APK for ATAK $t (dist/signed/$(basename "$a")): every target ships, or devices on that ATAK can never be updated"
      continue
    fi
    [ -x "$AAPT" ] || continue
    before=$fail
    c="$(code_in "$a")"
    want="$(full_code_of "$VER" "$t")" || want=""
    [ -n "$want" ] || finding "no versionCode can be derived for $VER on ATAK $t (the scheme takes ATAK major <= 9, minor <= 99, patch <= 9)"
    [ -z "$want" ] || [ "$c" = "$want" ] || finding "$(basename "$a") carries versionCode '${c:-?}', expected $want for $VER on ATAK $t"
    case " $codes " in
      *" $c "*) finding "$(basename "$a") shares versionCode $c with another target of this release: an MDM handed both reports an incompatible build (takwerx/feature-layer#1)" ;;
    esac
    codes="$codes $c"
    codes_desc="${codes_desc:+$codes_desc, }$c ($t)"
    # An update on THIS target: above the code in the last signed APK for it.
    pt="$(prev_signed_for_target "$t")"
    if [ -n "$pt" ]; then
      pc="$(code_in "$pt")"
      if [ -n "$pc" ] && [ -n "$c" ] && [ "$c" -le "$pc" ] 2>/dev/null; then
        finding "$(basename "$a") (code $c) is not above $(basename "$pt") (code $pc): no MDM would push it on ATAK $t"
      fi
    fi
    p="$(pkg_of "$a")"
    if [ -n "$prev_pkg" ] && [ "$p" != "$prev_pkg" ]; then
      finding "$(basename "$a") is package $p but the last signed release ($prev_ver) was $prev_pkg: a different app, not an update"
    fi
    s=""
    if [ -x "$KEYTOOL" ]; then
      s="$(cert_of "$a")"
      [ -n "$s" ] || finding "$(basename "$a"): could not read the signing certificate"
      if [ -n "$prev_cert" ] && [ -n "$s" ] && [ "$s" != "$prev_cert" ]; then
        finding "$(basename "$a") is signed by a different certificate than $prev_ver: Android refuses the update"
      fi
      case "$certs" in *"$s"*) ;; *) certs="$certs $s" ;; esac
    fi
    [ "$fail" = "$before" ] && echo "  ok    $(basename "$a"): versionCode $c, $p"
  done
  [ "$(printf '%s' "$certs" | wc -w)" -le 1 ] || finding "this version's APKs are not all signed by one certificate"
  if [ -n "$prev_ver" ] && [ "$fail" = 0 ]; then
    echo "  ok    an update over the last signed release, $prev_ver: same package, same signing certificate"
  fi
fi

# 4. --live: nothing on the public repo is this version or newer.
if [ "$LIVE" = 1 ]; then
  repo="$(sed -nE 's#^All releases: https://github\.com/takwerx/([A-Za-z0-9._-]+)/releases[[:space:]]*$#\1#p' "$DIR/README.md" 2>/dev/null | head -1)"
  if [ -z "$repo" ]; then
    finding "README.md has no 'All releases:' line naming the public repo"
  elif ! command -v gh >/dev/null 2>&1; then
    finding "gh is not installed; cannot compare against the live releases"
  else
    if tags="$(gh api "repos/takwerx/$repo/releases?per_page=100" --jq '.[].tag_name' 2>&1)"; then
      [ -n "$tags" ] || echo "  note  takwerx/$repo has no releases yet (first release)"
      own=0
      for tg in $tags; do
        # --adds-target: v$VER is the live release the new target goes into.
        if [ "$ADDS" = 1 ] && [ "$tg" = "v$VER" ]; then own=1; continue; fi
        tc="$(code_of "${tg#v}")" || tc=""
        [ -n "$tc" ] || continue
        [ "$tc" -lt "$EXPECT" ] || finding "takwerx/$repo already has release $tg (code $tc); $VER (code $EXPECT) is not newer"
      done
      if [ "$ADDS" = 1 ]; then
        [ "$own" = 1 ] || finding "--adds-target: takwerx/$repo has no release v$VER to add the new target to"
        [ "$fail" = 0 ] && echo "  ok    takwerx/$repo: v$VER is live and gets the new target; no release is newer"
      else
        [ "$fail" = 0 ] && echo "  ok    takwerx/$repo: every existing release is older than $VER"
      fi
    else
      finding "gh api repos/takwerx/$repo/releases failed: $tags"
    fi
  fi
fi

if [ "$fail" = 0 ]; then
  if [ -z "$codes_desc" ]; then
    t0="${TARGET:-$ATAKV}"
    codes_desc="$(full_code_of "$VER" "$t0" 2>/dev/null || echo "${EXPECT}0000+target") on ATAK ${t0:-?}"
  fi
  echo "check-version-code: PASS ($PLUGIN $VER -> versionCode $codes_desc, an update over every signed release)"
  exit 0
fi
echo "check-version-code: FAIL ($PLUGIN $VER): an MDM could not push this as an update; fix the findings above, do not work around them" >&2
exit 1
