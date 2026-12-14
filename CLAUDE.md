# LinkMeter

(Round 42, the Run app GUI round, has a standalone handoff for a session with no context: `docs/HANDOFF_GUI_ROUND.md`.)

Read `HANDOFF.md` first: it says what is done, what is not, and how to resume. It is kept SHORT on purpose (it is read at every
start): `docs/HANDOFF_ARCHIVE.md` (old plan, full track texts, dated history) and `docs/APP_REFERENCE.md` (reference) are read only
when HANDOFF.md or a task sends you there; `grep -n` them for a name instead of reading them whole.

Rules for this project:
- Save often: run `tools/checkpoint.sh "what changed"` after every meaningful step.
  Assume the session can be cut off at any moment.
- Keep `HANDOFF.md` Status current before each checkpoint.
- NO AGENT WORKFLOWS AND NO SUBAGENTS for this project (the user's decision, 2026-11-10: they used up the usage
  allowance and cut the work off). One session does the work itself, in small steps. Do not start a Workflow or spawn
  agents unless the user asks for it in that session. How one session carries out what is left:
  `docs/plan/2026-11-10/README.md`.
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
  diff since the last release. This is the one approved exception to "no subagents" above: the writing session starts
  exactly ONE fresh-context reviewer (the Agent tool), or the user runs a separate session, that gets only the diff, the
  repo and the task's sources (the reports or the user's ask), never the writer's reasoning. It looks especially for:
  timing and reconnect races (two requests alive at once, an old one ending late, a socket that never times out, a shared
  static one request resets under another), interactions between features (a new feature on an old path), restore and
  crash paths (cut-off, phone restart, Shizuku not ready yet, one step that throws and skips the rest), and old/new
  phone-tablet version mixes (X-Caps). Its findings go to `docs/PRERELEASE_REVIEW_v0.2.N.md` (N = the release it guards)
  with what was done about each. Every High or Medium finding is fixed and re-checked (tests, build, and the reviewer's
  point read again against the fix) BEFORE the release; a finding left open needs a written reason in that file. Until
  that file exists, save only with `NO_RELEASE=1` or `WIP=1`.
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
  - If your branch is named `claude/<name>` instead, a push starts NO run: the pipeline does not know that name yet. The
    fix is written but waits for the user's yes (`tools/pending/claude-branches.patch`, explained in `tools/pending/README.md`).
  - `NO_RELEASE=1 tools/checkpoint.sh "..."` for intermediate saves (merged into main, no release); plain
    `tools/checkpoint.sh "..."` for the last push of a task, so the user gets a numbered release.
    `[no-merge]` in a commit message keeps that commit off main.
  - After the last push, check the run (GitHub MCP `actions_list`, `list_workflow_jobs`) and that the release exists, then
    give the user the releases page: https://github.com/tjshea90/LinkMeter/releases
  - The pipeline refuses to merge by itself when the change touches `.github/`, the signing key or the application id, or
    when `main` has moved. Then say so and ask the user before merging by hand.
- Before starting, run `git fetch --all` and `git log --oneline origin/main..origin/<newest claude/* or ccr-* branch>` so
  unmerged work from an earlier session is not missed.
- The cloud sandbox can compile the app: run `./gradlew --no-daemon assembleRelease` (about a minute) before pushing.
- Before calling a feature done, trace it end to end (request -> `Api.handle` route -> handler -> reply -> parse). CI only
  proves it compiles. Run `tools/test.sh` (the offline tests; the pipeline runs them too and will not merge if they fail).
