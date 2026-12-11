# Audit review, round 36 (2026-12-11): two audits of v0.2.271

THE USER SAID: "review these attached audits. Do not assume they are correct. Implement and release an updated build with all claims you
confirm." The audits: Mica (Muse Spark) "v0.2.271 vs v0.2.267" (R1-R10 + residuals) and a "Round 3" audit (R3-V1..V5, R3-B1..B9). Both
quote the owner on v0.2.271: "much faster but still blurs the screen sometimes. The file picker works." Baseline checked: v0.2.271 is tag
and `main` at ea6ce3b; the session branch ccr-c9477d33-2ppvu2 only adds the `note:` commit f37a976 on top. Round 36 branch:
`claude/audit-v0271-review`. Every claim below was read against the code at that head. NOT RUN ON A DEVICE.

## Screen sharing (the blur)

| Claim | Verdict | What was done |
|---|---|---|
| R3-V1 / Mica R3: the encoder format ladder is all or nothing; a refused key (High profile, B-frame key, a vendor key) also drops the 0.1 s still repeat and the frame-rate cap | TRUE (by code; whether the A15 refuses try 0 is not known: Information shows "encoder settings try N") | `ScreenEncoder.FORMAT_TRIES` = 5 steps: 0 all + High profile + the encoder's OWN highest level for High (read from its capabilities, never a guessed one); 1 all + High without level (= old try 0, skipped when no level was found); 2 all but the profile; 3 only bitrate mode + still repeat + frame cap; 4 bare. Information names what each try kept. |
| R3-V1: "KEY_LEVEL is required with KEY_PROFILE" | PARTLY | Android's docs ask for a level with a profile on encoders; some encoders refuse a profile alone, others take it. Sent as try 0 with the encoder's own maximum, so it can only add a try, never lose one. |
| R3-V2: the 1.5x throughput test makes false cuts on a healthy link | WRONG as stated | A write only blocks once the 128 KB send buffer is full, i.e. there is already real backlog; a 31 ms write of 15 KB means the link drains under 4 Mbit/s. The 1.5x headroom is deliberate and has its own test ("a big picture carried too slowly lowers the bitrate"). Changing it is a governor-number choice (owner, as round 35 said for Mica SS-2). Not changed. |
| R3-V3 / Mica R2: a screen that stops after a cut stays soft (the 2 s calm raise never comes: after the 10 repeats nothing is sent; a keyframe asked for later has no picture to go on) | TRUE (new reasoning, not the round 35 "keyframe at the floor" item: this is about a STILL screen) | `BitrateGovernor`: the encoder's first repeat is recognized by the wait before it (80-160 ms after the previous write ended; off with a frame cap under 15 fps, where moving pictures come 0.1 s apart too). Then the rate goes straight back to the choice and, if it had been cut, one keyframe is owed (8 s gap kept): the next repeat is a clean picture at full rate, the rest refine it. A still screen sends ten small repeats, so this costs the link almost nothing; on a weak link the next movement's slow writes cut again as before. Movement after a long still (a gap over 160 ms) is NOT treated as a stop. Probe: "N times back to the choice when the screen stopped". 7 new checks in `BitrateGovernorTest` (38 total; 2 of 3 mutants caught, the third is equivalent). |
| R3-V3: cuts to 70-85% never ask a recovery keyframe | TRUE by code, small effect while moving | Covered where it shows: a stop after ANY cut now gets the clean picture above. The moving-picture threshold is unchanged. |
| R3-V3: proportional raise after idle | NOT DONE | The stop return above does it at once and only for stops. |
| R3-V4: tiny repeat packets dismiss the sharp still; a blinking cursor keeps it from showing | PARTLY TRUE, the fix is WRONG | The still shows only after 450 ms with no packet, so the repeats (all within 1 s of the last change) never dismiss it: the next packet after it is a real change. A blinking cursor does keep the still away (the video still refines under it). Ignoring packets under 1.5 KB would leave a typed letter or a ticked box hidden under a stale still: worse than softness. Not changed. |
| R3-V5: unbuffered pipe, 4 reads per picture length | TRUE, small | `BuiltInVideo` reads the helper's pipe through a 64 KB buffer. |
| Mica R1: width margin 125% -> 100% | OWNER / A-B ON THE DEVICE | Not changed. A 100% margin is 36% fewer pixels and sharper in motion, with a risk of scaler shimmer near 1:1. Tj's call; can be made a setting next round. |
| Mica R2 (keyframe after > 5 s degraded while moving) | NEEDS THE PROBE | Gate stands: only if the Probe's bitrate block during blur shows `lowest` far under `chosen`. The stop return above is the still-screen part. |
| Mica R6: H.265 decoder chosen by type could be a software one | TRUE (unlikely in practice: hardware decoders list first) | `VideoStream` remembers the hardware H.265 decoder it found and creates that one by name. |

## Fast Wi-Fi, phone service, tablet

| Claim | Verdict | What was done |
|---|---|---|
| Mica R4: `FastDirect.on()` does not recheck its generation after waiting for the lock | TRUE | `onLocked` gives up when the mode went off or the service stopped meanwhile, and removes a group it made if that happened while making it (as `resume` does). |
| Mica R5: a refused SO_KEEPALIVE refuses every relay connection | TRUE in principle (standard option, should never fail) | Set best effort in its own try. |
| Mica R7: counters | PARTLY | The phone relay's counts are cleared when an answer has no relay; "held back N times" counts the times the budget ran out, which is what the card says (wording kept). |
| Mica R8: Thumbs disk cache pruned once per process | TRUE | Pruned on the first save and then after every 10 MB saved, outside the lock. |
| Mica R9: Fast card tick chains can double | TRUE | `tick()` removes a waiting tick first. |
| Mica R10: uploads marked best effort, PIN posts too | TRUE, harmless | Not changed: an upload A/B with Battery saver on decides it. |
| Mica G5 residual (pool made before isolation), VPN `attempt` residuals, PhoneSound / FloatingPhone small allocations, non-atomic counters | LOW | Not changed (no effect without a device sign). |
| Mica G6 residual: no recheck when `unlockIfSaved` returns "" | TRUE | After a Wake's unlock step the "a later Sleep overtook it" check runs whether or not a PIN was typed. |
| Mica residual: ActivityStack `flushAcks` / `sweepUdp` unguarded | TRUE for `flushAcks` (`sweepUdp`'s close is already defensive) | Each ACK failure resets that one connection, as TunStack. |
| R3-B1: Files shortcut list changed on a worker while the screen reads it | TRUE | Replaced whole (volatile, unmodifiable), never changed in place. |
| R3-B2: Screen tab still pictures dropped without recycle | TRUE (not a leak: the collector frees them later) | Recycled at once on both drop paths. |
| R3-B3: tablet sound thread at default priority | TRUE | Audio priority. |
| R3-B4: headset mic asks every minute for ever with no headset | TRUE | After 3 tries, when no headset's call profile is connected, it waits for ACL connect or the headset profile's own "connected" (new receiver action) instead of asking. If the state cannot be read it keeps the old slow retries. |
| R3-B5: refreshed call watch leaves a 30 s request open | TRUE, fix would not help | Closing the tablet's socket does not free the phone's worker: the phone waits on its own timer (`CallApi` `gate.await`, 25 s at most), not on the socket. Bounded by the 1.5 s refresh gap. Not changed. |
| R3-B6: AttachPreview keeps the full-size bitmap | TRUE | Recycled when a smaller copy was made. |
| R3-B7: Texts photo rows rebuild their views on every bind | TRUE, small | A row of pictures only, same count as before: the views are kept and re-pointed (placeholder first, so never the last message's picture). |
| R3-B8: two services without the startForeground guard; receiver without export flag | PARTLY | Guard added (only Android 12+ can refuse; the tablet is Android 10). The receiver flag part is WRONG: these are system broadcasts, exempt, on an Android 10 tablet. |
| R3-B9: battery ask check-then-set race | TRUE | `AtomicBoolean.compareAndSet`. |

Settled items not reopened: smaller SO_SNDBUF, 30 fps / GOP / VBR defaults, governor floors, fewer stills, Annex-B bypass, PTS, decoder
buffers, Wi-Fi lock release, LM-09, HTTP proxy.

## Checks

`tools/test.sh` 30 cases 0 failed (BitrateGovernorTest 38 checks), `tools/fast_e2e.sh` 30 checks 0 failed, `tools/activity_e2e.sh` 18 checks
0 failed. `assembleRelease` cannot run in this sandbox (dl.google.com refused): the pipeline's build is the compile check.

## Ask the user (after installing on BOTH devices)

1. Screen tab and Run app, Balanced: scroll text, then stop. Sharp within about a second, even after a weak spell? During any blur, send
   Control > More > "Probe phone" (the bitrate block: chosen / lowest / "times back to the choice") and the Information box line
   "encoder settings try N".
2. Fast Wi-Fi: one page through the relay works (keep-alive), the Fast card counters look sane.
3. Decision: try the mirror picture at 100% of the tablet's view instead of 125% (sharper in motion, fewer pixels; small risk of shimmer)?
