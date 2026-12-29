# Round 75: what the pre-release review left behind (saved 2026-12-29, 23:15Z)

The report is `docs/PRERELEASE_REVIEW_v0.2.369.md`. **Nothing in this folder is applied to the app, built or released.** All of it was made on commit 95e404d (its `app/` = 29dc087).

- `suggested-repairs-R1-R7-O1.patch`: the reviewer's tried repairs for R1 to R7 and O1, 6 files, 37 lines added, 15 removed. `git apply --check` passes on this branch. NOT applied. Check each
  finding in the code first ("Do not assume correctness"), then take the hunks that hold up. `fix-steps/` holds the small scripts that made it (only for tracing a change).
- Throwaway tests that PROVED the findings: `files/` (R1, O1, R6, F1-F3, F10), `robo/mine/` (`RevTextsTest` R2-R4, `RevRunAppTest` R5, `RevActivityTest` R7, `RevFilesTest` R1 through the real Files tab,
  `RevContactsTest`, `RevMoreTest`), `engine/EngineStress.java` (F21, F35, F36), `mixed/` (two processes, old and new versions mixed), `count/` (requests per move), `robo/cmp` (compares pictures), `robo/scan`.
- `type-check.sh TREE`: the whole app with javac in 6 seconds.
- `results/`: what came out (below).

## To run them again
The scripts hold fixed paths of the sandbox that is gone (`/home/claude/work/libs`, `/home/claude/work/rev/...`): make the same folders or change the paths. Nothing here needs Gradle or Google's Maven.
- `libs/`: `android14.jar` = `org/robolectric/android-all/14-robolectric-10818077/android-all-14-robolectric-10818077.jar`, and `x-api`, `x-provider`, `x-aidl`, `x-shared` = the `classes.jar` of
  `dev/rikka/shizuku/{api,provider,aidl,shared}/13.1.5/*.aar`, all from https://maven-central.storage-download.googleapis.com/maven2/ (repo1 answers 429).
- `robo/lib` = the jars in `robo/lib-jars.txt` (from `robo/pom.xml` with Maven and `robo/settings.xml`), `robo/sdk` = `robo/sdk-jars.txt` (`org/robolectric/android-all-instrumented`), `robo/stubs` compiled into `robo/c/stubs`.
- `robo/build.sh TREE NAME`, then `robo/run.sh NAME com.tj.linkmeter.SomeTest`, or `robo/all.sh NAME TREE` for all 22 preview classes (about 30 minutes; run two or three classes at a time instead).

## Results
Run on 29dc087's app code:
| Check | Result |
|---|---|
| `tools/test.sh` (here) | exit 0; last line "30 cases, 0 failed" |
| `tools/fast_e2e.sh` (here) | 43 checks, 0 failed |
| `tools/activity_e2e.sh` (here) | 26 checks, 0 failed |
| `./gradlew assembleRelease` (GitHub, check run 53) | green, with and without the stand-in for Shizuku |
| Preview classes without Gradle (reviewer) | 22 classes: the same result class by class on v0.2.367, this round and the copy with the suggested repairs. 10 tests fail the SAME on all three, so they are not from this round: AccessOffPreviewTest 4, PreviewTest 2, TextsRound4PreviewTest 1, ThemeSwitchPreviewTest 3 (this set-up strips the manifest's theme and has no real resources) |

After the last touch to the repaired copy only 7 classes were run again (`preview-classes-fixed3.txt`, all as before); the interrupted rest is covered by `preview-classes-fixed.txt`, run on the copy a little earlier.

GitHub check run 53 (`check-r75`, id 52607210594, branch `claude/r75-check`, simulated Android 17 phone and Android 10 tablet; details in `results/github-check-run-53.txt`):
| Job | Result |
|---|---|
| build; hold basic 40, over 34, switches 47; pair use 35, switch 35, over 9; pair switch old/old 35 | all passed |
| cost | passed. v0.2.367 against this round: processor time and memory the same within the spread, first picture and touch not slower, no crash |
| offline | FAILED BY THE RIG: `test_release_decision.py` reads `.github/workflows/build.yml`, which the check branch leaves out on purpose. The offline tests before it passed; the two e2e tests after it did not run there (they passed here) |
| previews new and old | DID NOT RUN on either version: "BUILD FAILED" after 50 s, 0 tests. The reason is in `prev.log` of the artifact `previews-new`, not read yet |
| hold mixed | 2 of 54 failed: "tapped its icon", and the check that follows from it. The simulated home screen did not open its app list. Round 74 had the same (`round-74.md`, 01:40Z: happens with and without LinkMeter) |
| pair mix (old phone), pair mix2 (old tablet) | 3 of 10 failed in both, the same three: after Pause the app is not shown any more, and what follows from that. LIKELY THE RIG, NOT PROVEN: the check expects a version that knows no Pause (it was written for v0.2.365), and v0.2.367 knows it. Settle this first: teach `mix()` in `check/pair.py` that both sides can pause now, and run it with v0.2.367 on both sides as the control |
