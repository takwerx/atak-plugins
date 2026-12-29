#!/bin/bash
# check-download-links: the download block at the top of a plugin's README and
# user guide must name the version in PLUGIN_VERSION and link to that version's
# release assets. Map Depot 1.6 shipped with every link aimed at a v1.5 release
# that was never created, and users got 404s until one of them told us.
#
#   scripts/check-download-links.sh <Plugin>          # text check, no network
#   scripts/check-download-links.sh <Plugin> --live   # also HEAD each link: 200
# scripts/check-download-links.sh <Plugin> --fix    # re-stamp the block to PLUGIN_VERSION first
#
# The text check is for pre-flight, before the release exists. --live is for
# after `gh release create`, to prove the links resolve. Exit 1 on any finding.
set -u
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
PLUGIN="${1:-}"; LIVE=0; FIX=0
for a in "${@:2}"; do case "$a" in --live) LIVE=1 ;; --fix) FIX=1 ;; *) echo "unknown option: $a" >&2; exit 2 ;; esac; done
[ -n "$PLUGIN" ] || { echo "usage: $0 <Plugin> [--live] [--fix]" >&2; exit 2; }
DIR="$ROOT/plugins/$PLUGIN"
[ -f "$DIR/app/build.gradle" ] || { echo "check-download-links: no plugin at plugins/$PLUGIN" >&2; exit 2; }

VER="$(sed -nE 's/^[[:space:]]*ext\.PLUGIN_VERSION[[:space:]]*=[[:space:]]*"([^"]+)".*/\1/p' "$DIR/app/build.gradle" | head -1)"
[ -n "$VER" ] || { echo "check-download-links: PLUGIN_VERSION not found in plugins/$PLUGIN/app/build.gradle" >&2; exit 2; }

# The targets a release is built for (scripts/atak-targets.txt). A bullet for a
# target that left the list (5.6 after the 5.9 wave) keeps linking the last
# release built for it: it is checked as an older release, and --fix skips it.
SUPPORTED=" $(grep -vE '^[[:space:]]*(#|$)' "$ROOT/scripts/atak-targets.txt" | tr '\n' ' ')"
older() { # <a> <b>: a is a lower version than b
  [ "$1" != "$2" ] && [ "$(printf '%s\n%s\n' "$1" "$2" | sort -t. -k1,1n -k2,2n -k3,3n | head -1)" = "$1" ]; }

# --fix re-stamps the block to PLUGIN_VERSION before checking it: the bold
# download line, the guide's version header, and every release-asset link's tag
# and APK name. Nothing else in either file is touched (STATUS keeps its history).
# submission-zip.sh runs it, so the block moves with the version bump: Cursorwerx
# 0.3 and 0.4 both reached the ship prompt still linking the release before.
if [ "$FIX" = 1 ]; then
  for f in README.md docs/USER_GUIDE.md; do
    [ -f "$DIR/$f" ] || continue
    VER="$VER" PLUGIN="$PLUGIN" SUPPORTED="$SUPPORTED" perl -0pi -e '
      my ($v, $p, $sup) = ($ENV{VER}, $ENV{PLUGIN}, $ENV{SUPPORTED});
      s/^(\*\*Download .*?) [0-9][0-9.]*\*\*/$1 $v**/mg;
      s/^\*\*Version [0-9][0-9.]* /**Version $v /mg;
      s#(https://github\.com/[A-Za-z0-9._-]+/[A-Za-z0-9._-]+/releases/download/)v[0-9][0-9.]*/ATAK-Plugin-\Q$p\E-[0-9][0-9.]*--([0-9.]+)-civ#index($sup, " $2 ") >= 0 ? "${1}v$v/ATAK-Plugin-$p-$v--$2-civ" : $&#ge;
    ' "$DIR/$f"
  done
fi

fail=0
finding() { echo "  FAIL: $*"; fail=1; }

for f in README.md docs/USER_GUIDE.md; do
  p="$DIR/$f"
  [ -f "$p" ] || { finding "$f is missing"; continue; }
  # the bold download line names the version being shipped
  if ! grep -qE "^\*\*Download .* $VER\*\*" "$p"; then
    got="$(grep -oE '^\*\*Download [^*]*\*\*' "$p" | head -1)"
    finding "$f: download line does not say $VER (found: ${got:-none})"
  fi
  # the guide's version header, where present
  if [ "$f" = docs/USER_GUIDE.md ] && grep -qE '^\*\*Version [0-9.]+ ' "$p" \
     && ! grep -qE "^\*\*Version $VER " "$p"; then
    finding "$f: version header is not $VER ($(grep -oE '^\*\*Version [0-9.]+' "$p" | head -1))"
  fi
  # every release-asset link is this version's tag and this version's APK name
  links="$(grep -oE 'https://github\.com/takwerx/[A-Za-z0-9._-]+/releases/download/[^ )]+' "$p" | sort -u)"
  [ -n "$links" ] || finding "$f: no release download links"
  for u in $links; do
    case "$u" in
      */releases/download/v"$VER"/ATAK-Plugin-"$PLUGIN"-"$VER"--*-civ-release.apk) ;;
      *) # a target that left atak-targets.txt keeps the last release built for it
         lv="$(echo "$u" | sed -nE "s#.*/releases/download/v([0-9.]+)/ATAK-Plugin-$PLUGIN-([0-9.]+)--([0-9.]+)-civ-release\.apk\$#\1 \2 \3#p")"
         set -- $lv
         if [ $# = 3 ] && [ "$1" = "$2" ] && case "$SUPPORTED" in *" $3 "*) false ;; *) true ;; esac && older "$1" "$VER"; then :
         else finding "$f: link is not a v$VER asset: $u"; fi ;;
    esac
  done
done

# when this version's signed APKs are staged, each one must be linked from the
# README (dist/signed keeps every past release, so match the version)
SIGNED_DIR="${ATAK_DIST:-$HOME/atak-dist}/signed"   # one place for every checkout (env.sh)
if ls "$SIGNED_DIR"/ATAK-Plugin-"$PLUGIN"-"$VER"--*.apk >/dev/null 2>&1; then
  for a in "$SIGNED_DIR"/ATAK-Plugin-"$PLUGIN"-"$VER"--*.apk; do
    b="$(basename "$a")"
    grep -q "/$b" "$DIR/README.md" || finding "dist/signed/$b is not linked from README.md"
  done
fi

if [ "$LIVE" = 1 ]; then
  for u in $(grep -ohE 'https://github\.com/takwerx/[A-Za-z0-9._-]+/releases/download/[^ )]+' "$DIR/README.md" "$DIR/docs/USER_GUIDE.md" 2>/dev/null | sort -u); do
    code="$(curl -sIL -o /dev/null -w '%{http_code}' --max-time 20 "$u")"
    if [ "$code" = 200 ]; then echo "  200  $u"; else finding "$code  $u"; fi
  done
fi

if [ "$fail" = 0 ]; then
  suffix=""; [ "$LIVE" = 1 ] && suffix=", all resolve"
  echo "check-download-links: PASS ($PLUGIN $VER: README and guide link the v$VER assets$suffix)"
  exit 0
fi
echo "check-download-links: FAIL ($PLUGIN $VER): fix the download block at the top of README.md and docs/USER_GUIDE.md before the subtree push" >&2
exit 1
