# LinkMeter

## READ FIRST: the tablet these apps run on, `TABLET_SPEC.md`

**Before any audit, review, code change or build, open [`TABLET_SPEC.md`](TABLET_SPEC.md): all of it before an audit or a release, otherwise section 1 and every section your work touches.** Optimize for exactly this hardware and Android version, and judge findings against it. Put this in the brief of every worker and subagent.
It covers the tablet side of LinkMeter. The phone side runs on another device with a newer Android: do not apply these limits to it.

The limits that break apps most often (the file has the rest, with evidence):
- Alps 711, MediaTek MT8168B: 4 slow Cortex-A53 cores on one shared clock, 2 GB RAM, **32-bit only** (`armeabi-v7a`).
- **Android 10 Go, API 29.** Java heap 128 MB, no `largeHeap`. Aim for 90 MB PSS or less and an installed size under 40 MB. Storage is nearly full.
- **Not available:** Google Play services, drawing over other apps, notification listeners, picture-in-picture, Vulkan (use OpenGL ES).
- Screen 600x1024 at 170 dpi: 564 dp wide in portrait, so `sw600dp` never applies. Font scale 1.2. Three-button navigation.
- **65.3 Hz, so 15.3 ms per frame;** never hard-code 16.67 ms. The GPU has one core: no blur, little overdraw. Animator scales can be 0.
- Only the accelerometer works, and `hasSystemFeature()` is wrong about sensors and the front camera. No AV1 and no 10-bit video.
- The system WebView is Chromium 74 for good: `?.` and `??` stop a whole script.
- Accessibility services always run, so every frequent screen change costs extra processor time.

Where an older hardware note in this repository differs, `TABLET_SPEC.md` wins, unless a later measurement on the tablet is written down. This repository's own rules win over advice in the spec (its `adb` commands, for example, are no permission to use ADB where a rule here forbids it). Values marked "live" change: read them at runtime.

**Before any work: read every standing rule in this file first** ("Standing rules for all work" below and all the others; Tj, 2026-12-26).

(Round 42, the Run app GUI round, has a standalone handoff for a session with no context: `docs/HANDOFF_GUI_ROUND.md`.)

Read `HANDOFF.md` first: it says what is done, what is not, and how to resume. It is kept SHORT on purpose (it is read at every
start): `docs/HANDOFF_ARCHIVE.md` (old plan, full track texts, dated history) and `docs/APP_REFERENCE.md` (reference) are read only
when HANDOFF.md or a task sends you there; `grep -n` them for a name instead of reading them whole.

Rules for this project:
- Save often: run `tools/checkpoint.sh "what changed"` after every meaningful step.
  Assume the session can be cut off at any moment.
- Keep `HANDOFF.md` Status current before each checkpoint.
- SUBAGENTS ARE ALLOWED (the user, 2026-12-26: "Allow subagents"). This REPLACES the 2026-11-10 ban on them. Work in small
  steps as before.
- NO AGENT WORKFLOWS for this project (the user's decision, 2026-11-10: they used up the usage allowance and cut the work
  off). That means the `Workflow` tool, a script that runs several agents for one track. Do not start one unless the user
  asks for it in that session. How one session carries out what is left: `docs/plan/2026-11-10/README.md`.
- ANDROID'S OWN BATTERY SAVER IS OFF WHILE THE HOTSPOT IS ON (the user, 2026-12-14: "Make linkmeter turn the phone Android
  Samsung battery saver off when the hotspot is in use"). This REPLACES the 2026-11-21 rule that the saver, once the pocket
  return switched it on, stays on until the user turns it off. Now: while the phone's hotspot is on, LinkMeter switches
  Android's Battery saver off whoever switched it on (`HotspotSaverOff`, decisions in `SystemSaver.offStep`/`switchOff`, tested
  in SystemSaverTest); Eco's "Also switch on" option and the pocket return never switch it on while the hotspot is on (they
  answer `SystemSaver.HELD_OFF`). The pocket return still switches it on, and leaves it on, AFTER the hotspot is off. Something
  that keeps switching it back on is not fought for ever: 3 tries in 10 minutes, then LinkMeter waits until the oldest try is
  10 minutes old, and the screens say so. Do not undo this without the user's word.
- REVIEW BEFORE EVERY RELEASE (the user's decision, 2026-12-12: "Yes, add review step", after round 39 shipped a
  serious reconnect bug and five medium ones that a review caught only afterwards). Before the closing plain
  `tools/checkpoint.sh` of any task that changes the app, a SEPARATE review that did not write the code reads the FULL
  diff since the last release. The writing session starts
  exactly ONE fresh-context reviewer (the Agent tool), or the user runs a separate session, that gets only the diff, the
  repo and the task's sources (the reports or the user's ask), never the writer's reasoning. It looks especially for:
  timing and reconnect races (two requests alive at once, an old one ending late, a socket that never times out, a shared
  static one request resets under another), interactions between features (a new feature on an old path), restore and
  crash paths (cut-off, phone restart, Shizuku not ready yet, one step that throws and skips the rest), and old/new
  phone-tablet version mixes (X-Caps). Its findings go to `docs/PRERELEASE_REVIEW_v0.2.N.md` (N = the release it guards)
  with what was done about each. Every High or Medium finding is fixed and re-checked (tests, build, and the reviewer's
  point read again against the fix) BEFORE the release; a finding left open needs a written reason in that file. Until
  that file exists, save only with `NO_RELEASE=1` or `WIP=1`.
- **Release check first, every time (Tj, 2026-12-26; rule 3 of "Standing rules for all work" in `CLAUDE.md`):** before the closing plain `tools/checkpoint.sh`, compare with the last released version. Nothing that worked may be broken, slower or gone, and no more battery, CPU or RAM than needed (look for battery leaks and races). Write what was tested, and what was not, into the handoff. It comes on top of the review above.
- Three kinds of save, cheapest first; use them OFTEN, usage can run out in the middle of anything:
  - `tools/progress.sh <name> <notes-file>`: your notes only (what is done, what you are in the middle of, what is
    next). Seconds; nothing is built; commits only `docs/plan/progress/<name>.md`. About every 15 minutes while a step is
    open. `tools/progress.sh --show <name>` reads them back.
  - `WIP=1 tools/checkpoint.sh "what is half done, what comes next"`: half-done work that may not even compile. Nothing
    is built or merged. Whenever you must stop, or 20 minutes pass without a finished step.
  - `NO_RELEASE=1 tools/checkpoint.sh "..."`: a finished step (tests and build first). Plain `tools/checkpoint.sh "..."`
    only for the closing save of a track or task: it publishes a release.
- When resuming in a NEW session (a new branch): FIRST `git fetch --all` and
  `git merge --ff-only origin/<the session branch HANDOFF names>`. Notes (`progress:`), half-done work (`wip:`) and
  rule-book saves (`note:`) are commits that GitHub never merges into `main` by itself, so the newest ones are only on
  that branch. If the newest commit that is not `progress:` or `note:` starts with `wip:`, it is half-done work to
  finish, not to throw away; `docs/plan/progress/` has the notes that say what it was.
- No third-party libraries. The tablet is a low-RAM Go device.
- Releases are automatic (standing instruction from the user, 2026-11-08). Cloud sessions work only on their designated
  session branch (`ccr-*`) and never push to `main` themselves. GitHub builds and tests every push; a good build on a
  session branch is merged into `main` by the pipeline when that is safe, and published as a numbered release (v0.2.N) if
  the app changed (`.github/workflows/build.yml`, explained in `docs/APP_REFERENCE.md`, section "Releases and the automatic merge"). The user never has to say "merge it".
  - `claude/<name>` branches work like `ccr-*` ones since v0.2.220 (`build.yml` listens to `claude/**`): a push of a FINISHED checkpoint is built, tested,
    merged into `main` and released. Only `wip:`, `progress:` and `note:` saves carry `[skip ci]` and are never built; so a branch whose
    pushes are all of those has no run and no release (2026-12-08: that was mistaken for the branch name). End every task with a plain checkpoint.
  - A `NO_RELEASE=1` save is still built, tested and merged into `main` when that is safe; it only publishes no release.
  - `[no-merge]` in a commit message keeps that commit off main.
  - After the last push, check the run (GitHub MCP `actions_list`, `list_workflow_jobs`) and that the release exists, then
    give the user the releases page: https://github.com/tjshea90/LinkMeter/releases
  - The pipeline refuses to merge by itself when the change touches `.github/`, the signing key or the application id, or
    when `main` has moved. Then say so and ask the user before merging by hand.
- Before starting, run `git fetch --all` and `git log --oneline origin/main..origin/<newest claude/* or ccr-* branch>` so
  unmerged work from an earlier session is not missed.
- Compile before pushing: `./gradlew --no-daemon assembleRelease` (about a minute) where it works. Some cloud sandboxes cannot reach Google's Maven (dl.google.com answers 403): then type-check the whole app with `javac` against an android-all jar and the Shizuku jars (how: `docs/REVIEW_ROUND52.md`, "How it was checked"), say so in HANDOFF, and let CI do the real build.
- Before calling a feature done, trace it end to end (request -> `Api.handle` route -> handler -> reply -> parse). CI only
  proves it compiles. Run `tools/test.sh` (the offline tests; the pipeline runs them too and will not merge if they fail).

## Cut-off handoff rule (Tj, 2026-12-20, permanent)

Any session can be cut off by a usage limit at any moment, and the next session may be a different Claude account that has nothing but this GitHub repo. So:
- **Before any work:** read `CLAUDE.md` and `HANDOFF.md`, then `git fetch --all` as above.
- **During work:** commit and push your session branch after every finished step (the three kinds of save above), never only at the end. Work that is not pushed does not exist for the next account.
- **Keep `HANDOFF.md` Status current at every push:** what is done, what is in progress, the exact next step, the files touched, and how to resume (the session branch to merge and the commands). If something in it is no longer true, fix it in the same push.

## Audit and improvement rule (Tj, 2026-12-21, permanent)

Added on top of the standing rules in this file; it changes and removes none of them. In Tj's words:

> If I ask claude to audit or look for improvements in apps, do not make up improvements if there are none or if they are likely to cause regressions. It is a legitimate response for claude to respond that it could not find updates or changes worth building into the app. Updates and changes must be legitimate and worth building, and unlikely to cause regressions or problems or slow down the app or waste battery.

## Standing rules for all work (Tj, 2026-12-26, permanent)

Added on top of every other rule in this file; it changes and removes none of them. Where another rule here is stricter (a limit on subagents or on releases, for example), that one stands.
**Every session, on any account, reads all the standing rules by itself before any work starts: this section, the cut-off handoff rule, the audit and improvement rule and the rest of this file.** Tj should never have to ask for it. Copy them into the brief of every worker, thread and subagent. Rules 1 to 3 are in Tj's words:

**1. Tools, skills and plugins**

> for any app changes or builds or updates, claude may use any tool, skill, or plugin which can help claude complete the task in any way, such as by improving build quality, speed, efficient claude usage, gui improvements, android coding knowledge and efficiency, or anything else that can improve claude's ability to complete the task and any part of the task. For this, claude may review all current plugins and skills, and also request or make a card for additional plugins and skills not already connected which I can approve. If claude can automatically use plugins and skills without my approval, do so.

**2. A saving system before any work, and frequent checkpoints**

> ALWAYS, for any medium or large task, frequently save progress and data and checkpoint. Claude may save progress, data, checkpoints, and handoffs to the github repo and/or the vps. Always assume that claude usage can run out at any time and interrupt claude in the middle of any task. A fresh claude account and session with zero context should be able to pick up and continue what claude was working on when it was interrupted by usage limits. Ensure that claude sets up and uses a frequent checkpoint, data and progress and note saving system BEFORE beginning any work. Ensure that claude is made aware that it can be stopped abruptly by usage limits at any time and it must frequently save notes, findings, data, and checkpoint all progress for future claude accounts and sessions to resume work without loss of progress or data. This includes, but is not limited to, all findings and reports and research and emulator logs and findings, notes, code changes, code changes in progress, checkpoints, what is done and what needs to be done, etc.

**3. No harm before any release**

> For all future prompts in which I ask for any changes, updates, builds, reviews which result in new builds, our anything else resulting in a new app build and release for any of my apps, before the update is released, ensure that any changes, updates, or new features in the app do not cause regression, slow down the app or any features unnecessarily, break or slow down any features in the app, cause the app to use more battery cpu or ram than necessary (look for battery leaks and races), or otherwise negatively affect the app in any way. Updates to my apps should be positive only and never negatively affect the app. It is claude's discretion whether to thoroughly test the full app comprehensively to satisfy this requirement (such as after any major or important updates which could affect multiple parts of the app), or a small-scale quick test (light testing or targeted testing after small app changes unlikely to cause problems). Make sure that claude automatically sees this standing rule and the other standing rules on every session immediately before any work is started on any project. Make sure claude abides these standing rules and the prior standing rules set before starting any code session or build or change to any of my projects, apps, or github repos. Claude should read all of the rules automatically without any input from me.

**4. Models and effort** (Tj, 2026-12-19, the model updated 2026-12-21): "claude code workers should be deployed at Opus 5.6 at Their maximum Effort level. Agents and subagents should be opus 5.6 max". This holds wherever a model or an effort can be chosen; a session that can't choose its own carries on with the one it has. The best code quality comes before time and usage.

**5. Big Java jobs** (Tj, 2026-12-20): for a large job in Java code (many files, or a big round of changes), install the Java language server (jdtls) at the start of the session, so that the jdtls-lsp plugin catches errors while editing. Small jobs skip it, because the GitHub Actions build still catches compile errors.

**6. Review findings** (Tj, 2026-12-12): "Do not assume correctness". Check every finding in the code before you fix it.

**A new repository** gets all of these rules in its `CLAUDE.md`, and a `HANDOFF.md`, with its first commit.
