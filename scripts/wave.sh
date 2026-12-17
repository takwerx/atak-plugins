#!/usr/bin/env bash
# wave: ship many plugins from one session with one yes. A new ATAK version
# means every plugin gets a release branch at once (a "wave"), each named
# <prefix><plugin>-v<version>, e.g. claude/issue-1963-fobs-v0.8. Operator,
# 2026-12-14: "think about the next time atak updates i need an easy way to
# update all my plugins". scripts/wave.md (CLAUDE.md, "Release wave") is the
# procedure; this script is its read-only part.
#
#   scripts/wave.sh plan <prefix>          # ship order, stage of each plugin, dry run of every merge
#   scripts/wave.sh zips <prefix>          # zips still to upload to tak.gov, one path per line
#   scripts/wave.sh apks <prefix> <atak>   # this wave's signed APKs for one ATAK target (phone check)
#   scripts/wave.sh preflight <prefix>     # plan, then /release's scripted pre-flight on every branch
#
# Branches come from origin after a fetch (WAVE_NO_FETCH=1 skips it). A plugin
# whose version (and every linked target) is already on origin/main is shipped
# and is left out, so a wave can stop and go on later. plan, zips, apks and preflight exit 1 on a finding.
#
# The plan refuses two kinds of branch outright (ops #1963, 2026-12-14: 84
# tak.gov builds went up where 21 were needed, and four of them were for a
# retired plugin):
#   - a version bump with nothing else inside the APK. A new ATAK target is a
#     build of the version already shipped (submission-zip.sh with
#     check-version-code.sh --target), never a new version for every target.
#   - a plugin listed in scripts/retired-plugins.txt.
# It also prints how many tak.gov submissions the wave is, with one line of
# why per zip, so the operator sees the count and can say no before anything
# is uploaded.
#
# Two kinds of plugin in a wave (ops #1963):
#   new      a new version: something inside the APK changed. Every target
#            the README links is a zip.
#   +target  the version already on main, plus a README link for a new ATAK
#            target. Only the new target is a zip. It ships into the live
#            GitHub Release of that version (gh release upload, printed by
#            preflight, run by the operator's session after the phone check),
#            with no new tag and no new release. A +target branch that changes
#            code inside the APK is refused: a code change is a new version.
#
# A branch at the version on main whose README links no target main lacks is
# shipped and left out, as before.
#
# Nothing here merges, tags or pushes. The execute steps stay commands Claude
# runs one by one, so git-guard, release-links-guard and ship-close-guard see
# each of them exactly as in a one-plugin /release.
#
# preflight checks every branch out, detached, in its own worktree
# ($PARENT/<repo>-wave, made here with `git worktree add` + worktree.sh setup),
# never in a plugin's worktree: those can hold the operator's own work at the
# same version number.
set -uo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
# shellcheck source=./env.sh
source "$ROOT/scripts/env.sh" 2>/dev/null
MAIN_WT="$(git -C "$ROOT" worktree list --porcelain | sed -n '1s/^worktree //p')"
WAVE_WT="${WAVE_WT:-$(dirname "$MAIN_WT")/$(basename "$MAIN_WT")-wave}"
MAIN_REF=origin/main

usage() { sed -n '2,/^set -uo/p' "$0" | grep '^#' | sed 's/^# \{0,1\}//' >&2; exit 2; }
g() { git -C "$ROOT" "$@"; }

FINDINGS=0
finding() { echo "  FAIL: $*"; FINDINGS=$((FINDINGS + 1)); }

ver_of() { # <ref> <Plugin> -> PLUGIN_VERSION at that ref
    g show "$1:plugins/$2/app/build.gradle" 2>/dev/null \
        | sed -nE 's/^[[:space:]]*ext\.PLUGIN_VERSION[[:space:]]*=[[:space:]]*"([^"]+)".*/\1/p' | head -1
}
targets_of() { # <ref> <Plugin> <version> -> the ATAK targets the README links, space separated
    local re="${3//./\\.}"
    g show "$1:plugins/$2/README.md" 2>/dev/null \
        | grep -oE "releases/download/v$re/ATAK-Plugin-$2-$re--[0-9.]+-civ-release\.apk" \
        | sed -E 's/.*--([0-9.]+)-civ.*/\1/' | sort -u | tr '\n' ' ' | sed 's/ $//'
}
added_targets() { # <branch> <Plugin> <version> -> the targets the branch links that main does not
    local t main_t
    main_t=" $(targets_of "$MAIN_REF" "$2" "$3") "
    for t in $(targets_of "origin/$1" "$2" "$3"); do
        case "$main_t" in *" $t "*) ;; *) printf '%s ' "$t" ;; esac
    done | sed 's/ $//'
}
repo_of() { # <ref> <Plugin> -> the public repo its README's "All releases:" line names
    g show "$1:plugins/$2/README.md" 2>/dev/null \
        | sed -nE 's#^All releases: https://github\.com/takwerx/([A-Za-z0-9._-]+)/releases[[:space:]]*$#\1#p' | head -1
}
mtime() { date -r "$1" +%s; }
zip_of()    { printf '%s/%s-%s-%s.zip' "$ATAK_DIST" "$1" "$2" "$3"; }
signed_of() { printf '%s/signed/ATAK-Plugin-%s-%s--%s-civ-release.apk' "$ATAK_DIST" "$1" "$2" "$3"; }
RETIRED_FILE="$ROOT/scripts/retired-plugins.txt"
retired_note() { # <Plugin> -> the note on its line in retired-plugins.txt, or nothing
    [ -f "$RETIRED_FILE" ] || return 0
    awk -v p="$1" '!/^#/ && $1 == p { $1 = ""; sub(/^ +/, ""); print; exit }' "$RETIRED_FILE"
}
APK_PATHS="app gradle gradlew build.gradle settings.gradle gradle.properties template.local.properties"
apk_change() { # <branch> <Plugin> -> exit 0 when the branch changes something inside the APK
               # other than the PLUGIN_VERSION / ATAK_VERSION lines; prints that file
    local b="$1" plug="$2" t paths=() f
    for t in $APK_PATHS; do paths+=("plugins/$plug/$t"); done
    for f in $(g diff --name-only "$MAIN_REF...origin/$b" -- "${paths[@]}"); do
        [ "$f" = "plugins/$plug/app/build.gradle" ] || { echo "$f"; return 0; }
        g diff -U0 "$MAIN_REF...origin/$b" -- "$f" | grep -E '^[+-]' | grep -vE '^(\+\+\+|---) ' \
            | grep -vqE '^[+-][[:space:]]*ext\.(PLUGIN_VERSION|ATAK_VERSION)[[:space:]]*=' && { echo "$f"; return 0; }
    done
    return 1
}

# --- load the wave, in ship order: B (branch), P (plugin), V (version),
# T (targets to build: every linked target for a new version, only the new
# ones for +target), K (kind: new or +target), W (why its zips are needed)
B=(); P=(); V=(); T=(); K=(); W=(); SKIPPED=(); SHIPPED=()
load() {
    PREFIX="${1:-}"
    [ -n "$PREFIX" ] || usage
    if [ "${WAVE_NO_FETCH:-0}" != 1 ]; then
        g fetch -q origin || { echo "wave: git fetch origin failed" >&2; exit 2; }
    fi
    g rev-parse -q --verify "$MAIN_REF" >/dev/null || { echo "wave: no $MAIN_REF" >&2; exit 2; }
    local b rest lname ver plug d main_ver added changed
    local cb=() cp=() cv=() ck=() ct=() cw=()
    for b in $(g for-each-ref --format='%(refname:strip=3)' "refs/remotes/origin/$PREFIX*"); do
        rest="${b#"$PREFIX"}"
        if ! [[ "$rest" =~ ^(.+)-v([0-9][0-9.]*)$ ]]; then
            SKIPPED+=("$b"); continue
        fi
        lname="${BASH_REMATCH[1]}"; ver="${BASH_REMATCH[2]}"; plug=""
        for d in $(g ls-tree --name-only "origin/$b" plugins/ | sed 's#^plugins/##'); do
            [ "$(printf '%s' "$d" | tr '[:upper:]' '[:lower:]')" = "$lname" ] && plug="$d"
        done
        if [ -z "$plug" ]; then
            finding "$b: no plugins/<dir> on the branch matches '$lname'"; continue
        fi
        local gv; gv="$(ver_of "origin/$b" "$plug")"
        if [ "$gv" != "$ver" ]; then
            finding "$b: the branch name says $ver, plugins/$plug/app/build.gradle says '${gv:-none}'"; continue
        fi
        main_ver="$(ver_of "$MAIN_REF" "$plug")"
        added=""
        if [ "$main_ver" = "$ver" ]; then
            # The version on main. With a README link for a target main does
            # not link, it is a new ATAK target for the shipped version (+target).
            added="$(added_targets "$b" "$plug" "$ver")"
            [ -n "$added" ] || { SHIPPED+=("$plug $ver"); continue; }
        fi
        local note; note="$(retired_note "$plug")"
        if [ -n "$note" ]; then
            finding "$b: $plug is retired ($note); it ships in no wave. Delete the branch"; continue
        fi
        if [ -n "$added" ]; then
            if changed="$(apk_change "$b" "$plug")"; then
                finding "$b: a new ATAK target ($added) for the shipped $ver, but $changed changes inside the APK. A code change is a new version: bump PLUGIN_VERSION, or take the change off this branch"
                continue
            fi
            cb+=("$b"); cp+=("$plug"); cv+=("$ver"); ck+=("+target"); ct+=("$added")
            cw+=("+target, a new ATAK target for the shipped $ver (no other target rebuilt)")
            continue
        fi
        if ! changed="$(apk_change "$b" "$plug")"; then
            finding "$b: only the version changes inside the APK ($main_ver -> $ver). A new ATAK target needs no new version: build the target at $main_ver (check-version-code.sh $plug --target <atak>) and delete this branch"
            continue
        fi
        cb+=("$b"); cp+=("$plug"); cv+=("$ver"); ck+=("new"); ct+=("$(targets_of "origin/$b" "$plug" "$ver")")
        cw+=("new version ${main_ver:-none} -> $ver ($changed changed inside the APK)")
    done
    [ "${#cb[@]}" -gt 0 ] || { echo "wave: no unshipped <plugin>-v<version> branch under origin/$PREFIX"; return 0; }

    # Ship order. A plugin whose files another wave branch also changes ships
    # first, so that change reaches main as part of the plugin's own release
    # (in the ATAK 5.9 wave every branch carried the FOBS fix from the shared
    # base). A branch that changes a plugin with no branch in the wave would
    # put unreleased plugin code on main: a finding.
    local i x first=" "
    for i in "${!cb[@]}"; do
        for x in $(g diff --name-only "$MAIN_REF...origin/${cb[$i]}" -- plugins/ | cut -d/ -f2 | sort -u); do
            [ "$x" = "${cp[$i]}" ] && continue
            if printf '%s\n' "${cp[@]}" | grep -qx "$x"; then
                first="$first$x "
            else
                finding "${cb[$i]} changes plugins/$x, which has no branch in this wave"
            fi
        done
    done
    local pass
    for pass in first rest; do
        for i in $(for j in "${!cp[@]}"; do printf '%s %s\n' "${cp[$j]}" "$j"; done | sort -f | awk '{print $2}'); do
            case "$first" in *" ${cp[$i]} "*) [ "$pass" = first ] || continue ;; *) [ "$pass" = rest ] || continue ;; esac
            B+=("${cb[$i]}"); P+=("${cp[$i]}"); V+=("${cv[$i]}")
            T+=("${ct[$i]}"); K+=("${ck[$i]}"); W+=("${cw[$i]}")
        done
    done
}

stage_of() { # <i> -> one word or two for the table; sets ZIPS SIGNED
    local i="$1" t n=0 z=0 s=0 newest stale=0 paths=()
    for t in $APK_PATHS; do paths+=("plugins/${P[$i]}/$t"); done
    newest="$(g log -1 --format=%ct "origin/${B[$i]}" -- "${paths[@]}")"
    for t in ${T[$i]}; do
        n=$((n + 1))
        if [ -f "$(zip_of "${P[$i]}" "${V[$i]}" "$t")" ]; then
            z=$((z + 1))
            [ "$(mtime "$(zip_of "${P[$i]}" "${V[$i]}" "$t")")" -ge "${newest:-0}" ] || stale=1
        fi
        [ -f "$(signed_of "${P[$i]}" "${V[$i]}" "$t")" ] && s=$((s + 1))
    done
    ZIPS="$z/$n"; SIGNED="$s/$n"
    if   [ "$n" = 0 ];  then STAGE="no-targets"
    elif [ "$s" = "$n" ]; then STAGE="signed"
    elif [ "$stale" = 1 ]; then STAGE="zips-stale"
    elif [ "$z" != "$n" ] && [ "$s" = 0 ]; then STAGE="needs-zips"
    elif [ "$s" = 0 ];  then STAGE="to-tak.gov"
    else STAGE="part-signed"
    fi
}

dry_run() { # merge every branch, in order, onto origin/main without touching any checkout
    local cur i out rc tree
    cur="$(g rev-parse "$MAIN_REF")"
    for i in "${!B[@]}"; do
        out="$(g merge-tree --write-tree --name-only "$cur" "origin/${B[$i]}" 2>&1)"; rc=$?
        if [ "$rc" != 0 ]; then
            finding "merge $((i + 1)) (${P[$i]}) conflicts after the ones before it: $(printf '%s' "$out" | sed -n '2,6p' | tr '\n' ' ')"
            return
        fi
        tree="$(printf '%s\n' "$out" | head -1)"
        cur="$(GIT_AUTHOR_NAME=wave GIT_AUTHOR_EMAIL=wave@localhost GIT_COMMITTER_NAME=wave \
               GIT_COMMITTER_EMAIL=wave@localhost g commit-tree "$tree" -p "$cur" -p "origin/${B[$i]}" -m "wave dry run")"
        # What the subtree split publishes right after this merge must be the branch's tree.
        [ "$(g rev-parse "$cur:plugins/${P[$i]}")" = "$(g rev-parse "origin/${B[$i]}:plugins/${P[$i]}")" ] \
            || finding "${P[$i]}: after its merge, plugins/${P[$i]} on main is not the branch's (main changed it since the branch was cut: merge main into the branch, rebuild the zips)"
        # A wave can stop after any merge, so no merge may put a later plugin's code on main.
        local j
        for j in "${!B[@]}"; do
            [ "$j" -gt "$i" ] || continue
            [ "$(g rev-parse "$cur:plugins/${P[$j]}")" = "$(g rev-parse "$MAIN_REF:plugins/${P[$j]}")" ] \
                || finding "${P[$i]}'s merge changes plugins/${P[$j]}, which ships later in the wave"
        done
    done
    for i in "${!B[@]}"; do
        [ "$(g rev-parse "$cur:plugins/${P[$i]}")" = "$(g rev-parse "origin/${B[$i]}:plugins/${P[$i]}")" ] \
            || finding "${P[$i]}: a later merge in the wave changes plugins/${P[$i]}"
    done
    DRY_OK="$cur"
}

cmd_plan() {
    load "$@"
    local n="${#B[@]}" i
    echo "Wave origin/$PREFIX*: $n to ship${SHIPPED[0]+, already on main: ${SHIPPED[*]}}${SKIPPED[0]+, not a plugin branch: ${SKIPPED[*]}}"
    [ "$n" -gt 0 ] || { [ "$FINDINGS" = 0 ]; return; }
    printf '  %-3s %-16s %-8s %-8s %-26s %-5s %-6s %s\n' "#" plugin version kind targets zips signed stage
    for i in "${!B[@]}"; do
        stage_of "$i"
        printf '  %-3s %-16s %-8s %-8s %-26s %-5s %-6s %s\n' "$((i + 1))" "${P[$i]}" "${V[$i]}" "${K[$i]}" "${T[$i]:--}" "$ZIPS" "$SIGNED" "$STAGE"
        case "$STAGE" in
            no-targets) finding "${P[$i]} ${V[$i]}: the README links no v${V[$i]} download" ;;
            zips-stale) finding "${P[$i]} ${V[$i]}: a zip is older than the last change inside the APK; rebuild the zips" ;;
        esac
    done
    local subs=0 t why=()
    for i in "${!B[@]}"; do
        for t in ${T[$i]}; do
            [ -f "$(signed_of "${P[$i]}" "${V[$i]}" "$t")" ] && continue
            subs=$((subs + 1))
            why+=("${P[$i]} ${V[$i]} for ATAK $t: ${W[$i]}")
        done
    done
    echo "  tak.gov: $subs submission(s) for $n plugin(s) still to sign. Say this number to the operator before any upload."
    # One line of why per zip, so the operator can say no to any one of them.
    for t in "${why[@]+"${why[@]}"}"; do echo "    $t"; done
    dry_run
    [ -n "${DRY_OK:-}" ] && [ "$FINDINGS" = 0 ] && echo "  merge dry run: $n merges in this order are clean, and each plugin's files on main = its branch"
    if [ "$FINDINGS" = 0 ]; then echo "wave plan: PASS ($n plugins)"; return 0; fi
    echo "wave plan: FAIL ($FINDINGS finding(s))"; return 1
}

cmd_zips() {
    load "$@" >&2
    local i t z rc=0
    for i in "${!B[@]}"; do
        for t in ${T[$i]}; do
            [ -f "$(signed_of "${P[$i]}" "${V[$i]}" "$t")" ] && continue
            z="$(zip_of "${P[$i]}" "${V[$i]}" "$t")"
            if [ -f "$z" ]; then echo "$z"; else echo "wave: missing $z" >&2; rc=1; fi
        done
    done
    [ "$FINDINGS" = 0 ] || rc=1
    return "$rc"
}

cmd_apks() {
    local atak="${2:-}"
    [ -n "$atak" ] || usage
    load "$1" >&2
    local i a rc=0
    for i in "${!B[@]}"; do
        case " ${T[$i]} " in *" $atak "*) ;; *) continue ;; esac
        a="$(signed_of "${P[$i]}" "${V[$i]}" "$atak")"
        if [ -f "$a" ]; then echo "$a"; else echo "wave: not signed yet: $a" >&2; rc=1; fi
    done
    return "$rc"
}

cmd_preflight() {
    cmd_plan "$@" || { echo "wave preflight: the plan has findings; fix them first" >&2; return 1; }
    local i unsigned=""
    for i in "${!B[@]}"; do stage_of "$i"; [ "$STAGE" = signed ] || unsigned="$unsigned ${P[$i]}"; done
    if [ -n "$unsigned" ]; then
        echo "wave preflight: not signed on every target yet:$unsigned (run /takgov first)" >&2; return 1
    fi
    if [ ! -e "$WAVE_WT" ]; then
        g worktree add -q --detach "$WAVE_WT" "$MAIN_REF" || return 2
        "$ROOT/scripts/worktree.sh" setup "$WAVE_WT" >/dev/null || return 2
    fi
    [ -z "$(git -C "$WAVE_WT" status --porcelain)" ] || { echo "wave preflight: $WAVE_WT has changes; it is only for this script" >&2; return 2; }
    local logs
    logs="${TMPDIR:-/tmp}/wave-$(printf '%s' "$PREFIX" | tr '/' '-')"
    mkdir -p "$logs"
    echo
    printf '  %-16s %-8s %-6s %-6s %-6s %-6s %-9s %s\n' plugin version scrub links vcode public firstnet "commit scan"
    local s1 s2 s3 s4 s5 hits log fail=0
    run() { if (cd "$WAVE_WT" && "$@") >>"$log" 2>&1; then echo PASS; else echo FAIL; fi; }
    for i in "${!B[@]}"; do
        log="$logs/${P[$i]}.log"; : >"$log"
        git -C "$WAVE_WT" checkout -q --detach "origin/${B[$i]}" || { finding "${B[$i]}: checkout failed"; continue; }
        s1="$(run ./scripts/publish-scrub.sh)"
        s2="$(run ./scripts/check-download-links.sh "${P[$i]}")"
        if [ "${K[$i]}" = "+target" ]; then
            # The release v<ver> is live and gets the new target: it is not a
            # newer release in the way, but it must exist.
            s3="$(run ./scripts/check-version-code.sh "${P[$i]}" --signed --live --adds-target)"
        else
            s3="$(run ./scripts/check-version-code.sh "${P[$i]}" --signed --live)"
        fi
        s4="$(run ./scripts/sync-public-repo.sh "${P[$i]}")"
        s5="$(run ./scripts/check-firstnet.sh "${P[$i]}")"
        hits="$(g log --oneline "$MAIN_REF..origin/${B[$i]}" | grep -ciE 'test:|revert|\bWIP\b|debug|temporar|do not ship|hack')"
        printf '  %-16s %-8s %-6s %-6s %-6s %-6s %-9s %s\n' "${P[$i]}" "${V[$i]}" "$s1" "$s2" "$s3" "$s4" "$s5" \
            "$([ "$hits" = 0 ] && echo clean || echo "$hits to acknowledge")"
        case "$s1$s2$s3$s4$s5" in *FAIL*) fail=1; echo "      log: $log" ;; esac
    done
    git -C "$WAVE_WT" checkout -q --detach "$MAIN_REF"
    # A +target plugin gets no new tag and no new release: its new APKs go into
    # the live release of its version. Print the command; do not run it.
    local repo t apks ups=()
    for i in "${!B[@]}"; do
        [ "${K[$i]}" = "+target" ] || continue
        repo="$(repo_of "origin/${B[$i]}" "${P[$i]}")"
        if [ -z "$repo" ]; then
            finding "${P[$i]}: plugins/${P[$i]}/README.md has no 'All releases: https://github.com/takwerx/<repo>/releases' line, so the release to add the target to is not known"
            fail=1; continue
        fi
        apks=""
        for t in ${T[$i]}; do apks="$apks $(signed_of "${P[$i]}" "${V[$i]}" "$t")"; done
        ups+=("gh release upload v${V[$i]}$apks --repo takwerx/$repo")
    done
    if [ "$fail" = 0 ]; then
        if [ "${#ups[@]}" -gt 0 ]; then
            echo
            echo "  +target: no new tag, no new release. For each plugin below, after its merge and main push"
            echo "  and BEFORE its subtree push, run this in the operator's session, after the phone check"
            echo "  (never with --clobber; the old targets' APKs stay as they are):"
            for t in "${ups[@]}"; do echo "    $t"; done
        fi
        echo "wave preflight: PASS (${#B[@]} plugins; logs in $logs)"; return 0
    fi
    echo "wave preflight: FAIL (fix on the plugin's branch, push it, run again)"; return 1
}

case "${1:-}" in
    plan)      shift; cmd_plan "$@" ;;
    zips)      shift; cmd_zips "$@" ;;
    apks)      shift; cmd_apks "$@" ;;
    preflight) shift; cmd_preflight "$@" ;;
    *)         usage ;;
esac
