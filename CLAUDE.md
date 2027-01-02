# CLAUDE.md — atak-plugins

Guidance for Claude Code working in this repo. Rules below are hard requirements.

## What this is

`takwerx/atak-plugins` is the single source of truth for takwerx ATAK (Android Team
Awareness Kit) plugin development. One directory per plugin under `plugins/`, each a
**standalone Gradle project** derived from the ATAK SDK's `plugintemplate` sample.

Engineering notes, PLANs and HANDOFFs live in the **private sibling repo**
`takwerx/atak-plugins-notes` (`../atak-plugins-notes/` on the dev Mac — open
`~/GitHub/atak-plugins.code-workspace` to get both in one window). Same public/private
split as `infra-TAK` ↔ `infra-TAK-notes`.

ATAK plugins are a **completely separate subsystem** from CloudTAK plugins
(`infra-TAK/cloudtak-plugins/`, Vue/TypeScript) and from TAK Server plugins
(`.jar`/`.yaml`, `/api/takserver/plugins/*`). Do not mix guidance between them.

## Working in parallel — one worktree per plugin

Several sessions build plugins at the same time. They never share a checkout,
and everything a checkout does not carry (zips, signed APKs, auto-memory) lives
in one place outside all of them. The layout on the dev Mac:

| Path | What it is |
|---|---|
| `~/GitHub/atak-plugins` | The **main checkout**, on `main`, always. Nobody's workspace: `/release` merges here and `refresh_depot.py` reads here. |
| `~/GitHub/atak-plugins-<plugin>` | One worktree per plugin, lowercase (`atak-plugins-fobs`, `atak-plugins-camdepot`), on that plugin's branch. It lives as long as the plugin; the branch inside it changes per release. |
| `~/GitHub/atak-plugins-tooling` | The worktree for shared files, on a `tooling-<topic>` branch. |
| `~/atak-dist/` | Every submission zip, and every tak.gov-signed APK under `signed/`. `dist` in each checkout is a symlink to it, so `ls dist/` is the same list everywhere and `submission-zip.sh` writes to one place. `env.sh` exports it as `ATAK_DIST`. |
| `~/GitHub/atak-plugins-notes` | The private notes repo: one checkout, shared by every session. |

`scripts/worktree.sh` is the only way a worktree is made or removed:

```bash
./scripts/worktree.sh new CamDepot camdepot-v1.4   # from main, or an existing branch
./scripts/worktree.sh list                         # branch, distance from main, state
./scripts/worktree.sh remove CamDepot              # refuses uncommitted or unmerged work
```

`new` writes what git does not carry into a fresh worktree: the `dist` link, a
`local.properties` per plugin pointing at the SDK it targets, and a link so
that Claude Code's auto-memory for the new directory is the main checkout's.
Memory is keyed by directory, and a session opened in a worktree otherwise
starts knowing none of it — the `atak-plugins-buttons` worktree had zero
memories after days of use.

The rules:

- **A session edits its own plugin's directory and nothing else.** One
  worktree per plugin means two sessions never hold the same plugin. Two
  sessions on one phone collide the same way: say which phone a session has
  and keep it.
- **Check the live session list before touching a worktree you did not
  make.** `worktree.sh list` shows branches and distance from main, not who
  is working where; `ListAgents` does. On 2026-09-07 one session committed
  into the tooling worktree while another was shipping from it, and neither
  could see the other in the listing. A worktree with a live session is that
  session's: message it, do not `git -C` into it.
- **Shared files change only on a tooling branch** in `atak-plugins-tooling`:
  `scripts/`, `.claude/`, this file, the root `README.md`, `.gitignore`, and
  any rule applied to every plugin's `app/build.gradle`. They reach `main` the
  same day with `/release tooling` (merge and push, nothing published) and never
  ride a plugin's release branch. The MDM versionCode rule sat on
  `camdepot-v1.3` for a day while FOBS 0.4 shipped without it.
- **A plugin branch contains `main` before it builds a zip or ships, and
  nobody does that by hand.** A session opening in a worktree merges `main`
  into its branch (SessionStart hook `.claude/hooks/update-from-main.sh`),
  and `submission-zip.sh` does the same before zipping; both go through
  `scripts/check-main-merged.sh --merge`, which touches only a clean tree and
  on a conflict aborts and names the files. `/release` runs the plain check. A
  conflict is the one case for a person: `git merge main`, resolve, commit.
  Before 2026-09-07 the check only refused, and every plugin worktree fell one
  commit behind at every ship.
- **The main checkout stays on `main`.** `/release` merges there with
  `git -C ~/GitHub/atak-plugins`, so `main` is checked out in exactly one
  place and every worktree sees a new `main` the moment it lands. Never
  `git checkout main` in a worktree; git refuses anyway.
- **In the notes repo, add files by name.** `git add -A` there sweeps up
  another session's half-written handoff; `git pull --rebase` before a push.

## Release wave — every plugin from one session, one yes

**A new ATAK version does not mean a new version of every plugin.** A plugin
whose code does not change gets one build for the new target at the version
it already shipped (`check-version-code.sh <Plugin> --target <atak>`, then
`submission-zip.sh`): one tak.gov submission, no new version, nothing for the
older targets. On 2026-12-14 the ATAK 5.9 wave bumped all 21 plugins anyway,
15 of them with no change, and one retired (UAS Flight Plan). It sent 60
submissions to tak.gov's shared pipeline where 20 were needed. The operator:
*"we just flooded their entire pipeline uneccessarilY ... make sure this
never happens again"*. Three guards hold it now: `wave.sh plan` fails a
version-only bump and a plugin in `scripts/retired-plugins.txt`;
`submission-zip.sh` refuses a retired plugin; and every tak.gov question
states the submission count and its reason before any upload.
In a wave, that build is a `+target` branch: the shipped version plus the
README link for the new target. It ships into the live release with
`gh release upload` (no tag, no new release); `scripts/wave.md` steps 2 and 6.

A plugin that did change, for many plugins at once, is a
**wave**: one branch per plugin on origin, `<prefix><plugin>-v<version>`
(e.g. `claude/issue-1963-fobs-v0.8`), each with its zips built. A wave is
shipped from **one** session in the **main checkout**, never from the plugin
worktrees (operator, 2026-12-14: *"i dont have to go to each folder and have
it run it? which folder do i start in"*, and *"think about the next time atak
updates i need an easy way to update all my plugins"*).

When the operator says "ship the wave <prefix>", "release all the plugins" or
"update all my plugins", follow **`scripts/wave.md`** from its first step:
the operator's own phone first (nothing goes to tak.gov before their
**go**), tak.gov for every zip, the official phones, the /release pre-flight
on every branch, **one** ship prompt, then the /release execute steps per
plugin, in the order `./scripts/wave.sh plan <prefix>` prints. The one yes to that prompt is the
/release authorization for every plugin it lists, and for nothing else.

## One public repo per plugin; this monorepo is where they are built

Users get a plugin from **its own public repository** — `takwerx/plss-grid` for
PLSS Grid, `takwerx/<plugin-name>` for each future plugin — whose front page is
the plugin: download links at the top of the README, the user guide with
screenshots under `docs/`, its own Releases (`vX.Y`, tak.gov-signed APKs
attached) and its own Issues. GitHub Releases and Issues are per repository, so
sharing them across plugins in one repo was confusing to hand out.

`takwerx/atak-plugins` (this repo) is the **development workspace**: shared
scripts, these rules, the scrub/release gates, all plugins side by side under
`plugins/`. A plugin reaches its public repo by subtree push, history preserved:

```bash
git subtree split --prefix=plugins/<Name> -b <name>-export
git push https://github.com/takwerx/<plugin-repo>.git <name>-export:refs/heads/main
```

That push is refused when the public repo holds a commit the split does not:
a pull request merged there (the Claude worker opens them), the worker
workflow, the Market's community list. On 2026-10-31 all 16 public repos did.
`scripts/sync-public-repo.sh <Plugin>` checks it and `--merge` brings the
public commits back into `plugins/<Name>`; `/release` runs it in pre-flight.
Merging alone is not enough: the plain split drops a parent it was never told
about, so the script also writes a recorded split (the `--rejoin` commit)
whose split has the public main as a parent, and that is what makes the next
push a fast-forward. Do not reach for `split --onto <public> --rejoin`
instead: it works once per plugin and then dies on every later sync.

### The plugin page standard — `plss-grid` is the reference

Every plugin's public repo looks the same. `takwerx/plss-grid` is the reference
implementation; copy it rather than inventing a layout. A new plugin repo is not
finished until all of this matches:

**README.md** — in this exact order, and nothing between them:
1. Title line `ATAK Plugin — <Display Name>`
2. `**Download <Display Name> <ver>** (pick the one matching your ATAK-CIV
   version, sideload, then load it in ATAK's Plugins manager):` then one bullet
   per ATAK target, ascending, then `All releases: <releases URL>`
3. `**User guide with screenshots: [docs/USER_GUIDE.md](docs/USER_GUIDE.md)**`
   with the absolute URL beneath it
4. The SDK template headings, unchanged and in template order: PURPOSE AND
   CAPABILITIES, STATUS, POINT OF CONTACTS, PORTS REQUIRED, EQUIPMENT REQUIRED,
   EQUIPMENT SUPPORTED, COMPILATION, DEVELOPER NOTES
5. A `LICENSE` section, last, after DEVELOPER NOTES

**Every plugin carries its license.** `LICENSE` (AGPL-3.0-or-later, verbatim, so
GitHub detects it), `LICENSE-EXCEPTION.md`, `CONTRIBUTING.md` and `CLA.md`, plus
that README section. `scripts/add-license.sh <Plugin>` writes them and
`new-plugin.sh` runs it, so a new plugin has them from the first commit; it is
idempotent and never overwrites a file a plugin has grown its own version of
(Comms documents its catalog row-file format in CONTRIBUTING.md). A repository
with no license is not permissive by default, it is all rights reserved: two
people offered work on takwerx/comms in September 2026 and neither could open a
pull request, and the same question sat unanswered on takwerx/map-depot for a
week.

**Every plugin carries its issue forms and SECURITY.md.** `.github/ISSUE_TEMPLATE/`
(`bug.yml`, `feature.yml`, `config.yml`) and `SECURITY.md`, so a bug report
arrives with the plugin version, ATAK version and device already in it instead
of after a round trip, and a vulnerability goes to the repo's private reporting
rather than a public issue. The text lives once in
`scripts/templates/community-health/`; `scripts/add-community-health.sh
<Plugin>|--all [--force]` writes it, filling in the display name and public
repo name from the README (title line and the `All releases:` link), and
`new-plugin.sh` runs it. Change the template, re-run with `--force`, and
publish each plugin with `/ship <Plugin> docs`. No email address goes in these
files: publish-scrub blocks them, and SECURITY.md points at GitHub's private
reporting instead.

The exception matters and is not boilerplate. A plugin's classes load into
ATAK's process and call its API directly, so the AGPL needs an additional
permission under §7 for the TAK Software; and `new-plugin.sh` copies the SDK's
`plugintemplate` wholesale, so `LICENSE-EXCEPTION.md` lists the files that came
from the TAK Product Center rather than stamping AGPL on them — the SDK license
grants the right to derive new works, not to sublicense the SDK. That list is
generated from what is actually on disk, because the class names do not follow
the plugin name (`PlssPreferenceFragment`, `FobsPreferenceFragment`, and
TakwerxMarket has none); a provenance statement naming files that do not exist
is worse than none.

Check it mechanically before shipping — this compares a plugin against the
reference and should print only the plugin's own name:

```bash
skel() { sed -E 's/[A-Za-z0-9._-]+\.apk/APK/g; s/[0-9]+\.[0-9]+(\.[0-9]+)?/N/g; s#https://[^ )]*#URL#g' "$1" \
  | awk '/^[A-Z][A-Z ]+$/ || /^\*\*/ || /^- \*\*/ {print}'; }
diff <(skel plugins/PLSS/README.md) <(skel plugins/<Name>/README.md)
```

**GitHub repo metadata** — set these with `gh repo edit`; they are what the repo
list and search show, and they are invisible from inside the README:
- description: `ATAK Plugin: <Display Name> — <what it does>. Downloads, guide and issues here.`
- website: the user guide's absolute URL
- topics: `atak`, `atak-plugin`, `tak`, plus one or two domain topics
- Issues enabled

**docs/USER_GUIDE.md** — same download block as the README at the top, and a
"Before you start" note listing which ATAK versions have published builds.

**How a guide gets built — shot list first.** The guide and the typst manual
are written around screenshots. Pictures where the map is the point come from a
signed build on an official phone (a dev build watermarks the map); pictures of
the plugin's own UI do not, see below. The order is fixed:

1. Write `../atak-plugins-notes/docs/SHOTLIST-<Name>-manual.md`: framing rules,
   then a table of numbered shots (section, what it shows, crop). Cam Depot's
   and Map Depot's are the models.
2. Give the operator the list; they stage each screen on the screenshot phone
   and the session pulls it with `adb exec-out screencap -p`, or they take it
   themselves and drop it in `plugins/<Name>/docs/screenshots/raw/`.
3. Crop tightly (pane, dialog, toolbar strip, or the map when the map is the
   point), review every frame by eye for callsigns, coordinates and server
   names, name them `<n>_<what>.png` under `docs/screenshots/`, and copy the
   manual's set into `docs/user_manual/` as `<n>.png`.
4. Write USER_GUIDE.md and `usermanual.typ` around them, add the Tool
   Preferences entry if the plugin has none, and submit the second build.

**UI pictures come from the dev build, in the same submission.** A picture of
the plugin's own UI (the pane, a dialog, a menu, a settings list) is a crop,
and the DEVELOPER BUILD watermark sits on the map, never inside a pane or a
dialog. So the session shoots it on the dev phone with the local build, crops
it to the pane or the dialog, and commits it with the change that altered the
screen. Before zipping any change that alters a screen the manual shows, grep
the manual and guide for that screen and retake those pictures first. Never
leave a UI picture for "the signed build": Atmosphere 0.3 went to tak.gov on
2026-09-28 with two stale pictures listed that way, and the operator had to
resubmit (*"anytime we can take and crop use the dev build and not waste a
trip. like menus ... that arent map features"*). Only map shots wait for the
signed build, and the operator frames those on the screenshot phone.
`submission-zip.sh` stops when a release changes layouts, strings or UI code
and no manual picture; `PICTURES_CHECKED=1` answers it when the manual shows
none of those screens, or only map shots need retaking. `/release` asks again.

A plugin's *support surface* is its own repo: its Releases carry the
tak.gov-signed APKs, its Issues take the bug reports. Anything that is not a
plugin but lives beside them (e.g. `plss-data`, which hosts the packs PLSS Grid
downloads at runtime) says so in the first words of its description, so the repo
list does not read as if it were something to install.

Each `plugins/<Name>/` carries its own `.gitignore` so it is safe as a standalone
repo root. Per-plugin tags/releases live in the plugin repo (`v0.3`); this repo
does not carry plugin release tags. The root README is the index of plugins →
public repos. `/release` covers the subtree push and the per-plugin release.

## Plugin UI standard — look like ATAK, not like a plugin

Every takwerx plugin uses the same controls, so a user moving between them is not
learning a new dialect each time.

**The pane itself has one shape, and it is written down in the `plugin-ui` skill
(`.claude/skills/plugin-ui/SKILL.md`). It is the baseline a new plugin starts
from: load it when writing a new plugin's PLAN and building its pane. Existing
plugins keep what they have unless the operator asks to change them.** The short
version: a main screen
of three buttons (map switch | Settings | Notify) with the list straight under
it; everything set once and left on a Settings page of drop-down rows reading
`Name: value`; switches that say `<Thing> ON` / `OFF` in green or red text; a
zoom gate stored and compared as the distance ATAK's scale bar reads; Area and
Where as separate filters; one rule behind the list, the map and the map key;
and a status line naming everything that is not shown. It was worked out across
Feature Layer, Atmosphere, IPAWS, Evac Zone and Traffic, so a new plugin should
not have to be taught it again. The rules below are the base it builds on.

**When the operator likes something and says it should be the standard** ("make
this the standard", "I want this in my other plugins"), add it to the skill the
same day, from any session: a `tooling-<topic>` branch in `atak-plugins-tooling`,
then `/release tooling`. A memory alone is not enough; memory is recalled by chance,
the skill is loaded for every new plugin. It changes new plugins only, never the
existing ones unless the operator asks there.

**Use ATAK's own button drawables.** `new-plugin.sh` already copies them out of the
SDK template — `btn_gray` is a selector over `new_dark_button_bg` /
`_selected` / `_disabled`: black-to-`#383838` gradient, `#585858` border, green
border when pressed, flat grey when disabled. Do not invent a button background.

Add this to `res/values/styles.xml` verbatim and use it on **every** button. ATAK's
own `darkButton` sets vertical padding only, which lets a short label render wider
than its own background:

```xml
<style name="TakwerxButton" parent="@style/darkButton">
    <item name="android:paddingLeft">12dp</item>
    <item name="android:paddingRight">12dp</item>
    <item name="android:paddingTop">6dp</item>
    <item name="android:paddingBottom">8dp</item>
    <item name="android:minHeight">44dp</item>
    <item name="android:minWidth">0dp</item>
    <item name="android:textSize">15sp</item>
    <item name="android:singleLine">true</item>
    <item name="android:ellipsize">end</item>
</style>
```

`style="@style/TakwerxButton"` on the widget — no per-button `textSize`, or it
fights the style. 44dp minimum height is a touch target for a gloved hand on a
vehicle mount, not a cosmetic choice.

**Never use a Spinner.** Its dropdown is a `Dialog` built from the context that
inflated the view; on the plugin context that is `BadTokenException` and **ATAK
dies**. Use a `TakwerxButton` showing the current value, opening an
`AlertDialog.Builder(mapView.getContext()).setSingleChoiceItems(...)`. Same rule for
every dialog and toast: **MapView context, never plugin context**.

**A ListView cannot live inside a ScrollView.** If a panel's controls are taller
than the pane, put them in the list's `addHeaderView()` so the whole panel is one
scroller — and offset click positions by `getHeaderViewsCount()`.

**Label sections, and put counts on filters.** A cyan heading
(`TakwerxSectionHeading`: 12sp, `textAllCaps`, bold, `#00E5FF`, full strength)
over each group and each section of a page; the faint grey small caps it replaced
disappeared between two buttons (operator, 2026-10-11). A filter states what it will cost
before it is used — `Video (1,013)`, not `Video` — otherwise the only way to learn
what a control does is to toggle it and watch a total move.

**Distances follow ATAK, never a hardcoded unit.** Read `rab_rng_units_pref` and
format through `SpanUtilities.formatType(type, metres, Span.METER)`. Note that
`Span.ENGLISH = 0` and `METRIC = 1` — assuming the obvious ordering gets it exactly
backwards. For a fixed list of values pin the large unit instead, or 800 m appears
as "2624 ft" beside entries in miles.

**Say what is not being shown.** If a view is truncated or gated, the panel says so
in words the operator can act on — "map shows nearest 300, zoom in" — because a
silently trimmed map reads as the whole picture.

## The SDK lives outside this repo

- Path: `~/atak-sdk/ATAK-CIV-<version>/`, one per target, all from tak.gov:
  `5.6.0.23`, `5.7.0.14`, `5.8.0.10`, `5.9.0.4` (`local-properties.sh` picks the newest per
  target; 5.8.0.3 and 5.8.0.5 stay installed; every plugin that targets 5.8.0 builds
  against 5.8.0.10, debug and release, ops #802; every plugin retargeted to 5.9.0
  builds against 5.9.0.4, debug and release, ops #1959). ATAK 5.9.0.4 removed
  `Marker.setMarkerHitBounds`: FOBS calls it through `HitBounds` (reflection), so one
  source still builds for 5.6 to 5.9. `5.6.0.8` is older and only still supplies `takdev.plugin`. The open
  source at `TAK-Product-Center/atak-civ` (checked out at `~/atak-sdk/atak-civ-source`)
  stops at 5.5.1.10 and is not what any plugin builds against.
- Contains `main.jar` (the ATAK API you compile against), `atak-gradle-takdev.jar`
  (the Gradle plugin), `android_keystore` (shared dev signing key), `atak.apk`
  (the matching ATAK build to sideload), `ATAK_Plugin_Development_Guide.pdf`, and
  `samples/` — 28 worked examples. **Read the sample before inventing an approach:**
  `plugintemplate` (the skeleton), `helloworld` (broad API tour), plus targeted ones —
  `cotinjector`, `importexportexample`, `videooverlay`, `radialmenudemo`, `hellojni`,
  `sensortester`, `customtiles`, `selfmarkerdata`, `munition-consumer`.

**HARD RULE 1 — never commit SDK artifacts.** The CIV SDK license forbids copying,
publishing, or distributing the SDK. `main.jar`, `atak.apk`, `atak-gradle-takdev.jar`,
`atak-javadoc.jar` and `android_keystore` are gitignored and must stay that way, in
public *and* private repos. Each plugin reaches the SDK through `sdk.path` in its
gitignored `local.properties`.

The line is *SDK binaries vs. derivative work*: the same license grants the right "to use
the TAK-SDK and to derive new works or applications based on the TAK-SDK", so plugin code
scaffolded from `samples/plugintemplate` is ours to commit and publish. The SDK's own
distributable artifacts are not.

Consequence: **GitHub Actions cannot build these plugins today.** CI would need the SDK,
which we may not ship. The supported CI path is `takrepo.url/user/password`
(artifacts.tak.gov Artifactory) as repo secrets — wire that up if/when a tak.gov
Artifactory account exists. Do not "solve" CI by committing the SDK.

**PR checks (`.github/workflows/pr-checks.yml`, takwerx/ops#238).** The Studio can
build them, because the SDK is on its disk: every pull request runs
`scripts/ci-plugin-check.sh <Plugin>` (civ debug build + unit tests, through
`heavy`) for each plugin it touches, and a free GitHub job fails any PR that adds
SDK binaries or signing keys. The build job only runs for same-repo branches,
never forks, and only once repo variable `TIER1_PLUGIN_BUILDS` is `true` and a
`tak-worker` runner is registered to this repo. Branch protection requires
`checks-ok`. The same command works by hand. A plugin with no `junit`
dependency (the SDK template ships none) is built without running tests.

**Release checks (ops #692).** A green debug build says nothing about what ships.
`scripts/ci-plugin-check.sh <Plugin> --release` builds `assembleCivRelease` (minify
and proguard on) plus the unit tests, and prints `APK=<path>`. `scripts/ci-load-smoke.sh
<apk>` installs that APK on the tak-dev emulator, answers ATAK's "Load plugin?" prompt
and judges ATAK's own log: `PASS`, or a refusal quoting the log line. Exit 3 means it
could not run (emulator down, wrong ATAK) and is never a pass. `--catalog <Plugin>` checks
the exact file the TAKwerx Market would download (size, SHA-256, version code, package);
it can only load a tak.gov-signed APK on official ATAK, so on the dev-ATAK emulator that
step reports "not run" and the phone check stays. `scripts/ci-static-check.sh [<plugin
dir>]` needs no SDK and no network: build-file invariants, manifest, proguard keep rule,
SDK artifacts, publish scrub; the `static` job runs it on every PR, forks included.
Their offline tests are `scripts/test-ci-*.sh`. `/ship` runs the first two in pre-flight
(the patch is in ops #692).

**CloudTAK web plugins (ops #692).** No APK, so the emulator is not the gate. The gate is a
real Marketplace install on a box with TAK Portal and CloudTAK, then a look at what CloudTAK
serves: `scripts/ci-cloudtak-plugin-check.py --via '<cmd that runs a shell line on the box>'
--plugin <marketplace id> --map-url https://map.<domain> [--reinstall] [--label '<menu text>']
[--screenshot FILE]`. It stages the install and presses Deploy (the Marketplace page's own two
calls to TAK Portal on the box), waits for the job (it must end `complete`), checks the plugin's
folder and the Portal's installed flag, then fetches the map page's scripts and requires
`plugins/<id>/index` for the plugin AND for every other plugin the Portal lists installed. A
folder on disk is not proof: on Nov 12, 2026 installs ended `complete` with the files in place
while CloudTAK's app loaded no plugin (ops #687). With `--screenshot` a headless browser signs
in (token signed inside the api container) and screenshots the plugin's menu entry. Examples of
`--via`: `ssh test12`, or `fresh-install/box <run id>` from the ops checkout for a kept
fresh-install VM. Exit 0 is the only pass (3 = could not run). Offline test:
`scripts/test-ci-cloudtak-plugin-check.sh` (real broken and good served apps). Use a fresh
box (`fresh-install/run --full --keep`) or a fleet box nobody else is using
(`testing-activity.py` first); never test8. A rebuild takes 15 to 40 minutes.

## Toolchain (already installed on the dev Mac)

- JDK 17 — `/opt/homebrew/opt/openjdk@17` (`JAVA_HOME`)
- Android SDK — `/opt/homebrew/share/android-commandlinetools` (`ANDROID_HOME`),
  with `platforms;android-36`, `build-tools;36.0.0`, `platform-tools` (adb)
- Android Studio — `/Applications/Android Studio.app`
- Gradle comes from each project's wrapper (`./gradlew`, currently 8.14.3)

`source scripts/env.sh` exports the above if a shell lacks them.

## Remote dev: operator away with the phone

When the operator is not at the Studio, the test phone is usually plugged into
their MacBook and reached over NetBird: the MacBook runs the adb server, the
Studio's adb points at it via `ADB_SERVER_SOCKET`. **Read
`../atak-plugins-notes/docs/DEVICE-SETUP-remote.md` before touching adb in that
situation** — it has the exact commands, the address, and the failure table.
Shell state does not persist between Bash calls: export `ADB_SERVER_SOCKET`
in every adb-touching command. With it set, only the MacBook's devices are
visible (the Studio's emulator disappears); unset it for emulator work.

## Creating a plugin — `/new-plugin`, on the first message about it

**`/new-plugin` is the only way a plugin starts.** Invoke it on the message
that first proposes one, *before* any design conversation: it settles the name,
makes the worktree, scaffolds inside it, removes the template manual, opens the
PLAN, and hands the session over to the new worktree. This is a skill for the
same reason `/release` is: the rule was prose and prose lost to momentum. Comms
and Feature Layer both got their folder late, because a session that starts
talking about an idea keeps working in whatever directory it is already in.

`.claude/hooks/new-plugin-guard.sh` holds the line mechanically: in the **main
checkout** it blocks `new-plugin.sh` and any edit under `plugins/` — the Write
and Edit tools, and shell edits (`sed -i`, a heredoc, a redirect) too. Every
worktree is untouched and `worktree.sh new` is never blocked, so there is
always a way forward and never a reason to work around it.

A new plugin gets its worktree first and is scaffolded inside it, so it never
touches the main checkout or another plugin's worktree. Run the first line from
anywhere (`worktree.sh` reads `main` for what exists; a name with no plugin on
`main` is a new plugin, and a misspelt existing one is refused):

```bash
~/GitHub/atak-plugins/scripts/worktree.sh new <Name> <name>-v0.1
cd ~/GitHub/atak-plugins-<name>
./scripts/new-plugin.sh <Name> "Display Name"    # name: letters/digits only
git add plugins/<Name> && git commit
```

`new-plugin.sh` copies `plugintemplate` out of the SDK, renames the
package/class/descriptor, sets `rootProject.name`, removes the template's
placeholder manual, and writes a gitignored `local.properties`. Open the session in that worktree; the plugin lives there
through every release, the branch changing per version. Before its first
`/release`, its public repo `takwerx/<plugin-repo>` must exist (see "One public
repo per plugin") and `refresh_depot.py` must list it (HARD RULE 2).

**Plugin names are letters and digits only — no dashes, no underscores.** Capitals are
fine (`UnitTracker`). The release build emits `-repackageclasses atakplugin.${rootProject.name}`
into proguard; a dash there is an invalid Java package and the release build fails (debug
builds pass, so this only bites at submission time).

The name is the directory, `rootProject.name`, the proguard descriptor, **and the APK name
tak.gov produces from a source submission**. It is the plugin's public identity — pick it
deliberately, renaming later is disruptive.

## Build / install cycle

```bash
cd plugins/<name>
./gradlew assembleCivDebug                       # civ = the CIV flavor; also mil/gov/xyz
adb install -r app/build/outputs/apk/civ/debug/ATAK-Plugin-*.apk
```

ATAK must already be installed on the device and be the **same version** the plugin
targets. Load the plugin from ATAK's Plugins manager. `~/atak-sdk/<version>/atak.apk`
is the matching ATAK build.

In Android Studio, set Build → Select Build Variants explicitly — it defaults to the
alphabetically-first flavor, which is not `civ` once other flavors exist.

## Build-file invariants — do not "clean these up"

The template's `app/build.gradle` carries load-bearing config. Removing any of it
produces a plugin that builds fine and then refuses to load:

- `bundle { storeArchive { enable = false } }` — required or TAK's inner signing check fails.
- `packagingOptions { jniLibs.useLegacyPackaging true }` — required for native libraries.
- The `com.atakmap.app.component` activity in `AndroidManifest.xml` — ATAK ≥4.6.0.2 uses
  it for plugin discovery. Delete it and the plugin is invisible.
- `<meta-data android:name="plugin-api" android:value="${atakApiVersion}"/>` — resolves to
  `com.atakmap.app@<ATAK_VERSION>.<FLAVOR>`. This must match the target ATAK build; a
  mismatch means ATAK will not load the plugin.
- `archivesBaseName` / `getVersionName()` logic — the SDK explicitly asks developers
  not to change these, and the third-party publication pipeline expects the resulting
  `ATAK-Plugin-<name>-<ver>-<gitsha>-<atakver>.apk` naming. The one deliberate
  departure is `versionCode`: it is `PLUGIN_VERSION_CODE`, derived from
  `PLUGIN_VERSION` and `ATAK_VERSION`, never the SDK's `getVersionCode()` — see
  the release checklist.

## Release builds differ from debug builds — test the release APK

`release` enables minify + proguard. Known breakages that do not appear in debug:

- **Lambdas break under release proguard** (documented in the SDK README). Prefer anonymous
  classes in code paths that ship.
- Reflection, `Class.forName`, and resource-by-name lookups need proguard keep rules
  (`app/proguard-gradle.txt`, plus the SDK's `proguard-release-keep.txt` as reference).

Never submit or field a plugin that has only been run as `civDebug`.

**Test the release build BEFORE submitting, not after.** Waiting for tak.gov to sign
an APK to find out whether the plugin works turns every bug into a full round trip —
Map Depot burned 0.1 through 0.4 in a day that way, and 0.4's signed APKs were thrown
away because the manual could not be opened. You do not need tak.gov to test any of
this: `assembleCivRelease` runs the same minify and proguard locally, signed with the
SDK's shared dev keystore.

```bash
cd plugins/<Name>
./gradlew assembleCivRelease -PbuildManual        # same proguard, manual included
adb install -r app/build/outputs/apk/civ/release/ATAK-Plugin-*.apk
```

`-PbuildManual` compiles `docs/user_manual/` with a local typst, so the manual is in
the APK and can be **opened on the device** — the only way to catch a manual that has
no preferences entry to reach it. The signed build differs only in who signed it, so
what passes here passes there. The tak.gov-signed APK still gets a load check when it
arrives, but it should not be where bugs are first discovered.

The local PDF lands in `app/src/main/assets/usermanual.pdf`, which is gitignored and
excluded from the submission zip — tak.gov builds its own.

**A tak.gov-signed APK cannot load on the SDK's development ATAK, and a locally
built one cannot load on official ATAK.** They are mirror images and neither is
broken. Official ATAK is obfuscated, so `gov.tak.api.plugin.IServiceController` is
`gov.tak.api.plugin.a` there; tak.gov builds plugins to match it. The SDK's
`atak.apk` is a dev build with the real names, so a signed plugin fails on it with
`ClassNotFoundException: Didn't find class "gov.tak.api.plugin.a"` and
`failed to load extension`. That reads exactly like a broken release and is not one.

Consequence for testing, and it is not optional:

- **Locally built APKs** (debug or `assembleCivRelease`) — test on a device running
  the SDK's `atak.apk`. That is where proguard breakage shows up.
- **tak.gov-signed APKs** — test ONLY on a device running **official** ATAK from
  tak.gov or the Play Store. A dev-build device can never validate one.

Check which a device has before drawing conclusions, and **check the signature, not
the version string.** The hash in `versionName` is the source commit, and tak.gov's
official build and the SDK's dev build of the same release share it: an S21 on
official 5.7.0.14 reported `5.7.0.14 (3617502d)`, identical to the SDK's `atak.apk`,
and was misread as a dev phone on 2026-09-05. What differs is who signed it:

```bash
adb shell dumpsys package com.atakmap.app.civ | grep -E "signatures=|pkgFlags"
# dev (SDK) build:  signatures:[4f0df9aa] ... pkgFlags=[ DEBUGGABLE HAS_CODE ... ]
# official build:   signatures:[267937e8] ... pkgFlags=[ HAS_CODE ... ]   (no DEBUGGABLE)
```

The SDK build is signed with the shared dev keystore and is `DEBUGGABLE`; official
ATAK is signed by tak.gov and is not. The on-screen `DEVELOPER BUILD` watermark is
the same fact seen from the phone.

**If the plugin downloads from a catalog, verify the catalog against the servers
before shipping.** Reading the catalog is not the same as asking whether anything
will serve it, and the interesting failures are silent: `data.fs.usda.gov` answers
`204 No Content` — no body, no error — for a map it does not hold, and ATAK's own
downloader would report that as a generic failure. Map Depot 0.5 shipped with all 173
whole-forest maps unreachable because the plugin asked for the wrong `seriesType`, and
that was found by a user rather than by us.

```bash
../atak-plugins-notes/tools/verify_packages.py     # 832 packages, ~2 min, non-zero on failure
```

It builds each URL the way the plugin does and asks for one byte, so it is cheap
enough to run before every submission and after every catalog regeneration. Keep it
mirroring the plugin's URL construction — a verifier that builds URLs differently
proves nothing about what users get.

## ATAK version targeting — the silent-failure trap

Officially built plugins are **version-matched to the ATAK release they were built
against**. ATAK's own obfuscation mapping changes between releases, so a plugin built for
5.6 can fail on official 5.7 while working fine against dev/SDK builds — the failure does
not look like a version problem.

- `ext.ATAK_VERSION` in `app/build.gradle` sets the target.
- Request a build artifact for **every** supported target, and only those:
  `scripts/atak-targets.txt` lists them (5.7, 5.8 and 5.9 since 2026-12-14; tak.gov
  keeps the last three ATAK versions). `submission-zip.sh` refuses any other target.
  A README bullet for a target that left the list stays, linked to the last release
  built for it; `check-download-links.sh` accepts it and `--fix` leaves it alone.
  TAKwerx Market 1.14 sent tak.gov a 5.6 zip on 2026-12-28 because no script knew.
- A new ATAK version (5.9 from ops #1963) is a new target of the NEXT release, never
  an extra APK on a released version: `check-version-code.sh --live`, the `v<version>`
  tag and the GitHub release all refuse a version that already exists, so the plugin's
  version moves up and ships every supported target again. The Market
  lists a new ATAK version only after every plugin in its catalog has that build out.
- Prefer the stable `gov.tak.api.*` classes over `com.atakmap.android.*` internals wherever
  an equivalent exists — the stable API is not obfuscated and survives version changes.
  This is a design rule, not a preference: it decides whether a plugin survives an ATAK
  upgrade.

## Signing

- **Debug/dev:** the SDK's shared `android_keystore` (`tnttnt` / `wintec_mapping`). It is
  public and in every SDK download — it is not a secret and must never sign a public release.
- **Officially published plugins are built and signed by tak.gov** from the source zip, so
  no takwerx key is involved in that path.
- A takwerx release keystore is only needed for APKs we distribute **ourselves** (direct
  sideload, MDM push). If we go that way: Android requires every update to be signed by the
  same key as the installed version, so generate it once, back it up, and custody it
  outside the repo. Record custody in the notes repo, never the key.

## Publication — tak.gov builds from SOURCE, not from our APK

The submission is a **zip of the source tree**; tak.gov runs `./gradlew` itself and
produces the APK. Do not submit a built APK.

```bash
./scripts/submission-zip.sh <PluginName>      # builds ~/atak-dist/<Name>-<ver>-<atak>.zip and verifies it
```

The script encodes the pipeline's requirements and checks them, because each one is a
rejected or silently-broken submission:

- Every path lives under a single `<PluginName>/` root, zipped from the **parent** dir.
- `gradle/wrapper/gradle-wrapper.jar` **must** be included — without it tak.gov's
  `./gradlew` cannot bootstrap (`Could not find or load main class …GradleWrapperMain`).
- `.takdev/`, `app/libs/` (the ~30 MB SDK `main.jar`), build output,
  `local.properties` and any keystore **must not** be included. tak.gov resolves the SDK
  itself. Without a manual the zip is ~100–300 KB; megabytes means something is wrong.
- `docs/user_manual/` **is** included when it exists, and is the one exception to the
  docs rule. `gradle/typst.gradle` compiles it to `app/src/main/assets/usermanual.pdf`
  when `ATAK_CI=1`, which is how the manual reaches the plugin — so tak.gov needs the
  source, not a built PDF. It carries its own fonts and title art, which lifts the zip
  to a few MB; the size gate moves with it. Everything else under `docs/` stays out.
  Verify the manual against tak.gov's own typst version (0.13.1, pinned in
  `typst.gradle`), not whatever is installed locally — the clean-extract build does not
  run typst, because it builds without `ATAK_CI`.
  **The template ships a placeholder manual** titled "Plugin Template 0.1".
  `new-plugin.sh` has removed it since 2026-11-02; a plugin scaffolded before
  then may still carry it, and until it has a manual of its own,
  `git rm -r docs/user_manual` before the first zip — otherwise tak.gov compiles
  the template's manual into the APK. FOBS 0.2 caught this one zip away from
  submission; Weather still carries it.
- **Compile against every target SDK before zipping**, not just the one on the dev
  phone. Classes come and go between ATAK releases: `QueryUserTracksRequest2`,
  `HTTPRequestManager2` and `com.atakmap.comms.datadroidlite` exist only in 5.8, and
  FOBS 0.2's 5.6 and 5.7 zips failed the clean-extract build on dead code that used
  them. The zip loop already builds each target against its own SDK; read its log
  per target, and when one fails rerun the extracted zip by hand and read javac.

**A manual in `assets/` is unreachable.** Building the PDF is half the job: ATAK
surfaces a plugin's documentation through its **Tool Preferences** entry, so a plugin
without one ships the manual inside the APK with no way for anyone to open it. This
shipped once, undetected, because the PDF *was* in the APK. Three pieces are required
(`samples/dsmmanager` is the reference):

- `res/xml/preferences.xml` with a `com.atakmap.android.gui.PanPreference` keyed `manual`
- a fragment extending `com.atakmap.android.preference.PluginPreferenceFragment` whose
  click handler calls `PdfHelper.extractAndShow(pluginContext, getActivity(),
  "usermanual.pdf", <extract path>, true)`
- `ToolsPreferenceFragment.register(new ToolPreference(title, summary, key, icon,
  fragment))` on plugin start, and `unregister(key)` on stop

Check it on a device by opening Settings → Tool Preferences, not by unzipping the APK.
- `template.local.properties` (placeholders only) is included; the real `local.properties`
  never is.
- `proguard-gradle-repackage.txt` must carry a plugin-specific descriptor
  (`-repackageclasses atakplugin.<PluginName>`), and the proguard **User Section** must
  keep this plugin's own package (`-keep class com.atakmap.android.<pkg>.** { *; }`).
  A keep rule inherited from a copied project protects nothing and the release build
  obfuscates classes the plugin loader needs. `new-plugin.sh` writes both correctly.
- `assembleCivRelease` must be a defined target, and the `com.atakmap.app.component`
  discovery activity must be in the manifest.

The script's last check extracts the zip to a clean directory and builds it — a zip that
does not build from a clean extract will not build on tak.gov.

**Upload with `/takgov`.** It submits the zips in the operator's Chrome, watches the
takwerx inbox for the "finished" email, then downloads the return zips and runs
`takgov-intake.sh`. It checks the tak.gov sign-in itself and asks the
operator to sign in as takwerx only when the page shows signed out. It needs the
Claude in Chrome tools (`/chrome` -> Enabled by default, once). Claude never types a
password or 2FA code.

### When some ATAK targets build at tak.gov and others do not

tak.gov reports no failure reason, so this reads like a version-compatibility
problem. It usually is not. **Diff the zips before suspecting the plugin** — the
three zips for a release differ in exactly one character, `ext.ATAK_VERSION`:

```bash
for v in 5.7.0 5.8.0 5.9.0; do unzip -q dist/<Name>-<ver>-$v.zip -d /tmp/z/$v; done
diff -rq /tmp/z/5.7.0 /tmp/z/5.8.0        # expect: app/build.gradle only
```

Identical source with different outcomes means the cause is not what we
submitted. The known culprit is `gradle/typst.gradle`, which downloads a 30 MB
typst binary from GitHub once per target; the stock task used `curl -L` without
`-f`, so an HTTP error was written into the tarball and the build died at `tar`
saying "Extraction failed" — naming neither the network nor the URL. Hardened in
Map Depot 1.2; PLSS and Traffic still carry the stock version. **Resubmitting the
failed targets is the correct response** to this failure.

Note that `submission-zip.sh`'s clean-extract build does **not** run typst — it
builds without `ATAK_CI=1` — so the gate never covers the manual. Compile it by
hand against the pinned 0.13.1 when the manual changes. Build each zip against
its own SDK (retarget `sdk.path` alongside `ext.ATAK_VERSION`) so the
clean-extract test validates that target rather than re-testing one SDK three
times. Full write-up:
`../atak-plugins-notes/docs/NOTES-takgov-build-failures-typst-download.md`.

### What comes back from tak.gov — take it in, do not just grab the APK

tak.gov returns one zip per build, and the APK is the least interesting thing in
it. The zip also carries a Fortify static analysis of our own source, an OWASP
Dependency-Check report, a CycloneDX SBOM and the build log. Every file in it has
the same name whatever the target, so two targets dropped in one folder overwrite
each other, and before 2026-09-12 the scans were read only when somebody thought
to.

Drop every return zip in `~/atak-dist/inbox/` (reachable as `dist/inbox/` from
inside any worktree) and run:

```bash
./scripts/takgov-intake.sh          # everything in the inbox
```

It reads the plugin, version and ATAK target off the APK name inside, files the
APK and AAB under `dist/signed/` and the scans under
`dist/scans/<Plugin>/<version>/<target>/`, and then gates on what decides whether
a build is fit to publish: the signer is the TAK Product Center, the versionCode
is the one `PLUGIN_VERSION` and the ATAK target derive (release checklist), the
versionName agrees with the file name, the
package id and signing certificate match the last signed release, and Fortify
rendered zero results. It exits non-zero on a real finding.

**A Fortify finding the operator has accepted is recorded, not worked around.**
Some findings cannot be cleared because they describe the design: the Market
fetches what its catalog names, and Fortify's SSRF rule follows that data to
the connection whatever the code checks on the way. The operator's decision
to accept one goes in `../atak-plugins-notes/fortify-accepted.txt` as
`Plugin|Category|File|record`, with the record (`docs/FORTIFY-ACCEPTED-...md`)
saying what the finding is, why it cannot be cleared, what holds instead and
what would reopen it. The intake matches a finding on all three fields, reads
them from the scan's own results (`audit.fvdl` inside `scan_results.fpr`),
prints it as ACCEPTED and passes; any other finding still fails. The first
was the Market's SSRF on 2026-09-20, after the two path findings beside it
were fixed. Never add a line without that decision and that record.

**Dependency-Check needs a human's eye and the script gives it one.** The scanner
opens every archive in the build, including Android assets the packager has
renamed with a `.jar` suffix, and fuzzy-matches them against the CVE database. On
Comms 0.6 it reported `CVE-2025-54057`, an XSS in Apache SkyWalking, against
`catalog.json.jar` -- which is the plugin's own site catalog. So each CVE is
checked against the SBOM: a product the SBOM does not list is reported as a
misidentified artifact and does not fail the gate, and one the SBOM *does* list
fails it and has to be updated.

`/release` runs this before it will publish anything, and the scans stay on disk as
the record of what was checked.

### Point of contact — recorded once, injected automatically

tak.gov requires a contact address in the submission README. The public repo must
never carry one (publish-scrub blocks email addresses, and the same README is
subtree-pushed to the plugin's public repo verbatim). Both hold only because the
address never enters the tracked tree at all:

- It lives in the **private notes repo**, one line in
  `../atak-plugins-notes/submission-poc.txt` — the address itself is recorded
  there and deliberately does not appear anywhere in this repo.
- `submission-zip.sh` reads it and rewrites the README **inside the zip**, after
  the tracked tree has been zipped, then passes it to the scrub as `POC_ALLOW` so
  the zip's own scrub does not fail on the address it was just told to add.
- `POC_ALLOW` allows that one literal, escaped, in that one run. Any other address,
  and every other scrub category, still fails. Never widen it, and never set it by
  hand to get a scrub to pass.

Do not type the address into a README, a commit, or any file in this repo. If it
ever needs to change, change that one line in the notes repo — nothing else.

`README.md` keeps the SDK's template headings — PURPOSE AND CAPABILITIES, STATUS, POINT OF
CONTACTS, **PORTS REQUIRED** (used for ATO/security review), EQUIPMENT REQUIRED/SUPPORTED,
COMPILATION, DEVELOPER NOTES — and it *is* part of the zip. So is
`docs/user_manual/`, which tak.gov compiles into the plugin (see the point above);
the rest of `docs/` is not. `gradle/typst.gradle` only builds the PDF when
`ATAK_CI=1`, and degrades to a warning when the manual is absent, so a plugin
without one still builds.

## Publish scrub (hard stop) — nothing leaves this machine unscanned

This repo is public, and so is every branch of it. Before **any** of these —
`git push` to `takwerx/atak-plugins`, a tak.gov submission zip, a published guide
or artifact, a GitHub release — run the scrub and get a PASS:

```bash
./scripts/publish-scrub.sh                 # tracked tree (what a push publishes)
./scripts/publish-scrub.sh <dir>           # an extracted zip or a docs tree
./scripts/publish-scrub.sh --file <path>   # one file, e.g. an artifact HTML
```

It fails on: personal identifiers (email addresses, phone numbers), machine-local
paths (`/Users/...`, `/home/...`), real-looking IP addresses, credentials and
keys (password/token/api-key literals, private-key blocks, AWS/GitHub/Slack
tokens, `takrepo.user/password` values), SDK binaries and signing material
(`main.jar`, `atak.apk`, `android_keystore`, `*.jks/*.keystore/*.p12`,
`local.properties`), build output and data packs, and every literal in the
**private** denylist `../atak-plugins-notes/publish-scrub.denylist` (the
operator's own addresses, device serials — things that cannot be listed in a
public file). Allowlisted on purpose: the SDK's shared dev keystore password,
`noreply@anthropic.com`, schema URLs, loopback addresses.

`.claude/hooks/publish-guard.sh` (wired in `.claude/settings.json`) runs the scrub
automatically before any `git push`, `gh release`, or `submission-zip.sh` aimed
at the public repo and **blocks on findings**. Do not work around a block; fix the
content or move it to the private notes repo. `submission-zip.sh` also scrubs the
extracted zip. Artifact publishes are tool calls the hook cannot see — run
`--file` on the HTML yourself first.

Policy the scrub enforces, in words:

- **No personal contact details in public.** Point of contact is name + org +
  the repository issue tracker. The tak.gov submission README additionally needs a
  real address; that is handled automatically and must never be done by hand — see
  **Point of contact** under Publication.
- **Screenshots are reviewed by eye** before commit: callsigns, coordinates,
  names, faces, plates, server addresses. The scrub cannot read pictures.
- **Sensitive engineering detail lives in the private notes repo**, never here —
  device serials, test locations, credentials custody, hashes of signed builds.
- The notes repo is where a denylist entry is added the moment something
  sensitive shows up anywhere; the scrub then holds the line mechanically.

## Our own skill — `takwerx/atak-plugin-pipeline`

`skills/atak-plugin-pipeline/` is this pipeline packaged for developers outside
takwerx, published as the public repo `takwerx/atak-plugin-pipeline` (MIT). It
reaches that repo the way a plugin reaches its own, by subtree push from `main`:

```bash
git subtree split --prefix=skills/atak-plugin-pipeline -b pipeline-export
git push https://github.com/takwerx/atak-plugin-pipeline.git pipeline-export:refs/heads/main
```

Its scripts are **deliberate forks** of `scripts/`, not links: they drop the
worktrees, the notes repo, the depot catalog and `/release`, and resolve a plugin
through `plugin_dir()` instead of assuming `plugins/<Name>/`. So a fix to a gate
here is a fix there too, in the same tooling branch, or the public copy drifts.
It must never carry an SDK artifact, a takwerx server, catalog or fleet detail,
or a notes-repo path; its own CI refuses binaries and SDK file names.

## The `atak-plugin` skill — useful, but this file wins

`joshuafuller/atak-plugin-skill` is installed at `~/.claude/skills/atak-plugin` and
auto-triggers on ATAK work. It is good and worth reading, particularly
`references/testing.md`. Its facts were measured on one ATAK-CIV 5.8.0.1 device;
ours were measured on this operator's phones across 5.6, 5.7 and 5.8 (and on emulators on 5.9). **Where they
disagree, this file is authoritative.** Three specific places it will steer a
session wrong:

- **It says to gitignore template-derived files** and copy them from the SDK at
  build time. Do not. That would exclude `gradle-wrapper.jar`, `app/build.gradle`
  and the proguard files — exactly what `submission-zip.sh` requires — and make a
  tak.gov submission impossible. Its own `references/licensing.md` quotes the
  clause granting the right to derive and publish work from the SDK.
- **Its logcat table reads "Incompatible almost always means signature — install
  the SDK's `atak.apk`".** It has no row for the obfuscation failure, which is our
  most common one, and that fix is backwards for it: following it wipes official
  ATAK off the only device able to validate a tak.gov-signed APK. See "Release
  builds differ from debug builds".
- **It says an APK must also be copied to
  `/sdcard/atak/support/apks/sideloaded/` plus a sync to be visible.** Not true on
  any of our three phones; `adb install -r` then load from the plugin manager is
  the whole flow. Theirs was measured on an emulator.

Worth taking from it, and not yet done here: instrumented tests inside ATAK. The
harness ships in `$ATAK_SDK/espresso/` for every version we target. The trap that
makes it work is that `assembleCivDebugAndroidTest` does **not** run
`packageCivDebugAndroidTest_modApk` — only `connectedCivDebugAndroidTest` does —
and without it every test dies at startup in `ATAKStarter`. Note also that
`am instrument` exits 0 even when tests fail, so a wrapper must parse the output,
and that the harness permanently rewrites ATAK's `nav_orientation_right`, so a
device used for instrumented tests is no longer in a user's configuration.

## Release checklist — every item here has shipped broken at least once

Work through this before building submission zips. None of it is theoretical.

**Think like the MDM and the package manager, not only the plugin loader.** The
fleet gets these plugins pushed by Watchtower MDM. A release that sideloads fine
but cannot be pushed as an update is a broken release: same package name, same
signer, one APK per ATAK target the fleet runs, and a `versionCode` that is
higher than the last release on that target and different from every other
target of the release. When a new fleet-side failure turns up, add a mechanical
check for it the same day.

**Two icons, not one.** `android:icon` is what Android shows on **light**
backgrounds — the app list, Settings, and the My Files browser a user reaches the
manual through. ATAK shows toolbar and Tool Preferences icons on **dark**. The SDK
template ships one white-on-transparent glyph for both, which is invisible in the
file manager and looks like a missing image. Keep them separate:

- `ic_launcher.png` — the glyph on a solid dark tile (`#121212`, rounded), used by
  `android:icon` only.
- `ic_toolbar.png` — the bare white glyph, used by `ToolbarItem` and
  `ToolsPreferenceFragment.register`.

Check it by compositing on **white**, not by opening it in a dark image editor,
where a white glyph looks fine right up until a user sees it.

**Size the toolbar glyph edge to edge.** Both PNGs are 256 x 256. In `ic_toolbar.png`
the glyph's longer side spans the full 256 with no margin, the way PLSS's grid does;
ATAK draws every toolbar icon in the same square, so a glyph with padding reads
smaller than its neighbors (FOBS, 2026-09-05, three rounds until it matched). In
`ic_launcher.png` the glyph sits at about 196 of 256 on the `#121212` rounded tile.
Artwork should be a square composition to begin with; a tall or wide glyph leaves
empty sides no scaling can fix.

**tak.gov builds have no git, so `versionCode` is derived from `PLUGIN_VERSION`.**
The SDK's `getVersionCode()` and `getVersionName()` both read the git revision,
and the submission is a zip with no `.git`. Measured on the same 1.2 zip:

```
with .git : versionCode=1788195463  versionName='1.2 (4391c747) - [5.8.0]'
no .git   : versionCode=1           versionName='1.2 () - [5.8.0]'
```

**Every signed release before 2026-09-06 has `versionCode=1`**, and that is the
number an MDM keys updates on; `versionName` is a display string. Watchtower
refused Cam Depot 1.2 as an update to 1.1 because both were version 1 to it, and
Cam Depot 1.3 exists only to carry the fix. Sideloading and the Market never
showed it, because the system installer replaces a same-version-code package.

So every plugin's `app/build.gradle` sets `versionCode = PLUGIN_VERSION_CODE`,
computed from `PLUGIN_VERSION`, at first as `MAJOR*10000 + MINOR*100 + PATCH`
(1.3 → 10300), the same on every machine. `new-plugin.sh` writes it, and
`submission-zip.sh` reads the clean-extract APK with `aapt` and fails the zip
when the code is not that number.

**One code per release was not enough: the ATAK target is folded in too.** A
release is one APK per ATAK version, all the same package, and on 2026-09-20 an
MDM handed the 5.7 and 5.8 builds of Feature Layer 0.9 reported an incompatible
build (takwerx/feature-layer#1): both said code 900 and the hashes differed, so
it could neither upgrade one with the other nor treat them as one file.
Watchtower had accepted Cam Depot 1.3 because only one target was loaded. Since
2026-09-20 the code is `(MAJOR*10000 + MINOR*100 + PATCH) * 10000 + ATAK_MAJOR*1000
+ ATAK_MINOR*10 + ATAK_PATCH`, from `PLUGIN_VERSION` and `ATAK_VERSION` (1.3 on
5.8.0 → 103005080), so the builds of a release carry one code each, ordered
5.6 < 5.7 < 5.8 < 5.9, and every release is above the last on every target. Every
new-scheme code is above every old one, so the switch is a plain upgrade on
every phone. The ceilings are plugin major 20, ATAK major 9, ATAK patch 9; the
build throws past them. `check-version-code.sh --signed` reads each target's
last signed APK and requires the new code above it, and refuses two targets of
one release with one code. What it costs: the 5.8 build orders above the 5.7
build, so moving a phone *down* an ATAK version needs the plugin uninstalled
first; moving up takes the matching plugin as a normal update. And a unique
code lets an MDM hold every target of a release, it does not pick the right
one: the 5.8 build installs on any phone and only ATAK refuses to load it, so
the MDM assigns each build to a device group by ATAK version.

**`-PversionCodeOverride=<n>` replaces the derived code (takwerx/atak-plugins#52,
ops #3149).** Every plugin's `app/build.gradle` takes it, and `new-plugin.sh`
writes it into a new plugin. It is for a fleet that an MDM update lane seeded
with codes above the derived ones (git-timestamp codes are about 1.79e9; the
highest derived code today is Cam Depot's 110005080), so the derived code would
be a downgrade there. Pass it on the command line of an own-fleet build, for
example `./gradlew assembleCivRelease -PversionCodeOverride=1798400000`. `n`
must be a whole number from 1 to 2100000000; anything else (`abc`, empty, `1.5`,
`-5`, `0`, `2100000001`) fails the build. Never set it in `gradle.properties` and
never use it for a tak.gov submission zip: without the property the code is the
derived one, and `submission-zip.sh` fails the zip on any other.
`scripts/test-version-code-override.sh` checks the default, the override and the
refusals for every plugin with no ATAK SDK.

`scripts/check-version-code.sh <Plugin>` holds the rest of the rule, and it
is the rule: the version is above every release in `~/atak-dist/signed/` (a
resubmission is a new version; `--target` lets one target that was never
signed be re-zipped), and with `--signed` this version's APKs are all present,
one per target the README links, carry that target's code, and keep the package
name and signing certificate of the last release. `submission-zip.sh` runs it per
target before zipping, `/release` runs it with `--signed --live`, and
`release-links-guard.sh` blocks the subtree push and `gh release create` on a
FAIL. Watchtower accepted Cam Depot 1.3 as the update to 1.2 on 2026-09-06,
which is the proof this is the shape an update has to have. What remains:

- `versionName` still carries a blank hash in every signed build. That is
  expected, not a broken build.
- ATAK's `PdfHelper.extractAndShow` re-extracts the manual when `versionCode`
  changes, so from the first fixed release on it works by itself. Keep the
  `versionName` comparison the plugins already do; a device that opened the
  manual under code 1 is handled by either.
- A rising code means Android refuses a downgrade. A device on 1.4 for ATAK 5.7
  cannot be moved to 1.3 for 5.8, so every release ships every target, which
  was already the rule.
- On a dev phone, the first install over a build from before the change fails
  with `INSTALL_FAILED_VERSION_DOWNGRADE`, because the git-derived code was a
  timestamp. Uninstall the plugin first. Official phones only ever had code 1,
  so for them the fixed release is a plain upgrade.

**Verify the manual from the zip, not from your working tree.**
`app/src/main/assets/usermanual.pdf` is gitignored and only regenerated when typst
runs, so a local build packages whatever is lying there — which can be months old.
`submission-zip.sh`'s clean-extract test builds **without** `ATAK_CI=1`, so it never
compiles the manual and proves nothing about it. Build the zip the way tak.gov
does and look at what lands in the APK:

```bash
unzip -q dist/<Name>-<ver>-<atak>.zip -d /tmp/ci && cd /tmp/ci/<Name>
cp <a local.properties pointing sdk.path at the SDK that zip targets> .
ATAK_CI=1 ./gradlew assembleCivDebug
unzip -p app/build/outputs/apk/civ/debug/*.apk assets/usermanual.pdf > /tmp/m.pdf
pdfinfo /tmp/m.pdf | grep Pages && pdftotext -f 1 -l 1 /tmp/m.pdf - | head -5
```

The title page must show the version you are shipping. `runTypst` rewrites
`plugin-version` in `usermanual.typ` **in place** during the build, so that tracked
file drifts under you and the zip can carry a stale stamp; it is corrected at build
time, but commit the value so the tree, the zip and the PDF agree.

**Bump `PLUGIN_VERSION` before building zips, every time.** Two builds have gone
out under one version number twice. A resubmission after a failure is a new
version, not the same one again. Mechanical since 2026-09-06:
`submission-zip.sh` refuses a version that `~/atak-dist/signed/` already holds for
that target, because a same-version build carries the same `versionCode` and
no MDM would push it.

**The download links at the top of the README and guide are part of the
release.** They name a tag and asset filenames that do not exist until the
GitHub Release is created, so nothing on the page looks wrong until a user
clicks one. Map Depot 1.6 went out with every link aimed at a v1.5 release that
was never created, because 1.5 was folded into 1.6 and the block was never
re-stamped. `scripts/check-download-links.sh <Plugin>` checks the block against
`PLUGIN_VERSION` with no network, `--live` proves each link returns 200 once the
release exists, and `.claude/hooks/release-links-guard.sh` blocks the subtree
push and `gh release create` when the check fails. `--fix` re-stamps the
block to `PLUGIN_VERSION` (download line, guide version header, every asset
link's tag and APK name, nothing else), and `submission-zip.sh` runs it and
commits the result before zipping, so the block moves with the bump by itself.
Cursorwerx 0.3 and 0.4 both reached the ship prompt linking the release before.

## Downloaded data survives a restart with no network

Once a plugin has downloaded something a crew uses in the field, it comes back
after ATAK or the phone restarts **with no network**, whether its layer was on
or off. The operator's words (2026-10-06), on finding Feature Layer deleted a
switched-off layer and kept it only in memory: *"layers once synced need to
come back on if phone is restarted and have no internet ... I can't believe I
did not make that a requirement."* Field phones lose signal, and ATAK restarts
on its own under low memory.

Decide per kind of data, and write the decision in the PLAN:

- **Keep** reference and incident data: perimeters, zones, fire history,
  obstacles, infrastructure, sites and frequencies, map packages, camera
  locations, closures and road work, heat detections, alerts and TFRs. A
  time-limited item past its end is shown as expired, never silently as current.
- **Do not keep** what is live by nature and misleading when old: video, stills,
  traffic-flow tiles, crash reports. Atmosphere decides its own.

How:

- **On/off and filters hide, never delete.** With a feature store: write every
  fetched feature, hide with `setFeatureSetVisible` on a `visibleOnly`
  `FeatureLayer3` (which also drops a hidden set's labels), and create new sets
  with the current visibility. Feature Layer `9932483` is the reference.
- **The pane comes back too.** The list, counts, details on tap and the time of
  the last good fetch are rebuilt from disk. A map that draws while the pane says
  "0", or a tap that says "expired", is the gap, not a fix.
- **A failed fetch never empties anything; a partial one merges** with what is held.
- **Say it in words** on the status line: `No network, showing what this phone
  saved 2 h ago.`, never the host error.
- **Files go in `FileSystemUtils.getItem("tools/<plugin>")`**, written to a temp
  file and renamed, never in Android's cache dir, which the system clears.

**It is not only downloads.** Anything the operator set up on the map, a
launch point, a drawn area, a mode, a typed number, comes back too and repaints
at start (UAS Flight Plan lost its launch point at every reload, 2026-10-06:
*"i thought we had a new rule about this sort of data survives restarts"*).
Stopping takes things off the map and forgets nothing; only the user's own
Clear forgets.

Test it on a device before the ship prompt: switch the layer off,
`adb shell svc wifi disable` (adb over USB keeps working), restart ATAK, switch
it on, then `svc wifi enable`. Test a reinstall as well as a kill: a force-stop
never runs the plugin's `onStop`, an install or upgrade does, and UAS Flight
Plan passed the kill while every reinstall lost the plan. Where every plugin stood on 2026-10-06, with the
fix for each: `../atak-plugins-notes/docs/AUDIT-2026-10-06-offline-after-restart.md`.

## Every plugin works on FirstNet

The crews are on FirstNet LTE, and FirstNet gives the device an IPv6 address
that Android tries first. Some agency firewalls block that address. On
2026-11-17 Sit Rep showed "no census data" in Arlington VA on a Note 20: the
Census Bureau's firewall answered every FirstNet IPv6 request with a
`Request Rejected` page (HTTP 200, HTML) and the same request over IPv4 with
data. EPA's `geodata.epa.gov` never answers FirstNet IPv6 at all, so each
request waited out the 15 s connect timeout. Every one of those hosts works
from the Studio, so no desk test finds this. The operator made it a rule the
next day: whatever caused this is addressed across the whole fleet.

- **Every host a plugin calls has a probe result from a FirstNet device.**
  `scripts/check-firstnet.sh --probe <Plugin>` runs curl on the device over
  IPv6 and IPv4 and records each host in
  `../atak-plugins-notes/firstnet-hosts.txt` (commit it there by name). A
  device on a FirstNet phone's hotspot counts: its egress is rejected the
  same way (s10-dev-3 on the Note 20's hotspot, 2026-11-18).
- **A host that fails on FirstNet needs the IPv4 fallback.** Copy Sit Rep's
  `net/Http.java`: it retries a `Request Rejected` page over the host's IPv4
  address on a TLS socket that still checks the certificate, and
  `ipv6Dead()` sends a host whose IPv6 address does not take a connection in
  3 s to IPv4 for the session.
- **The gate:** `scripts/check-firstnet.sh <Plugin>` needs no device. It fails
  on a host never probed or probed more than 120 days ago, and on a bad host
  in a plugin with no fallback. `submission-zip.sh` runs it before zipping
  and `/release` runs it again.

Status on 2026-11-18 (all 116 hosts on `main` plus FireView probed): bad on
FirstNet are `tigerweb.geo.census.gov` and `geocoding.geo.census.gov`
(rejected) and `geodata.epa.gov` (silent). Sit Rep 0.3 handles all three;
Feature Layer (TIGERweb) and FireCast (Census geocoder) need the fallback in
their next release.

## Anything that keeps running after the tap

ATAK runs one tool at a time and ends the active tool whenever another starts,
a dropdown or pane opens, or Back is pressed. Work that must outlive a tap (a
recording, a live feed, a download, a self-marker listener) lives in a component
that lasts for the plugin's life, never inside a `Tool`; the tool is only its
bar. FOBS 0.4 went to the field with a GPS recording inside its tool, and
switching base maps ended the walk.

Before a device test and again at the ship prompt, stage every interruption in
`../atak-plugins-notes/docs/CHECKLIST-background-behavior.md` that applies:
other tools, base map switch, Back, pane closed and reopened, ATAK backgrounded,
screen locked, Doze, network and server drops, Data Sync present or absent,
plugin reload, ATAK killed. Each PLAN carries a "Background and interruptions"
section answering the list; "not applicable" is an answer, silence is not.

**HARD RULE 2 — every plugin release updates the TAKwerx Market.** The
operator's words (2026-09-05): *"any of the plugins we produce that get updated,
the takwerx market has to be updated and know about it."* The Market installs
whatever `mapdepot.takwerx.org/depot/<plugin-api>/product.inf` says is newest,
and nothing updates that file on its own. Map Depot 1.6 shipped with the catalog
still on 1.4, and the Market installed 1.4 on the operator's phone the next day,
which read as "the Market is broken". A release is not shipped until the live
catalog offers it on every ATAK target it was built for, and a new plugin's first
release is not shipped until its repo is in `refresh_depot.py` so the Market
lists it at all.

Mechanics: `scripts/check-depot-catalog.sh <Plugin>` checks the live catalog
against `PLUGIN_VERSION` on every target the README links; `--refresh` first
rebuilds and publishes it from the GitHub Releases
(`../atak-plugins-notes/tools/publish_depot.sh`, which refuses to remove or
downgrade anything). `/release` runs it as a step, and
`.claude/hooks/ship-close-guard.sh` blocks `/release` from re-locking until the
check passes. A nightly launchd job on the dev Mac runs the same publisher, so
a missed step self-heals within a day. Do not work around the guard; fix the
catalog.

## Process rules inherited from infra-TAK

- Plan-first for anything beyond a hot fix — PLAN doc in `../atak-plugins-notes/docs/`.
- Write a HANDOFF in `../atak-plugins-notes/docs/HANDOFF-<YYYY-MM-DD>.md` at the end of any
  chat longer than ~10 turns.
- **Security scan when the code lands, not at ship.** Ship-time was the rule and it
  was wrong: Map Depot's incident-map clients were written across 0.7-1.0 and first
  scanned at the 1.3 ship prompt, which found a path-traversal in the removal path
  and cost a signed release that was already verified on hardware. The scan is
  cheap and the round trip is not.

  Run `/security-review` **in the session that writes it**, before the commit,
  whenever a change touches any of: network fetch, file writes or deletes, path
  construction from external input, parsing anything a server sent, or a version
  bump of vendored third-party code. Record the result (date, commit, outcome) in
  `../atak-plugins-notes/docs/`. `/release` then cites that record instead of
  discovering things when the APKs are already signed.
- **`/new-plugin` is the ONLY way a new plugin starts**, invoked on the first
  message that proposes one — see "Creating a plugin".
- **`/release` is the ONLY path to `main`, a tag, or a GitHub Release.** It was
  `/ship` until 2026-11-24, when Claude Code shipped a built-in `ship` skill
  (commit, push, open a pull request) that took the name: the operator typed
  `/ship SitRep` and got its usage text. Never name this skill `ship` again. The
  PreToolUse hook `.claude/hooks/git-guard.sh` mechanically blocks merge-to-main,
  `git tag`, pushes of main/tags, and `gh release create`; `/release` runs pre-flight
  (publish scrub, device-verification evidence, security scan, zips, open issues,
  commit scan), presents the ship prompt, and unlocks the guard for 30 minutes
  after an explicit "Ship it". Never create `.claude/.ship-authorized` outside
  `/release`. General approval given before the prompt does not count. Shared
  files (scripts, hooks, this file) go to `main` with `/release tooling` the same
  day they change: merge and push, nothing published anywhere.
- **A file that cannot change the APK is published with `/release <Plugin> docs`,
  not with a version.** A README, a guide, a screenshot, a LICENSE. Until
  2026-09-14 the only route to a plugin's public repo was the subtree push
  inside a release, and a release refuses a version already signed -- so the
  LICENSE two contributors were waiting on (takwerx/comms#1 and #2) could only
  be published by inventing a version: a new tak.gov submission, three fresh
  signed APKs and a Market refresh, to ship a text file. `docs` merges to main
  and subtree-pushes, and stops: no tag, no release, no catalog, no version
  bump. `scripts/check-docs-only.sh <Plugin>` is the gate and refuses any change
  under `app/`, `gradle/` or the build files, so a docs ship can never quietly
  publish a different plugin than the one already signed.
