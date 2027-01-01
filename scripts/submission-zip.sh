#!/usr/bin/env bash
# Build a tak.gov source-submission zip for a plugin, then verify it.
#
#   ./scripts/submission-zip.sh <PluginName> [--no-build]
#
# tak.gov builds the plugin FROM SOURCE — you submit a zip of the source tree, not an
# APK. Rules encoded here (per TAK_GOV_SUBMISSION_INSTRUCTIONS in the notes repo):
#   - every path inside the zip must sit under a single "<PluginName>/" root
#   - the zip must be created from the PARENT of the project directory
#   - gradle/wrapper/gradle-wrapper.jar MUST be included (tak.gov runs ./gradlew)
#   - .takdev/, app/libs/, build output, local.properties and keystores must NOT
#   - docs/user_manual/ IS included when present; tak.gov builds the PDF from it
#   - the root folder name becomes the APK name
#
# By default the zip is extracted to a temp dir and built, because a zip that does not
# build from a clean extract will not build on tak.gov either.

set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
# shellcheck source=./env.sh
source "$REPO_ROOT/scripts/env.sh"

NAME="${1:-}"
DO_BUILD=1
[ "${2:-}" = "--no-build" ] && DO_BUILD=0

[ -n "$NAME" ] || { echo "usage: $0 <PluginName> [--no-build]" >&2; exit 1; }

# A retired plugin ships nowhere, so it gets no tak.gov build (ops #1963:
# four UAS Flight Plan builds went up after it had been folded into AirAware).
RETIRED="$(awk -v p="$NAME" '!/^#/ && $1 == p { $1 = ""; sub(/^ +/, ""); print; exit }' \
    "$REPO_ROOT/scripts/retired-plugins.txt" 2>/dev/null)"
[ -z "$RETIRED" ] || { echo "error: $NAME is retired ($RETIRED); not zipping it" >&2; exit 1; }

PARENT="$REPO_ROOT/plugins"
PROJECT="$PARENT/$NAME"
# One place for every checkout's zips: there is a worktree per plugin, and a
# zip written into one checkout was looked for in another twice. env.sh sets
# ATAK_DIST (~/atak-dist); `dist` in each checkout is a symlink to it.
DIST="$ATAK_DIST"

[ -d "$PROJECT" ] || { echo "error: no plugin at $PROJECT" >&2; exit 1; }

# Naming convention: <Name>-<PLUGIN_VERSION>-<ATAK_VERSION>.zip, both read from
# the tree being zipped, so the filename always says what is inside. One zip per
# ATAK target: retarget ext.ATAK_VERSION in app/build.gradle (and sdk.path in
# local.properties for the verify build), re-run this script, restore.
PLUGIN_VERSION=$(sed -n "s/.*ext.PLUGIN_VERSION *= *[\"']\([^\"']*\)[\"'].*/\1/p" "$PROJECT/app/build.gradle" | head -1)
ATAK_VERSION=$(sed -n "s/.*ext.ATAK_VERSION *= *[\"']\([^\"']*\)[\"'].*/\1/p" "$PROJECT/app/build.gradle" | head -1)
[ -n "$PLUGIN_VERSION" ] && [ -n "$ATAK_VERSION" ] || {
    echo "error: could not read PLUGIN_VERSION/ATAK_VERSION from $PROJECT/app/build.gradle" >&2; exit 1; }
OUT="$DIST/$NAME-$PLUGIN_VERSION-$ATAK_VERSION.zip"

# Only the targets in scripts/atak-targets.txt get a build. tak.gov keeps the
# last three ATAK versions; TAKwerx Market 1.14 still went up with a 5.6 zip on
# 2026-12-28, two weeks after 5.6 was dropped, because nothing here knew.
grep -qxF "$ATAK_VERSION" <(grep -vE '^[[:space:]]*(#|$)' "$REPO_ROOT/scripts/atak-targets.txt") || {
    echo "error: ATAK $ATAK_VERSION is not a supported target (scripts/atak-targets.txt: $(grep -vE '^[[:space:]]*(#|$)' "$REPO_ROOT/scripts/atak-targets.txt" | tr '\n' ' '))" >&2; exit 1; }

# A release must be an update the fleet's MDM can push: above every release
# already signed, and never the same version twice for one target. Watchtower
# refused Cam Depot 1.2 over 1.1 because both carried versionCode 1; the code
# now comes from PLUGIN_VERSION, and this refuses to zip a version that is not
# higher than what dist/signed/ already holds for this target.
echo "==> version code (the MDM must see this as an update)"
"$REPO_ROOT/scripts/check-version-code.sh" "$NAME" --target "$ATAK_VERSION" || {
    echo "error: not zipping a version an MDM could not push as an update — bump PLUGIN_VERSION" >&2; exit 1; }

# FirstNet gives the device IPv6, and some agency firewalls reject FirstNet's
# IPv6 or never answer it (Census, EPA; Sit Rep in Arlington VA, 2026-11-17).
# No desk test sees it, so every host the plugin calls has a probe result from a
# FirstNet device, and a host that fails there needs the IPv4 fallback.
echo "==> FirstNet (every server the plugin calls works from FirstNet LTE)"
"$REPO_ROOT/scripts/check-firstnet.sh" "$NAME" || {
    echo "error: probe new hosts with check-firstnet.sh --probe $NAME on a FirstNet device, or add the IPv4 fallback" >&2; exit 1; }

PF="${ATAK_PREFLIGHT:-$HOME/atak-plugin-preflight}"
# Josh Fuller's preflight scans the source the way the pipeline's reviewers
# will: semgrep rules, secrets, dependencies. It is his tool and moves fast, so
# pull the latest every run rather than keeping a copy. PREFLIGHT_ARGS passes
# flags through (e.g. --allow-gaps); PREFLIGHT_SKIP=1 skips it on purpose.
echo "==> preflight (joshuafuller/atak-plugin-preflight)"
if [ "${PREFLIGHT_SKIP:-}" = 1 ]; then
    echo "    skipped: PREFLIGHT_SKIP=1"
elif [ -f "$PF/preflight.py" ]; then
    git -C "$PF" pull -q --ff-only 2>/dev/null \
        || echo "    warning: could not update $PF, running the copy on disk"
    # shellcheck disable=SC2086
    python3 "$PF/preflight.py" ${PREFLIGHT_ARGS:-} "$PROJECT" || {
        echo "error: preflight is not clean; read its report and fix the source (PREFLIGHT_ARGS=--allow-gaps for a missing scanner)" >&2; exit 1; }
else
    echo "    not installed: git clone https://github.com/joshuafuller/atak-plugin-preflight.git \"$PF\""
fi

# Manual pictures, before anything is built. A release that changes a screen
# the manual shows has to carry new pictures of it, and a picture of the
# plugin's own UI (pane, dialog, menu, settings) is shot on the dev phone and
# cropped: the DEVELOPER BUILD watermark is on the map, never inside the crop.
# So it rides this submission; only map shots wait for a signed build.
# Atmosphere 0.3 went to tak.gov on 2026-09-28 with two stale UI pictures and
# had to be resubmitted as 0.4 (operator: "anytime we can take and crop use
# the dev build and not waste a trip").
echo "==> manual pictures (did this release change a screen?)"
if [ -d "$PROJECT/docs/user_manual" ]; then
    PIC_BASE="$(git -C "$REPO_ROOT" merge-base HEAD main 2>/dev/null || true)"
    REL="${PROJECT#"$REPO_ROOT"/}"
    if [ -n "$PIC_BASE" ]; then
        UI_CHANGED="$(git -C "$REPO_ROOT" diff --name-only "$PIC_BASE" -- "$REL/app/src/main" \
            | grep -E '/res/layout/|/res/values/strings\.xml$|/ui/' || true)"
        PICS_CHANGED="$(git -C "$REPO_ROOT" diff --name-only "$PIC_BASE" -- "$REL/docs/user_manual" \
            | grep -Ei '\.(png|jpe?g)$' || true)"
        if [ -z "$UI_CHANGED" ]; then
            echo "  PASS  no layout, string or UI code changed since main"
        elif [ -n "$PICS_CHANGED" ]; then
            echo "  PASS  screens changed and $(echo "$PICS_CHANGED" | wc -l | tr -d ' ') manual picture(s) changed with them"
        elif [ "${PICTURES_CHECKED:-}" = 1 ]; then
            echo "  PASS  screens changed, no manual picture; PICTURES_CHECKED=1 says none is needed now"
        else
            echo "  STOP  this release changes screens and no manual picture:"
            echo "$UI_CHANGED" | sed 's/^/          /'
            echo "        Does the manual show any of them? Pane, dialog, menu or settings:"
            echo "        retake them NOW on the dev phone and crop to the pane or dialog --"
            echo "        the watermark is on the map, not in the crop -- then zip again."
            echo "        Only map shots wait for the signed build. If no manual picture"
            echo "        shows a changed screen, or only map shots do, rerun with"
            echo "        PICTURES_CHECKED=1 and say which in the handoff."
            exit 1
        fi
    else
        echo "  WARN  no merge base with main; check the manual pictures by hand"
    fi
else
    echo "  PASS  no manual in this plugin"
fi

# The branch must contain every commit on main. Shared release rules reach
# main on their own tooling ship, and a plugin branch that has not merged main
# builds without them: FOBS 0.5's zips were built on 2026-09-06 without the
# versionCode gate that camdepot-v1.3 had already added.
echo "==> branch contains main (shared rules current; merged in now if it was not)"
"$REPO_ROOT/scripts/check-main-merged.sh" --merge || {
    echo "error: not zipping from a branch behind main; see above for why main could not be merged in" >&2; exit 1; }

# The download block at the top of README and guide names the version, and the
# zip carries the README. Re-stamp it to PLUGIN_VERSION here and commit, so the
# bump and the block move together: Cursorwerx 0.3 and 0.4 both reached the
# ship prompt still linking the release before, fixed by hand each time.
echo "==> download block names $PLUGIN_VERSION (re-stamped and committed if it did not)"
"$REPO_ROOT/scripts/check-download-links.sh" "$NAME" --fix >/dev/null 2>&1 || true
if ! git -C "$REPO_ROOT" diff --quiet -- "plugins/$NAME/README.md" "plugins/$NAME/docs/USER_GUIDE.md"; then
    git -C "$REPO_ROOT" commit -q -m "$NAME $PLUGIN_VERSION: download block names the v$PLUGIN_VERSION release" \
        -- "plugins/$NAME/README.md" "plugins/$NAME/docs/USER_GUIDE.md" || {
        echo "error: could not commit the re-stamped download block" >&2; exit 1; }
    echo "  PASS  re-stamped to $PLUGIN_VERSION and committed ($(git -C "$REPO_ROOT" log -1 --format=%h))"
else
    echo "  PASS  already $PLUGIN_VERSION"
fi

mkdir -p "$DIST"
rm -f "$OUT"

# zip aborts on a path that does not exist, so only pass the ones that do.
CANDIDATES=(
    "$NAME/app/build.gradle"
    "$NAME/app/proguard-gradle.txt"
    "$NAME/app/proguard-gradle-repackage.txt"
    "$NAME/app/src/test/"
    "$NAME/app/src/main/AndroidManifest.xml"
    "$NAME/app/src/main/assets/"
    "$NAME/app/src/main/res/"
    "$NAME/app/src/main/java/"
    # Native code (ndkBuild): Android.mk and the C/C++ it names. Left out, the
    # clean-extract build dies on "ndkBuild.path ... Android.mk doesn't exist"
    # (FireCast, 2026-10-29, the first plugin with a cpp/ tree).
    "$NAME/app/src/main/cpp/"
    "$NAME/app/src/gov/"
    "$NAME/template.local.properties"
    "$NAME/README.md"
    # The submission is a source tree, and a source drop with no license is the
    # same problem as a public repo with none. LICENSE is the verbatim AGPL;
    # LICENSE-EXCEPTION.md carries the §7 permission for the TAK Software that
    # makes an ATAK plugin distributable under it at all, and the provenance
    # list naming what came from the SDK template.
    "$NAME/LICENSE"
    "$NAME/LICENSE-EXCEPTION.md"
    "$NAME/docs/user_manual/"
    "$NAME/gradle/"
    "$NAME/gradlew"
    "$NAME/gradlew.bat"
    "$NAME/build.gradle"
    "$NAME/gradle.properties"
    "$NAME/settings.gradle"
)

INCLUDE=()
for path in "${CANDIDATES[@]}"; do
    if [ -e "$PARENT/$path" ]; then
        INCLUDE+=("$path")
    else
        echo "    (skipping absent $path)"
    fi
done

echo "==> zipping from $PARENT"
# usermanual.pdf is BUILD OUTPUT that lands in the source tree: a local
# `-PbuildManual` run writes it into app/src/main/assets/, which is zipped
# wholesale. tak.gov compiles the manual from docs/user_manual/ itself, so a
# stale local PDF riding along would be both wrong and megabytes of it.
( cd "$PARENT" && zip -rq "$OUT" "${INCLUDE[@]}" \
    -x "*.DS_Store" "*/.git/*" "$NAME/app/src/main/assets/usermanual.pdf" )

# --- point of contact ---------------------------------------------------------
# tak.gov wants a contact address in the README. The public repo must never carry
# one: publish-scrub blocks email addresses, and this same README is subtree-pushed
# to the plugin's public GitHub repo verbatim. Those two requirements are only
# compatible if the address never enters the tracked tree at all.
#
# So it lives in the private notes repo and is injected into the README *inside the
# zip*, after the tracked tree has been zipped. The committed README keeps the
# public contact line (name, org, issue tracker), which is correct on its own
# rather than being a template with a hole in it.
POC_FILE="${POC_FILE:-$REPO_ROOT/../atak-plugins-notes/submission-poc.txt}"
if [ -f "$POC_FILE" ]; then
    # A file of comments only is the normal state, and grep matching nothing exits 1 —
    # which under `set -e` would abort the whole script after the zip had been written.
    POC_LINE="$(grep -v '^[[:space:]]*#' "$POC_FILE" 2>/dev/null | sed '/^[[:space:]]*$/d' | head -1 || true)"
fi
if [ -n "${POC_LINE:-}" ]; then
    POC_TMP="$(mktemp -d)"
    ( cd "$POC_TMP" && unzip -q "$OUT" "$NAME/README.md" )
    # Insert directly beneath the existing contact block, keeping the heading intact.
    awk -v poc="$POC_LINE" '
        /^POINT OF CONTACTS$/ { inpoc = 1 }
        inpoc && /^https:\/\// { print; print poc; inpoc = 0; next }
        { print }
    ' "$POC_TMP/$NAME/README.md" > "$POC_TMP/README.new"
    if ! grep -qF "$POC_LINE" "$POC_TMP/README.new"; then
        echo "error: could not place the point of contact in README.md" >&2
        rm -rf "$POC_TMP"; exit 1
    fi
    mv "$POC_TMP/README.new" "$POC_TMP/$NAME/README.md"
    ( cd "$POC_TMP" && zip -q "$OUT" "$NAME/README.md" )
    rm -rf "$POC_TMP"
    echo "==> point of contact injected into the zip's README (not the tracked one)"
elif [ -f "$POC_FILE" ]; then
    echo "==> $POC_FILE holds no address — zip README carries the public contact line only"
else
    echo "==> no $POC_FILE — zip README carries the public contact line only"
fi

echo
echo "==> verifying $OUT"
FAIL=0
check() { # description, offending-lines
    if [ -z "$2" ]; then
        echo "  PASS  $1"
    else
        echo "  FAIL  $1"
        printf '        %s\n' $2
        FAIL=1
    fi
}

SIZE_BYTES=$(wc -c < "$OUT" | tr -d ' ')
SIZE_HUMAN=$(du -h "$OUT" | cut -f1 | tr -d ' ')
# Without a manual a submission is a few hundred KB, and anything larger means the SDK
# jar or build output crept in. A manual legitimately carries its own fonts, title art
# and screenshots, so the ceiling moves -- but it is still a ceiling, and still well
# under the ~30 MB that main.jar alone would add. 16 MB since 2026-10-12: Atmosphere
# 0.14's manual, 120 pictures and a 2 MB vector title page, zipped to 13.2 MB with
# every picture already squeezed, and the gate is for the jar, not the pictures.
if [ -d "$PROJECT/docs/user_manual" ]; then
    SIZE_LIMIT=16000000
    SIZE_NOTE="with the user manual"
else
    SIZE_LIMIT=2000000
    SIZE_NOTE="expected KB, not MB"
fi
if [ "$SIZE_BYTES" -lt "$SIZE_LIMIT" ]; then
    echo "  PASS  size is $SIZE_HUMAN ($SIZE_NOTE)"
else
    echo "  FAIL  size is $SIZE_HUMAN — something large is in the zip"
    FAIL=1
fi

check "every path is under $NAME/"        "$(zipinfo -1 "$OUT" | grep -v "^$NAME/" || true)"
check "no app/libs/ or .takdev/"          "$(zipinfo -1 "$OUT" | grep -E "(libs/|takdev)" || true)"
# docs/user_manual is the one part of docs/ that belongs in the zip: gradle/typst.gradle
# builds the PDF from it when ATAK_CI=1, which is how the manual reaches the plugin's
# assets. Everything else under docs/ -- screenshots for the public repo, icon sources,
# the built PDF itself -- stays out; tak.gov builds the PDF rather than being handed one.
check "no docs/ beyond user_manual"       "$(zipinfo -1 "$OUT" | grep -E "^$NAME/docs/" | grep -v "^$NAME/docs/user_manual/" || true)"
check "no build output"                   "$(zipinfo -1 "$OUT" | grep -E "(/build/|^$NAME/\.gradle/)" || true)"
check "no built manual in assets"         "$(zipinfo -1 "$OUT" | grep -E "^$NAME/app/src/main/assets/usermanual\.pdf$" || true)"
check "only gradle-wrapper.jar as binary" "$(zipinfo -1 "$OUT" | grep -E '\.(jar|aar)$' | grep -v 'gradle-wrapper\.jar' || true)"
check "no real local.properties/keystore" "$(zipinfo -1 "$OUT" | grep -E "local\.properties|keystore" | grep -v 'template\.local\.properties' || true)"

# Capture rather than `grep -q`: under `set -o pipefail`, grep -q exits early, zipinfo
# takes SIGPIPE, and the pipeline reports failure even when the match was found.
WRAPPER_JAR="$(zipinfo -1 "$OUT" | grep 'gradle/wrapper/gradle-wrapper.jar' || true)"
if [ -n "$WRAPPER_JAR" ]; then
    echo "  PASS  gradle-wrapper.jar is included"
else
    echo "  FAIL  gradle-wrapper.jar is MISSING — tak.gov's ./gradlew cannot bootstrap"
    FAIL=1
fi

if grep -q "atakplugin\.$NAME" "$PROJECT/app/proguard-gradle-repackage.txt" 2>/dev/null; then
    echo "  PASS  proguard repackage descriptor is atakplugin.$NAME"
else
    echo "  FAIL  proguard-gradle-repackage.txt is not plugin-specific"
    FAIL=1
fi

if [ "$DO_BUILD" = 1 ]; then
    echo
    echo "==> publish scrub of the zip contents (PII, credentials, forbidden files)"
SCRUB_DIR="$(mktemp -d)"
( cd "$SCRUB_DIR" && unzip -q "$OUT" )
if POC_ALLOW="${POC_LINE:-}" "$REPO_ROOT/scripts/publish-scrub.sh" "$SCRUB_DIR"; then
    echo "  PASS  publish scrub"
else
    echo "  FAIL  publish scrub — see findings above"; FAIL=1
fi
rm -rf "$SCRUB_DIR"

echo "==> clean-extract build test (a zip that fails here fails on tak.gov)"
    TMP="$(mktemp -d)"
    trap 'rm -rf "$TMP"' EXIT
    unzip -q "$OUT" -d "$TMP"
    # Build against the SDK this plugin TARGETS, not whatever ATAK_SDK happens to
    # default to. env.sh pins one version for the repo, and a plugin targeting a
    # different one was being test-built against the wrong API -- which either
    # fails for reasons tak.gov will not see, or passes while hiding a real
    # incompatibility. ext.ATAK_VERSION is the plugin's own answer; the newest
    # installed SDK matching it is the one tak.gov will use.
    WANT="$(sed -n "s/.*ext\.ATAK_VERSION *= *'\([^']*\)'.*/\1/p" \
            "$TMP/$NAME/app/build.gradle" | head -1)"
    BUILD_SDK="$ATAK_SDK"
    if [ -n "$WANT" ]; then
        # Folders holding main.jar only: a downloaded ATAK-CIV-<v>-SDK.zip beside
        # them sorts last and was picked as the SDK (2026-11-18).
        MATCH="$(for d in "$HOME/atak-sdk"/ATAK-CIV-"$WANT"*/; do [ -f "$d/main.jar" ] && echo "${d%/}"; done | sort -V | tail -1)"
        if [ -n "$MATCH" ]; then
            BUILD_SDK="$MATCH"
        else
            echo "  WARN  no SDK found for ATAK_VERSION $WANT; using $ATAK_SDK"
        fi
    fi
    echo "  ..    building against $(basename "$BUILD_SDK") (plugin targets $WANT)"
    cat > "$TMP/$NAME/local.properties" <<EOF
sdk.dir=$ANDROID_HOME
sdk.path=$BUILD_SDK
takdev.plugin=$BUILD_SDK/atak-gradle-takdev.jar
EOF
    # ATAK_CI=1, which is the whole point.
    #
    # Without it gradle/typst.gradle never runs, so this build proved the CODE
    # compiles and said NOTHING about the manual -- while tak.gov builds WITH it.
    # And typst.gradle degrades to a warning when the manual cannot be built, so
    # the failure was silent end to end: every local gate passed, tak.gov produced
    # an APK with no manual in it, and nothing anywhere reported an error. That is
    # how Map Depot shipped a signed release whose manual was missing, on
    # 2026-08-31, with the gap documented in CLAUDE.md the whole time. A rule
    # nobody executes is not a rule, so the script executes it.
    #
    # typst.gradle downloads a linux-musl binary it cannot run here, but prefers a
    # ./typst in the project root if one exists -- so a local typst is linked in
    # when available. Without one the manual check is SKIPPED and says so rather
    # than passing quietly.
    LOCAL_TYPST="$(command -v typst || true)"
    [ -n "$LOCAL_TYPST" ] && ln -sf "$LOCAL_TYPST" "$TMP/$NAME/typst"

    if ( cd "$TMP/$NAME" && ATAK_CI=1 ./gradlew assembleCivDebug -q >/dev/null 2>&1 ); then
        echo "  PASS  extracted zip builds assembleCivDebug (with ATAK_CI=1)"

        # And the manual actually has to be IN the APK. Building without error is
        # not the same as producing something, precisely because typst.gradle warns
        # rather than fails.
        BUILT_APK="$(ls "$TMP/$NAME"/app/build/outputs/apk/civ/debug/*.apk 2>/dev/null | head -1)"

        # The versionCode this APK carries is the one tak.gov's will carry: this
        # build has no .git either. The SDK's getVersionCode() returns 1 here, and
        # a versionCode-1 release is not an update to any MDM -- Watchtower refused
        # Cam Depot 1.2 over 1.1 on 2026-09-06 because both were 1 to it. Every
        # plugin derives the code from PLUGIN_VERSION and the ATAK target as
        # (MAJOR*10000+MINOR*100+PATCH)*10000 + ATAK major*1000+minor*10+patch
        # (PLUGIN_VERSION_CODE in app/build.gradle): one code per target, because
        # an MDM handed two targets of one release under one code and two hashes
        # reports an incompatible build (takwerx/feature-layer#1, 2026-09-20).
        # This checks the APK agrees.
        # No `| head -1` after sed: only the package: line matches, and head would
        # close the pipe early under pipefail (see the SIGPIPE note below).
        AAPT="$(ls "$ANDROID_HOME"/build-tools/*/aapt 2>/dev/null | sort -V | tail -1)"
        EXPECT_CODE="$(printf '%s %s' "$PLUGIN_VERSION" "$ATAK_VERSION" | awk '{ split($1, p, "."); split($2, a, ".");
            printf "%d", (p[1]*10000 + p[2]*100 + p[3]) * 10000 + a[1]*1000 + a[2]*10 + a[3] }')"
        GOT_CODE=""
        if [ -n "$AAPT" ] && [ -n "$BUILT_APK" ]; then
            GOT_CODE="$("$AAPT" dump badging "$BUILT_APK" 2>/dev/null \
                | sed -n "s/.*versionCode='\([0-9]*\)'.*/\1/p")"
        fi
        if [ -z "$GOT_CODE" ]; then
            echo "  FAIL  could not read versionCode from the built APK (aapt: ${AAPT:-none})"
            FAIL=1
        elif [ "$GOT_CODE" = "$EXPECT_CODE" ] && [ "$GOT_CODE" -gt 1 ]; then
            echo "  PASS  versionCode=$GOT_CODE from PLUGIN_VERSION $PLUGIN_VERSION on ATAK $ATAK_VERSION (no .git needed)"
        else
            echo "  FAIL  versionCode=$GOT_CODE, expected $EXPECT_CODE from PLUGIN_VERSION $PLUGIN_VERSION on ATAK $ATAK_VERSION."
            echo "        A signed release with versionCode 1 cannot be pushed as an update by"
            echo "        any MDM. app/build.gradle must set versionCode = PLUGIN_VERSION_CODE,"
            echo "        not getVersionCode() -- see CLAUDE.md, release checklist."
            FAIL=1
        fi
        if [ -d "$TMP/$NAME/docs/user_manual" ]; then
            if [ -z "$LOCAL_TYPST" ]; then
                echo "  SKIP  manual not checked — no typst on PATH (install it: the"
                echo "        plugin has docs/user_manual/, so tak.gov WILL build one)"
            # Captured, not `unzip -l | grep -q`. Under `set -o pipefail` grep -q
            # closes the pipe on its first match, unzip takes SIGPIPE, and the
            # pipeline reports 141 -- so a manual that IS there reads as missing.
            # The same trap is already documented further up this file, and this
            # check still walked into it.
            elif MANUAL_LINE="$(unzip -l "$BUILT_APK" 2>/dev/null || true)" &&
                    case "$MANUAL_LINE" in *assets/usermanual.pdf*) true ;;
                                           *) false ;; esac; then
                MANUAL_BYTES="$(printf '%s\n' "$MANUAL_LINE" \
                    | awk '/assets\/usermanual.pdf/{print $1}')"
                echo "  PASS  manual built into the APK ($MANUAL_BYTES bytes)"
            else
                echo "  FAIL  docs/user_manual/ exists but NO assets/usermanual.pdf"
                echo "        landed in the APK. tak.gov will sign a plugin whose"
                echo "        manual cannot be opened, and will not tell you."
                FAIL=1
            fi
        fi
    else
        echo "  FAIL  extracted zip does NOT build — rerun by hand for the error:"
        echo "        unzip $OUT -d /tmp/x && cd /tmp/x/$NAME && ATAK_CI=1 ./gradlew assembleCivDebug"
        FAIL=1
    fi
fi

echo
if [ "$FAIL" = 0 ]; then
    echo "$OUT ($SIZE_HUMAN) — ready to submit"
    echo "Next: /takgov uploads the zips to tak.gov (it checks the sign-in itself; ask the operator only if signed out)."
else
    echo "$OUT — FIX THE FAILURES ABOVE BEFORE SUBMITTING"
    exit 1
fi
