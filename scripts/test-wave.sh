#!/usr/bin/env bash
# Test for scripts/wave.sh (ops #1963).
#
#   ./scripts/test-wave.sh                 # test the script in this repo
#   ./scripts/test-wave.sh /path/to.sh     # test another copy
#
# Builds a scratch origin with three fake plugins (Beta, Gamma, Zulu) and a wave
# like the ATAK 5.9 one: a shared base branch that also fixes Zulu, then one
# branch per plugin cut from it. Checks the ship order (Zulu first, though it
# sorts last), the stage of each plugin, the zip and APK lists, every refusal,
# the merge dry run, and preflight end to end with stub checks. Then a +target
# branch (the shipped version plus a link for a new ATAK target): planned with
# the new target only, never skipped as shipped; and check-version-code.sh
# --live --adds-target against a stub gh. Needs no device,
# no network and no SDK; touches nothing outside a temp directory.
set -uo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
SCRIPT="${1:-$HERE/wave.sh}"
[ -f "$SCRIPT" ] || { echo "error: no script at $SCRIPT" >&2; exit 2; }

T="$(mktemp -d)"
trap 'rm -rf "$T"' EXIT
export ATAK_DIST="$T/dist" ATAK_SDK="$T/sdk" WAVE_WT="$T/wave-wt"
export GIT_AUTHOR_NAME=test GIT_AUTHOR_EMAIL=test@localhost GIT_COMMITTER_NAME=test GIT_COMMITTER_EMAIL=test@localhost
unset WAVE_NO_FETCH
mkdir -p "$ATAK_DIST/signed" "$ATAK_SDK"
git init -q --bare -b main "$T/origin.git"
git clone -q "$T/origin.git" "$T/repo" 2>/dev/null
R="$T/repo"
gr() { git -C "$R" -c commit.gpgsign=false -c core.hooksPath=/dev/null "$@"; }

plugin() { # <Name> <version> [ATAK targets the README links, default "5.8.0 5.9.0"]
    mkdir -p "$R/plugins/$1/app"
    printf 'android {\n    ext.PLUGIN_VERSION = "%s"\n}\n' "$2" > "$R/plugins/$1/app/build.gradle"
    {
        echo "# $1"
        for a in ${3:-5.8.0 5.9.0}; do
            echo "https://github.com/takwerx/$1/releases/download/v$2/ATAK-Plugin-$1-$2--$a-civ-release.apk"
        done
        echo "All releases: https://github.com/takwerx/$1/releases"
    } > "$R/plugins/$1/README.md"
}
commit() { gr add -A && gr commit -q -m "$1"; }

# main: three plugins at 0.1, the shared tool, and stub checks for preflight.
mkdir -p "$R/scripts"
cp "$SCRIPT" "$R/scripts/wave.sh"
cp "$HERE/env.sh" "$R/scripts/env.sh"
printf '# test list\nOldie folded into Beta\n' > "$R/scripts/retired-plugins.txt"
for s in publish-scrub check-download-links sync-public-repo; do
    printf '#!/usr/bin/env bash\nexit 0\n' > "$R/scripts/$s.sh"
done
# The version-code stub logs how preflight calls it (+target adds --adds-target).
VCLOG="$T/version-code-calls.log"
printf '#!/usr/bin/env bash\necho "$*" >> "%s"\n' "$VCLOG" > "$R/scripts/check-version-code.sh"
# FirstNet fails for Beta only, so one preflight row is FAIL.
printf '#!/usr/bin/env bash\n[ "$1" != Beta ]\n' > "$R/scripts/check-firstnet.sh"
printf '#!/usr/bin/env bash\nexit 0\n' > "$R/scripts/worktree.sh"
chmod +x "$R"/scripts/*.sh
echo one > "$R/scripts/tool.txt"
for p in Beta Gamma Oldie Zulu; do plugin "$p" 0.1; done
commit "main"
gr push -q origin main

# The shared base: a tool change and a fix inside Zulu (the FOBS case).
gr checkout -q -b w/x-base
echo two > "$R/scripts/tool.txt"
echo fix > "$R/plugins/Zulu/app/fix.txt"
commit "base"
gr checkout -q -b w/x-zulu-v0.2
plugin Zulu 0.2; commit "Zulu 0.2"
gr checkout -q w/x-base
gr checkout -q -b w/x-beta-v0.2
plugin Beta 0.2; echo code > "$R/plugins/Beta/app/code.txt"; commit "Beta 0.2"
echo note > "$R/plugins/Beta/notes.txt"; commit "WIP notes"
gr push -q origin w/x-base w/x-zulu-v0.2 w/x-beta-v0.2

wave() { bash "$R/scripts/wave.sh" "$@" 2>&1; }
mkzip()  { : > "$ATAK_DIST/$1-$2-$3.zip"; }
mksign() { : > "$ATAK_DIST/signed/ATAK-Plugin-$1-$2--$3-civ-release.apk"; }

PASS=0; FAILN=0
ok()  { PASS=$((PASS + 1)); echo "  ok    $1"; }
bad() { FAILN=$((FAILN + 1)); echo "  FAIL  $1"; }
has()  { case "$2" in *"$3"*) ok "$1" ;; *) bad "$1 (wanted '$3' in: $(echo "$2" | tr '\n' ' '))" ;; esac; }
hasnt(){ case "$2" in *"$3"*) bad "$1 (did not want '$3' in: $(echo "$2" | tr '\n' ' '))" ;; *) ok "$1" ;; esac; }
rc_is(){ [ "$2" = "$3" ] && ok "$1" || bad "$1 (rc $2, wanted $3)"; }

echo "plan before any zip"
out="$(wave plan w/x-)"; rc=$?
rc_is "plan passes with no zips (the stage says so)" "$rc" 0
has "base branch is listed as not a plugin branch" "$out" "not a plugin branch: w/x-base"
has "Zulu ships first: another branch changes it" "$out" "1   Zulu"
has "Beta ships second" "$out" "2   Beta"
has "stage needs-zips" "$out" "needs-zips"
has "targets come from the README" "$out" "5.8.0 5.9.0"
has "dry run is clean" "$out" "2 merges in this order are clean"
has "the tak.gov count is printed" "$out" "tak.gov: 4 submission(s) for 2 plugin(s)"

echo "zips and signing"
for a in 5.8.0 5.9.0; do mkzip Zulu 0.2 $a; mkzip Beta 0.2 $a; done
out="$(wave plan w/x-)"; rc=$?
rc_is "plan passes with every zip" "$rc" 0
has "stage to-tak.gov" "$out" "to-tak.gov"
out="$(bash "$R/scripts/wave.sh" zips w/x- 2>/dev/null)"; rc=$?
rc_is "zips rc 0" "$rc" 0
[ "$(printf '%s\n' "$out" | grep -c '\.zip$')" = 4 ] && ok "zips lists 4 zips" || bad "zips lists 4 zips (got: $out)"
mksign Zulu 0.2 5.8.0
out="$(bash "$R/scripts/wave.sh" zips w/x- 2>/dev/null)"
hasnt "zips leaves out a target that is signed" "$out" "Zulu-0.2-5.8.0.zip"
has "zips keeps the other Zulu target" "$out" "Zulu-0.2-5.9.0.zip"
out="$(wave plan w/x-)"
has "stage part-signed" "$out" "part-signed"
out="$(wave apks w/x- 5.9.0)"; rc=$?
rc_is "apks fails while a target is unsigned" "$rc" 1
has "apks names the missing APK" "$out" "not signed yet"
out="$(wave preflight w/x-)"; rc=$?
rc_is "preflight refuses before every APK is signed" "$rc" 1
has "preflight says to run /takgov" "$out" "run /takgov first"
[ ! -e "$WAVE_WT" ] && ok "preflight made no worktree before it refused" || bad "preflight made a worktree before it refused"

echo "stale zip"
touch -t 200001010000 "$ATAK_DIST/Beta-0.2-5.9.0.zip"
out="$(wave plan w/x-)"; rc=$?
rc_is "plan fails on a zip older than the APK's last change" "$rc" 1
has "stage zips-stale" "$out" "zips-stale"
touch "$ATAK_DIST/Beta-0.2-5.9.0.zip"

echo "all signed: apks and preflight"
for a in 5.8.0 5.9.0; do mksign Zulu 0.2 $a; mksign Beta 0.2 $a; done
out="$(bash "$R/scripts/wave.sh" apks w/x- 5.9.0 2>/dev/null)"; rc=$?
rc_is "apks rc 0" "$rc" 0
[ "$(printf '%s\n' "$out" | grep -c '5.9.0-civ-release.apk$')" = 2 ] && ok "apks lists both 5.9.0 APKs" || bad "apks lists both 5.9.0 APKs (got: $out)"
out="$(bash "$R/scripts/wave.sh" zips w/x- 2>/dev/null)"
[ -z "$out" ] && ok "zips is empty when all is signed" || bad "zips is empty when all is signed (got: $out)"
out="$(wave preflight w/x-)"; rc=$?
rc_is "preflight fails: Beta fails a check" "$rc" 1
has "preflight row for Zulu passes" "$out" "Zulu             0.2      PASS   PASS   PASS   PASS   PASS"
has "preflight row for Beta shows the FirstNet FAIL" "$out" "Beta             0.2      PASS   PASS   PASS   PASS   FAIL"
has "a new version's version-code check is --signed --live" "$(cat "$VCLOG")" "Zulu --signed --live"
hasnt "a new version's check has no --adds-target" "$(cat "$VCLOG")" "--adds-target"
hasnt "no +target plugin, no upload line" "$out" "gh release upload"
has "commit scan finds the WIP commit" "$out" "1 to acknowledge"
has "preflight points at the log" "$out" "log: "
[ "$(git -C "$WAVE_WT" rev-parse HEAD)" = "$(gr rev-parse origin/main)" ] && ok "wave worktree goes back to origin/main" || bad "wave worktree goes back to origin/main"
[ "$(gr rev-parse --abbrev-ref HEAD)" = w/x-beta-v0.2 ] && ok "the main checkout is not touched" || bad "the main checkout is not touched"

echo "a version already on main is left out"
gr checkout -q main
gr merge -q --no-ff -m "Merge zulu-v0.2" origin/w/x-zulu-v0.2
gr push -q origin main
out="$(wave plan w/x-)"; rc=$?
rc_is "plan passes after Zulu ships" "$rc" 0
has "Zulu is listed as on main" "$out" "already on main: Zulu 0.2"
has "only Beta is left" "$out" "1 to ship"

echo "refusals"
# The name says one version, build.gradle another.
gr push -q origin origin/w/x-beta-v0.2:refs/heads/w/n-beta-v0.3
out="$(wave plan w/n-)"; rc=$?
rc_is "plan fails on a name/version mismatch" "$rc" 1
has "mismatch is named" "$out" "the branch name says 0.3"
# A plugin branch that changes a plugin with no branch in the wave.
gr checkout -q -b w/g-beta-v0.2 origin/w/x-beta-v0.2
echo oops > "$R/plugins/Gamma/oops.txt"; commit "touch Gamma"
gr push -q origin w/g-beta-v0.2
out="$(wave plan w/g-)"; rc=$?
rc_is "plan fails when a branch changes a plugin outside the wave" "$rc" 1
has "the plugin outside the wave is named" "$out" "changes plugins/Gamma, which has no branch"
# Two branches that change one shared file two ways.
gr checkout -q -b w/c-beta-v0.2 origin/w/x-beta-v0.2
echo beta > "$R/scripts/tool.txt"; commit "Beta tool"
gr checkout -q -b w/c-gamma-v0.2 origin/main
plugin Gamma 0.2; echo code > "$R/plugins/Gamma/app/code.txt"; echo gamma > "$R/scripts/tool.txt"; commit "Gamma tool"
gr push -q origin w/c-beta-v0.2 w/c-gamma-v0.2
out="$(wave plan w/c-)"; rc=$?
rc_is "plan fails on a merge conflict" "$rc" 1
has "the conflicting merge is named" "$out" "merge 2 (Gamma) conflicts"
# main changes a plugin after its branch was cut.
gr checkout -q main
echo late > "$R/plugins/Beta/late.txt"; commit "late Beta change on main"
gr push -q origin main
out="$(wave plan w/x-)"; rc=$?
rc_is "plan fails when main changed the plugin after the cut" "$rc" 1
has "the stale branch is named" "$out" "Beta: after its merge, plugins/Beta on main is not the branch's"
# A version bump with nothing else inside the APK (ops #1963: 15 of 21 plugins).
gr checkout -q -b w/b-gamma-v0.2 origin/main
plugin Gamma 0.2; echo doc > "$R/plugins/Gamma/notes.txt"; commit "Gamma 0.2: version only"
gr checkout -q -b w/r-oldie-v0.2 origin/main
plugin Oldie 0.2; echo code > "$R/plugins/Oldie/app/code.txt"; commit "Oldie 0.2"
gr push -q origin w/b-gamma-v0.2 w/r-oldie-v0.2
out="$(wave plan w/b-)"; rc=$?
rc_is "plan fails on a version bump with no change inside the APK" "$rc" 1
has "the bump-only branch is named with its shipped version" "$out" "only the version changes inside the APK (0.1 -> 0.2)"
has "it says to build the target at the shipped version" "$out" "build the target at 0.1"
out="$(wave plan w/r-)"; rc=$?
rc_is "plan fails on a retired plugin" "$rc" 1
has "the retired plugin is named with its note" "$out" "Oldie is retired (folded into Beta)"
out="$(wave plan)"; rc=$?
rc_is "no prefix is a usage error" "$rc" 2

echo "+target: a new ATAK target for the version already shipped (ops #1963)"
# main has Gamma 0.1 for ATAK 5.8.0 only; the branch keeps 0.1 and adds the 5.9.0 link.
gr checkout -q main
plugin Gamma 0.1 "5.8.0"; commit "Gamma 0.1 shipped for 5.8.0 only"
gr push -q origin main
gr checkout -q -b w/t-gamma-v0.1 origin/main
plugin Gamma 0.1 "5.8.0 5.9.0"; commit "Gamma: link ATAK 5.9.0"
gr push -q origin w/t-gamma-v0.1
out="$(wave plan w/t-)"; rc=$?
rc_is "plan passes on a +target branch" "$rc" 0
hasnt "a +target branch is not skipped as already on main" "$out" "already on main: Gamma"
has "the +target branch is planned" "$out" "1 to ship"
has "its row: kind +target, the new target only" "$out" "1   Gamma            0.1      +target  5.9.0 "
hasnt "the shipped target is not rebuilt" "$out" "5.8.0 5.9.0"
has "the count is 1 zip, not one per target" "$out" "tak.gov: 1 submission(s) for 1 plugin(s)"
has "one line of why for the zip" "$out" "Gamma 0.1 for ATAK 5.9.0: +target, a new ATAK target for the shipped 0.1"
mkzip Gamma 0.1 5.9.0
out="$(bash "$R/scripts/wave.sh" zips w/t- 2>/dev/null)"; rc=$?
rc_is "zips rc 0 for +target" "$rc" 0
[ "$out" = "$ATAK_DIST/Gamma-0.1-5.9.0.zip" ] && ok "zips lists only the new target's zip" || bad "zips lists only the new target's zip (got: $out)"
mksign Gamma 0.1 5.9.0
: > "$VCLOG"
out="$(wave preflight w/t-)"; rc=$?
rc_is "preflight passes for +target" "$rc" 0
has "a +target version-code check adds --adds-target" "$(cat "$VCLOG")" "Gamma --signed --live --adds-target"
has "preflight prints the upload into the live release" "$out" \
    "gh release upload v0.1 $ATAK_DIST/signed/ATAK-Plugin-Gamma-0.1--5.9.0-civ-release.apk --repo takwerx/Gamma"
has "it says when the upload runs" "$out" "BEFORE its subtree push"
# A new version's plan says why too.
out="$(wave plan w/c-)"
has "a new version's why names the change" "$out" "Gamma 0.2 for ATAK 5.8.0: new version 0.1 -> 0.2 (plugins/Gamma/app/code.txt changed inside the APK)"
hasnt "a signed target gets no why line" "$out" "Beta 0.2 for ATAK"

echo "+target refusals"
gr checkout -q -b w/u-gamma-v0.1 origin/main
plugin Gamma 0.1 "5.8.0 5.9.0"; echo code > "$R/plugins/Gamma/app/code.txt"; commit "Gamma: 5.9.0 link and a code change"
gr checkout -q -b w/o-oldie-v0.1 origin/main
plugin Oldie 0.1 "5.8.0 5.9.0 6.0.0"; commit "Oldie: link 6.0.0"
gr checkout -q -b w/s-gamma-v0.1 origin/main
echo doc > "$R/plugins/Gamma/notes.txt"; commit "Gamma: no new link"
gr push -q origin w/u-gamma-v0.1 w/o-oldie-v0.1 w/s-gamma-v0.1
out="$(wave plan w/u-)"; rc=$?
rc_is "plan fails on a +target branch that changes code inside the APK" "$rc" 1
has "it says a code change is a new version" "$out" "plugins/Gamma/app/code.txt changes inside the APK. A code change is a new version"
out="$(wave plan w/o-)"; rc=$?
rc_is "plan fails on a +target branch of a retired plugin" "$rc" 1
has "the retired +target plugin is named" "$out" "Oldie is retired (folded into Beta)"
out="$(wave plan w/s-)"; rc=$?
rc_is "a shipped version with no new link still passes" "$rc" 0
has "a shipped version with no new link is still already on main" "$out" "already on main: Gamma 0.1"

echo "check-version-code --live --adds-target (stub gh)"
V="$T/vc"
mkdir -p "$V/scripts" "$V/plugins/Vee/app" "$V/signed" "$V/bin"
cp "$HERE/check-version-code.sh" "$V/scripts/"
printf 'ext.PLUGIN_VERSION = "0.2"\next.PLUGIN_VERSION_CODE = 1 // ATAK_VERSION.tokenize\ndefaultConfig.versionCode = PLUGIN_VERSION_CODE\n' > "$V/plugins/Vee/app/build.gradle"
printf 'All releases: https://github.com/takwerx/Vee/releases\n' > "$V/plugins/Vee/README.md"
printf '#!/usr/bin/env bash\nprintf "%%s\\n" $GH_TAGS\n' > "$V/bin/gh"
chmod +x "$V/bin/gh"
vc() { GH_TAGS="$1" ATAK_SIGNED_DIR="$V/signed" PATH="$V/bin:$PATH" bash "$V/scripts/check-version-code.sh" Vee "${@:2}" 2>&1; }
out="$(vc "v0.1 v0.2" --live --adds-target)"; rc=$?
rc_is "--adds-target passes when v0.2 is live and nothing is newer" "$rc" 0
has "it says the live release gets the target" "$out" "v0.2 is live and gets the new target"
out="$(vc "v0.1" --live --adds-target)"; rc=$?
rc_is "--adds-target fails when v0.2 is not live" "$rc" 1
has "it names the missing release" "$out" "has no release v0.2 to add the new target to"
out="$(vc "v0.1 v0.2 v0.3" --live --adds-target)"; rc=$?
rc_is "--adds-target fails when a newer release is live" "$rc" 1
has "it names the newer release" "$out" "already has release v0.3"
out="$(vc "v0.1 v0.2" --live)"; rc=$?
rc_is "without --adds-target the live v0.2 is a finding" "$rc" 1
out="$(vc "v0.1" --adds-target)"; rc=$?
rc_is "--adds-target without --live is a usage error" "$rc" 2

echo
echo "test-wave: $PASS passed, $FAILN failed"
[ "$FAILN" = 0 ]
