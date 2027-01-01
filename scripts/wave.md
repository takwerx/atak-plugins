# Release wave: every plugin, one folder, one yes

The procedure CLAUDE.md ("Release wave") points to. Run it in **one** session
in the main checkout, `~/GitHub/atak-plugins`. No plugin worktree is used and
no other folder is opened.

A wave is a set of branches on origin named `<prefix><plugin>-v<version>`
(the plugin's directory name in lower case, then the version in its
`app/build.gradle`), e.g. `claude/issue-1963-fobs-v0.8`. Someone (an ops
worker, or a session here) cuts them and builds their zips with
`submission-zip.sh` before this runs. Other branches under the prefix (a
shared `…-base`) are listed and left alone.

`scripts/wave.sh` is the read-only part: the plan, the zip list, the APK list
and the scripted pre-flight. It never merges, tags or pushes. The execute
steps (step 6) stay separate commands, so `git-guard`, `release-links-guard`
and `ship-close-guard` check each one exactly as in a one-plugin `/release`.
Every rule of `.claude/skills/release/SKILL.md` and
`.claude/skills/takgov/SKILL.md` applies; this file says only what is
different for many plugins at once. `scripts/test-wave.sh` tests wave.sh.

**Before step 0:** `git -C ~/GitHub/atak-plugins branch --show-current`
prints `main` and `git -C ~/GitHub/atak-plugins status --porcelain` prints
nothing. If not, stop and say so.

## Step 0: The plan (no question yet)

```bash
./scripts/wave.sh plan <prefix>
```

It prints the ship order, and for each plugin: version, the ATAK targets its
README links, zips found, signed APKs found, and a stage. Then it merges every
branch, in that order, onto `origin/main` in memory only (`git merge-tree`,
no checkout changes) and checks that:

- no merge conflicts;
- after each merge, `plugins/<P>` on main is the branch's (what the subtree
  split publishes is what was built and signed);
- no merge puts a later plugin's code on main (a wave can stop after any
  plugin).

A FAIL stops the wave: fix it on the branch, push, run the plan again.

A plugin whose version is already on `origin/main` is listed as shipped and
left out, so a wave that stopped halfway goes on from where it stopped.

**Order:** a plugin whose files another wave branch also changes ships first
(in the ATAK 5.9 wave, FOBS: the shared base carried a FOBS fix). The rest
follow in name order.

| Stage | Next |
|---|---|
| `needs-zips` | build them with `submission-zip.sh` on the branch |
| `zips-stale` | a zip is older than the last change inside the APK: rebuild it |
| `no-targets` | the README links no download for this version: fix the README |
| `to-tak.gov`, `part-signed` | step 1, then step 2 |
| `signed` | step 3 |

## Step 1: The operator's phone, before tak.gov (HARD STOP)

Nothing goes to tak.gov until the operator has seen the new builds work on
their own phone. Skip this step only when every plugin is `signed` (it was
done before that tak.gov round).

The phone is the operator's dev phone on the **new** ATAK version, running
the SDK's development ATAK (signer `4f0df9aa`, `DEBUGGABLE`; CLAUDE.md,
"A tak.gov-signed APK cannot load on the SDK's development ATAK"). Check
that with `adb shell dumpsys package com.atakmap.app.civ` before installing.
If no such phone is plugged in, ask for it and wait.

Which plugins: the first plugin in the plan's order, every plugin whose
branch changes code beyond the version and the rebuild (the plan's first
plugin carried one in the ATAK 5.9 wave: FOBS 0.8's track crash fix), and
two more the operator picks. Ask for the two picks in the same message as
the phone.

Build each one from **its new-ATAK submission zip**, the file tak.gov will
build, so the phone runs what is sent:

```bash
source scripts/env.sh
d="$(mktemp -d)"; unzip -q "$ATAK_DIST/<Plugin>-<version>-<atak>.zip" -d "$d"
scripts/local-properties.sh "$d/<Plugin>"    # picks the SDK the zip targets
(cd "$d/<Plugin>" && ./gradlew -q assembleCivRelease)
adb install -r "$d"/<Plugin>/app/build/outputs/apk/civ/release/*.apk
```

`INSTALL_FAILED_VERSION_DOWNGRADE` or a signature mismatch: uninstall the
plugin first (CLAUDE.md). For each plugin: it loads, its pane opens, the
changed feature works (FOBS: draw a track, ATAK must stay open), and
`adb logcat -d | grep -E "FATAL|AndroidRuntime"` is empty. Write one line per
plugin.

Then stop and say: "These work on your phone. Say **go** to send the zips
to tak.gov." Only "go" goes on to step 2. Anything else stops the wave.

A plugin that fails here **leaves the wave** before tak.gov. Say which and
why; its fix goes on its branch with new zips, and it ships later with
`/release`. If it is the plan's first plugin, or a plugin that stays in
needs its files, stop the wave and report.

## Step 2: tak.gov, every zip at once

Skip this step when every plugin is `signed`. Otherwise follow
`.claude/skills/takgov/SKILL.md` with these differences:

- **Which zips** (its step 2): exactly the list from
  `./scripts/wave.sh zips <prefix>`. It leaves out every target already
  signed and exits 1 if a zip is missing.
- **Sign-in check** (its step 1): look at tak.gov first. Signed in as
  takwerx: say this and upload, no question. Ask for a sign-in only when the
  page shows that it is missing. Once for the whole wave, with the count from
  `wave.sh plan` ("tak.gov: <M> submission(s)") and its reason:
  > The <N> plugins' zips are ready: **<M> tak.gov submissions** (<why each
  > plugin needs a new version>). tak.gov is signed in as takwerx. Uploading
  > now.
- **A new ATAK target alone is not a new version.** `wave.sh plan` fails a
  branch whose only change inside the APK is the version, and a retired plugin
  (`scripts/retired-plugins.txt`). Build the new target at the version already
  shipped (`check-version-code.sh <Plugin> --target <atak>`, then
  `submission-zip.sh`), one zip per plugin. The ATAK 5.9 wave bumped 15
  plugins that had not changed and sent 60 submissions where 20 were needed.
- **`+target`: a new ATAK target in a wave.** Cut the branch from main at the
  version already shipped (`<prefix><plugin>-v<that version>`) and add only the
  README link for the new target. `wave.sh plan` lists it with kind `+target`
  and with the new target only: one zip, not one per target. A `+target` branch
  that changes code inside the APK is a finding (a code change is a new
  version). Under the count, the plan prints one line of why per zip; read
  them to the operator with the count.
- **Upload** (its step 4): choose as many zips at a time as the page takes,
  until every zip in the list is up. Read the file names back before each
  Submit.
- **Email** (its step 5): one loop for the wave; tick off each zip in the
  list. Stop the loop when all are ticked off.
- **Intake** (its step 6): one download pass and one
  `./scripts/takgov-intake.sh` at the end, or one per batch of emails.

Then run the plan again: every plugin must be `signed`. A target that
tak.gov failed is a finding for that plugin, not for the wave; see step 3.

## Step 3: Official phones, signed builds, one target at a time

Find the phones once, as `/takgov` step 7 says (official ATAK, signer
`267937e8`, no `DEBUGGABLE`). Ask only for the targets that are missing, in
one message. For each target found:

```bash
./scripts/wave.sh apks <prefix> <atak>     # e.g. 5.9.0
```

lists that target's signed APK for every plugin. Install each on the phone
for that target, load it, open its pane, check `logcat` for FATAL. Record one
line per plugin and target. This is the device evidence of /release
pre-flight step 5.

A plugin that fails **leaves the wave**: its fix needs a new version (the
signed APK cannot change), so it ships later with `/release`. Say which
plugin and why, and go on with the rest. If a plugin that stays in needs the
failed one's files (the plan put the failed one first for that reason),
stop the wave and report.

## Step 4: The pre-flight, all branches

```bash
./scripts/wave.sh preflight <prefix>
```

It runs the plan again, refuses until every plugin is `signed`, then in a
worktree only it uses (`~/GitHub/atak-plugins-wave`, detached) checks out each
branch and runs /release pre-flight steps 4, 10, 11, 13 and 14
(`publish-scrub`, `check-download-links`, `check-version-code --signed --live`,
`sync-public-repo`, `check-firstnet`) and counts the step 9 commit-scan hits.
For a `+target` plugin the version-code check is `--signed --live
--adds-target`: the release `v<version>` must already be live, and no release
may be newer. On PASS it prints the `gh release upload` line for each
`+target` plugin, for step 6. It runs nothing on GitHub.
One row per plugin; logs in the folder its last line names (`$TMPDIR/wave-<prefix with / as ->/`). A FAIL is fixed on that
plugin's branch, never in the check. A fix that changes the APK means new
zips and a new tak.gov round for that plugin. A `sync-public-repo` FAIL is
fixed with `sync-public-repo.sh <Plugin> --merge` on the branch.

Then the pre-flight steps a script cannot do, once for the wave:

- **Open issues (step 8):** one `gh issue list --repo takwerx/atak-plugins
  --state open --json number,title,updatedAt,comments`. Name each issue that
  touches a plugin in the wave.
- **Commit scan (step 9):** each hit, SHA and subject
  (`git log --oneline origin/main..origin/<branch>`), for the operator to
  acknowledge in the prompt.
- **Security scan (step 6):** cite the last scan per plugin. A branch that
  changes vendored code needs a new one.
- **Manual pictures (step 12):** say which plugins changed a screen.
- **Release notes:** write each plugin's product-only GitHub Release body
  (/release step 3.4) to `<Plugin>.md` in that logs folder now, so step 6
  does not stop for them.

## Step 5: The ship prompt (HARD STOP, once)

Show one table: `# | plugin | version | branch tip | targets | phones |
pre-flight`, then the issues, the commit-scan hits and the security
citations. Then ask via AskUserQuestion:

> Ready to ship the wave **<prefix>**: **N plugins**, in the order above.
> For each one, in turn: merge its branch into `main`, push main, subtree-push
> `plugins/<Name>` to its public repo, tag `v<version>` there, create the
> GitHub Release with its signed APKs, refresh the depot catalog so the
> TAKwerx Market offers it. A failure stops the wave at that plugin; the ones
> before it stay shipped.
>
> **Ship all N?**

For a `+target` plugin, say in its row: no new tag and no new release; its
new APKs go into the live release `v<version>` (step 6).

Options: "Ship all N" / "Abort". Anything else stops. The yes covers the
plugins in the table and nothing else. A plugin that leaves the wave after
the yes is not replaced.

## Step 6: Execute, one plugin at a time, in plan order

For each plugin: /release step 2, steps 3.1 to 3.5, and step 4, with these
differences only.

1. **Sentinel:** `echo "<Plugin> wave" > "$CLAUDE_PROJECT_DIR"/.claude/.ship-authorized`.
   Write a new one for each plugin: it expires after 30 minutes, and the
   ship-close guard reads the plugin from its first word.
2. **Merge the remote branch:**
   `git -C ~/GitHub/atak-plugins pull --ff-only origin main`, then
   `git -C ~/GitHub/atak-plugins merge --no-ff origin/<branch> -m "Merge <branch>: <Plugin> <version>"`.
   Check that `git -C ~/GitHub/atak-plugins diff origin/<branch> main -- plugins/<Plugin>`
   prints nothing. (The whole-tree diff is not empty: main holds the plugins
   shipped before this one.)
3. **The rest, exactly as /release:** push main; subtree split and push;
   tag; `gh release create` with `--notes-file <logs folder>/<Plugin>.md`
   and this version's APKs only; `check-download-links.sh <Plugin> --live`;
   `check-depot-catalog.sh <Plugin> --refresh`.
   **A `+target` plugin** gets no new tag and no new release. After the merge
   and the main push, and BEFORE the subtree push, run the line preflight
   printed: `gh release upload v<version> <signed APK of each new target>
   --repo takwerx/<repo>`. Never add `--clobber`: the old targets' APKs stay
   as devices have them. Then the subtree split and push (the README with the
   new link goes public only when its APK is there), `check-download-links.sh
   <Plugin> --live` and `check-depot-catalog.sh <Plugin> --refresh`. Only the
   operator's session runs the upload, after the phone check of step 3.
   The hooks check it: git-guard needs the /release yes for `gh release
   upload`/`edit`/`delete`, release-links-guard runs the link and version-code
   checks on an upload and refuses an edit or delete of a plugin release
   (`scripts/hook-patch-1963.diff`, tested by `scripts/test-release-hooks.sh`).
   Before the first `+target` upload, `git diff --quiet HEAD -- .claude/hooks`
   must be clean and `git apply --reverse --check scripts/hook-patch-1963.diff`
   must pass (the patch is committed).
4. **Re-lock:** `rm -f "$CLAUDE_PROJECT_DIR"/.claude/.ship-authorized`.
5. **Skip /release step 3.7** (fast-forward the branch): a wave branch is
   not in a worktree. Each plugin's worktree takes the new main in when its
   session next opens.

**A failure stops the wave.** Do /release "If anything fails mid-sequence"
for that plugin, and report which plugins shipped and which did not. Do not
go on with a failed plugin behind you. After the fix, the same request starts
again from the first plugin not on main (step 0 leaves the shipped ones out).

## Step 7: Notes and report

One note for the wave, `../atak-plugins-notes/docs/RELEASE-WAVE-<YYYY-MM-DD>.md`:
per plugin the merge commit, tag, release URL, signed-APK digests and the
phone lines from steps 1 and 3; then the plugins that left the wave and why. Commit
and push the notes repo (add the file by name).

Report to the operator, short: N shipped, the depot catalog line for each
(`<Plugin> <version> offered on: …`), which plugins left the wave, and what
is left for them.
