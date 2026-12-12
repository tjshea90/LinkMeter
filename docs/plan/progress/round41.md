# round41 notes (2026-12-12)
Branch claude/linkmeter-round41 from main 892c872 (v0.2.285 + note). Sources: docs/review-inputs/v0.2.285/ (Mica B1-B10, Gemini B1-B7 S1-S3 C1-C2 F1).
Tj: "Do not assume correctness." Each claim verified in code first; verdict table -> docs/ROUND41_FINDINGS.md.
Verdicts so far (code read):
- REAL: Gemini B3/Mica B3a,b (no retry on fc==null; 5 s pause > 2.5 s age), Gemini B6/Mica B3d (Home with launchCap null force-stops),
  Gemini B7 (two Home dialogs), Gemini B4 (rotation with kb up -> typingOn false), Gemini B2/Mica B4.2 (AppDark.apply no users check; restore no cancel),
  Mica B7 (readAll no ok/timeout check; density read not validated -> origDensity=reset), Gemini B5.1 (restoreNow no retry), B5.2 (15 s thread, trivial),
  Gemini S3 (800+1200 ms sleeps), Gemini S1/Mica B1.2 (fixed 250 ms + up to 5 dumps), Mica B1.1 (no Probe line), Mica B8 (stale queued switches run),
  Mica B4.1 kb not appMode-gated (panel: only for launch=; panel is legit for mirror), B4.4 phone uses DEFAULT_WORDS only, B4.3 retries during Novig,
  Gemini C2 javadocs, S2/C1/F1 picker duplication.
- PARTLY: Gemini B1 mechanism (old app stays resumed through cold start) contradicts pause-before-resume; but false NOT_THERE is real for
  trampolines/dialogs/custom tabs (Mica B1.3) and for a launch slower than the window when the old activity is not yet paused.
  Mica B2: holes real (no gone check before launchOnDisplay; awaitFirst ignores gone); worst case inferred.
- DEFER: B5 resident apps/Flip, B6 badge, B9 device, B10 GUI, A4c phone queue, mirror-ends-app/two tablets.
Plan: fix in order Novig (AppDark, restore-before-Novig block, kb/panel gate, phone words), switch confirm + Probe, B2 gone, ctl retry, Home guards, rotation, S3, B7 density, restoreNow, picker helper, javadocs.

## Step 3 done (code)
All fixes written (see docs/ROUND41_FINDINGS.md). tools/test.sh green. No SDK here: NO_RELEASE checkpoint so CI compiles.
Next: watch CI; then ONE pre-release reviewer (Agent, fresh) with diff 892c872..HEAD + both reports; write docs/PRERELEASE_REVIEW_v0.2.N.md; fix High/Medium; plain checkpoint (release).

## DONE
Released v0.2.290 (CI run 290 green, merged). Review: docs/PRERELEASE_REVIEW_v0.2.290.md. Verdicts: docs/ROUND41_FINDINGS.md. Next: Tj's device checks listed at the end of ROUND41_FINDINGS.md.
