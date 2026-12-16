#!/bin/bash
# test-release-hooks: gh release upload / edit / delete must not get past the
# hooks without the operator's /release yes (ops #1963).
#
# A new ATAK target for a version already shipped goes into the live release
# with `gh release upload` (scripts/wave.md step 6). Until this patch, git-guard
# blocked only `gh release create`, and release-links-guard checked only create,
# so an upload, an edit or a delete of a live plugin release was not stopped.
#
# The hook change itself is scripts/hook-patch-1963.diff: the operator's session
# applies it (`git apply scripts/hook-patch-1963.diff`), because agent sessions
# may not edit .claude/hooks/. This test copies the repo's hooks to a scratch
# folder, applies the patch there if the hooks do not have it yet, and feeds
# each hook the commands. So it passes before the patch is committed (patch
# applied to the copy) and after (hooks already have it).
#
#   bash scripts/test-release-hooks.sh            # the check
#   HOOK_TEST_NO_PATCH=1 bash scripts/test-release-hooks.sh   # proof: the hooks as they are, unpatched copy -> fails
set -u
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
PATCH="$ROOT/scripts/hook-patch-1963.diff"
pass=0; fail=0
ok()  { pass=$((pass+1)); echo "  ok    $1"; }
bad() { fail=$((fail+1)); echo "  FAIL  $1"; }

T="$(mktemp -d "${TMPDIR:-/tmp}/test-release-hooks.XXXXXX")"
trap 'rm -rf "$T"' EXIT

# Scratch project: the two hooks, one plugin whose README names its public repo,
# and stub checks whose verdict the test controls.
mkdir -p "$T/.claude/hooks" "$T/scripts" "$T/plugins/Demo"
cp "$ROOT/.claude/hooks/git-guard.sh" "$ROOT/.claude/hooks/release-links-guard.sh" "$T/.claude/hooks/"
printf 'Demo\n\nAll releases: https://github.com/takwerx/demo/releases\n' > "$T/plugins/Demo/README.md"
for s in check-download-links.sh check-version-code.sh; do
  printf '#!/bin/bash\n[ -f "%s/stub-pass" ] && exit 0\necho "stub %s: finding"\nexit 1\n' "$T" "$s" > "$T/scripts/$s"
done

if [ "${HOOK_TEST_NO_PATCH:-0}" = 1 ]; then
  echo "HOOK_TEST_NO_PATCH=1: testing the hooks as they are, patch not applied"
elif ( cd "$T" && git apply --check "$PATCH" 2>/dev/null ); then
  ( cd "$T" && git apply "$PATCH" ) || { echo "FAIL: git apply $PATCH"; exit 1; }
  echo "patch applied to a scratch copy of the hooks (not committed in .claude/hooks yet)"
elif ( cd "$T" && git apply --reverse --check "$PATCH" 2>/dev/null ); then
  echo "hooks in .claude/hooks already have the patch"
else
  echo "FAIL: $PATCH neither applies to nor is already in .claude/hooks (hooks changed since; redo the patch)"
  exit 1
fi

# run_hook <hook> <command> -> prints the hook's exit code
run_hook() {
  python3 -c 'import json,sys; print(json.dumps({"tool_name":"Bash","tool_input":{"command":sys.argv[1]}}))' "$2" \
    | CLAUDE_PROJECT_DIR="$T" bash "$T/.claude/hooks/$1" >/dev/null 2>"$T/stderr"
  echo $?
}
expect() { # expect <hook> <want exit> <label> <command>
  got="$(run_hook "$1" "$4")"
  if [ "$got" = "$2" ]; then ok "$1: $3 (exit $got)"; else bad "$1: $3 (want exit $2, got $got): $4"; fi
}

UP='gh release upload v1.2 Demo-1.2-5.9.0.apk --repo takwerx/demo'
ED='gh release edit v1.2 --notes x --repo takwerx/demo'
DL='gh release delete v1.2 --yes --repo takwerx/demo'
DA='gh release delete-asset v1.2 Demo-1.2-5.8.0.apk --repo takwerx/demo'

echo "git-guard, no /release yes (no sentinel):"
rm -f "$T/.claude/.ship-authorized"
expect git-guard.sh 2 "release upload blocked" "$UP"
expect git-guard.sh 2 "release edit blocked" "$ED"
expect git-guard.sh 2 "release delete blocked" "$DL"
expect git-guard.sh 2 "release delete-asset blocked" "$DA"
expect git-guard.sh 2 "release create still blocked" 'gh release create v1.2 --repo takwerx/demo'
expect git-guard.sh 0 "release view allowed" 'gh release view v1.2 --repo takwerx/demo'
expect git-guard.sh 0 "release download allowed" 'gh release download v1.2 --repo takwerx/demo'
expect git-guard.sh 0 "upload quoted in a heredoc commit message allowed" "$(printf 'git commit -F - <<EOF\nwave: print gh release upload v1.2 x.apk\nEOF')"

echo "git-guard, after the /release yes (fresh sentinel):"
touch "$T/.claude/.ship-authorized"
expect git-guard.sh 0 "release upload allowed" "$UP"
rm -f "$T/.claude/.ship-authorized"

echo "release-links-guard, checks fail:"
rm -f "$T/stub-pass"
expect release-links-guard.sh 2 "release upload blocked" "$UP"
expect release-links-guard.sh 2 "release upload with -R blocked" 'gh release upload v1.2 Demo-1.2-5.9.0.apk -R takwerx/demo'
expect release-links-guard.sh 2 "release edit blocked" "$ED"
expect release-links-guard.sh 2 "release delete blocked" "$DL"
expect release-links-guard.sh 2 "release delete-asset blocked" "$DA"

echo "release-links-guard, checks pass:"
touch "$T/stub-pass"
expect release-links-guard.sh 0 "release upload allowed" "$UP"
expect release-links-guard.sh 2 "release edit still blocked" "$ED"
expect release-links-guard.sh 2 "release delete still blocked" "$DL"
expect release-links-guard.sh 0 "release view allowed" 'gh release view v1.2 --repo takwerx/demo'
expect release-links-guard.sh 0 "upload to a repo no README names allowed" 'gh release upload v1 x.apk --repo takwerx/other'

echo
echo "test-release-hooks: $pass passed, $fail failed"
[ "$fail" = 0 ]
