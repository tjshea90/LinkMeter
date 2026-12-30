# Round 76: the AI Hub audit of 2026-12-30 (F1-F42)

Started from bc41614 (v0.2.369 + docs), work branch `claude/linkmeter-ai-review-limzn6`, to be released from `claude/runapp-pause-r74`. The list below is the report's own; it was written by AI models, so each item is checked in the code before it is built.
ORDER: build all of it; skip only what is wrong, already done, or breaks/slows something; screen and settings looks stay exactly as they are; no question to the owner; release when build and tests pass.

## State
All 42 items are built (comments in the code say "round 76 (Fn)"). Every claim was checked in the code first; none was wrong. Where the code differs from the report's proposal:
- F9: `ActivityCursorTest` expected the old answers exactly; it now expects them plus only rows the asker never had.
- F18: the counter is also raised by `TextsVault.wipe`.
- F21: what even a scan of all conversations did not find is not looked for again for ten minutes (a chat without a text conversation, a new number).
- F28: the last airplane command of "Restore everything" answers for airplane mode only; mobile data is switched on as before.
- F33: the first name in a folder costs no question more than before; later ones ask `stat` for the chosen name.
- F37: the same newest message may be asked about twice at once (the notification can come after the message), then every 10 s, with one more try after the wait if the conversation is still open and unread. A plain 10 s pause would have left such a message unread on the phone.
- F31: a transfer whose connections all failed ends at once; what was measured until then counts as before.
F21 is tested in `tools/uipreview` (`SmsStoreListTest`). Not covered by an offline test (Android code): F1, F3, F4, F7, F8, F10, F11, F13-F15, F19, F22, F23, F26-F28, F30, F31, F38, F41, F42.

## 4. The fix list

All files are in `app/src/main/java/com/tj/linkmeter/` unless a path is given. "Tablet" or "phone" says which side the change works on; it is one APK for both. "`go`" means the tablet match, `vps emu start go`.

### A. Bugs, crashes, security and data problems

#### F1. Opening Calls > Headset a second time closes the app (tablet)
- **From:** R1-01.
- **Checked:** `CallsTab.java:245-248`; reproduced on `go`.
- **Now:** the headset panel is added to the newly built `body` while it still belongs to the old one. Calls > Headset > Home > Calls gives `IllegalStateException: The specified child already has a parent`, and the app is gone.
- **Change:** just before `body.addView(panel, …)`: `ViewParent old = panel.getParent(); if (old instanceof ViewGroup) ((ViewGroup) old).removeView(panel);`
- **Risk:** none seen. The panel only leaves a body that is no longer shown.
- **Cost:** nothing.
- **Test:** the same taps on `go`, three times. The panel shows each time and `vps emu crashes` has no new entry.

#### F2. The guard against a wrong PIN is undone at every start of the tablet app (both)
- **From:** R1-02.
- **Checked:** `PinSync.java:37, 57-70`; `Screen.java:259-267`; `PhonePin.java:38-46`.
- **Now:** `PhonePin` promises that after two wrong tries the PIN "is NOT typed again until the PIN is saved again". But the tablet sends the saved PIN again once per run, and `set()` resets both counters. A PIN that is no longer right is therefore typed again after each restart, and Android can lock the phone out.
- **Change:**
  - `ensure()` sends to `/screen/pinsave?sync=1` (give `push` a flag). Saving in Settings keeps the plain address.
  - In the route, when `sync=1` and the PIN equals `PhonePin.get(c)`, answer the same text without calling `set()`.
- **Risk:** a phone whose data was cleared has another (empty) PIN, so it is saved as today. An old phone app ignores the unknown parameter, and an old tablet app sends none.
- **Cost:** nothing.
- **Test:** extend `test_screen_routes.py` (same PIN with `sync=1` keeps the counters, without it they reset). By hand: two wrong PINs, restart the tablet app, and `/screen/pinstate` still says "failed".

#### F3. A question that arrives after its screen is gone closes the app (tablet)
- **From:** R1-07, R1-14 (dialog part), R10-06, R12-48, R12-162, R12-163.
- **Checked:** `Transfers.java:91-105`; `FilesTab.java:1151-1153`; `FileDialogs.java:33-78`; `AppStream.java:229-237, 350-365, 371-412`; `ActivityLogCard.java:482-500, 557-582`; `Call.java:140`.
- **Now:** on Android 10, Back from Home destroys the screen while the app lives on. Late answers still open a dialog on it (BadTokenException). The file question also waits without end, which keeps the old screen in memory.
- **Change:**
  - `Transfers`: in the posted runnable, when `act.isFinishing() || act.isDestroyed()`, count the latch down (the default answer is already Stop). Wait with `while (!latch.await(1, TimeUnit.SECONDS)) if (act.isDestroyed()) return TransferEngine.Decision.stop();`
  - `AppStream.pick`: the same check at the top of the answer, then `pickEnded(act); return;`. `hooksGone` also raises `PICK_GEN`.
  - `ActivityLogCard`: `if (cancelled[0] || act.isFinishing() || act.isDestroyed()) return;` before each dialog.
- **Risk:** a transfer that was waiting for an answer stops instead of hanging, and nothing is overwritten. I left `Call` itself alone, because the 5G test puts the phone back through the same callbacks.
- **Cost:** one check per second while a question is open.
- **Test:** on `go`, start a copy with a name clash, press Back from Home at the question, and open the app again. There is no crash and a new copy can start.

#### F4. A picked file that can no longer be read closes the app, and a file of "size 0" is sent empty (tablet)
- **From:** R12-08, R12-77, R12-164 (part), R16-01, R12-07 (part).
- **Checked:** `Attach.java:189, 221-229, 236-254`; `TextThread.java:1020, 1207`.
- **Now:**
  - Only `IOException` is caught, but `openInputStream` throws `SecurityException` when the permission has ended. In Files the app closes; in Texts the bubble stays on "Sending…".
  - A provider that answers 0 for "I don't know the size" makes an empty file.
- **Change:**
  - Catch `IOException | RuntimeException` in both places and take the existing failure path.
  - `copyToCache` deletes its temporary file in that case too, and checks for Stop at every chunk.
  - `size < 0` becomes `size <= 0`, so the real size is learned first.
- **Risk:** a really empty file is copied aside (0 bytes) and sent as today. `Store.Cancelled` is still caught first.
- **Cost:** nothing.
- **Test:** a unit test with a stream that throws `SecurityException`. By hand: send a file from a cloud provider.

#### F5. A copy made by the other device: cancel and failure leave the wrong files (both)
- **From:** R1-17, R2-01, R10-04, R12-01, R12-02, R12-03, R12-108.
- **Checked:** `FsJobs.java:48-89`; `DiskStore.java:292-305, 326-340`; `TransferEngine.java:466-470`; `FsApi.java:370`.
- **Now:**
  - The state "err" is published before the cleanup, so the tablet starts copying file by file into a folder that is being deleted.
  - A cancel at the very end, or with only empty files, leaves the copy behind.
  - When the target already exists, the cleanup deletes it, although this job never made it.
  - `sizeOf(from)` walks the whole tree first, for a number nobody reads.
- **Change:**
  - `DiskStore` throws its own `Exists extends IOException` (same words). `FsJobs` catches it first and removes nothing.
  - After `copyTree`: `if (j.cancel) throw new Store.Cancelled();`
  - In every other failure: clean up, then set `err`, then set `state`.
  - Drop the `sizeOf` line. The "total" field stays in the answer as 0.
- **Risk:** the tablet waits until the cleanup is done, which is the purpose. The only reader of the answer uses `done` and `state`.
- **Cost:** saves one full walk of the tree per copy.
- **Test:** `TransferEngineTest` and `FsProtocolTest`: target exists and survives; cancel after the last byte leaves nothing; "err" is only seen after the cleanup.

#### F6. Deleting or moving a folder together with a file inside it reports a failure (tablet)
- **From:** R12-06.
- **Checked:** `TransferEngine.java:131-152, 175-201`; reproduced on `go`.
- **Now:** Files > search "aa", select the folder "aa" and the file "aab" inside it, Delete: "Deleted 1 item. 1 failed." The folder took the file along. A move fails the same way and keeps the cut list.
- **Change:** a helper `topMost(paths)` drops every path that has another selected path above it, or is named twice. Put the lower-cased paths in a `HashSet` and walk up with `FsPath.parent`.
  - `deleteAll` uses it and counts the dropped ones as deleted.
  - `Transfers.run` uses it when `job.move`.
  - A plain copy stays as it is, because there the second copy may be wanted.
- **Risk:** the helper only drops what the folder brings along anyway.
- **Cost:** a few set lookups per selected item.
- **Test:** `TransferEngineTest` with both orders. On `go`, the same taps say "Deleted 2 items."

#### F7. The helper that keeps the phone's panel off hangs for up to 6 seconds (phone)
- **From:** R1-12, R2-02, R10-01, R11-01, R14-02, R15-01. R16-02 calls it harmless (section 5).
- **Checked:** `PanelPower.java:85-109`; `AppDark.java:281-289`; `docs/plan/progress/r75-review/README.md:57-61`.
- **Now:** the shutdown hook switches the panel on a second time while the helper is ending and hangs there. The caller waits up to 6 s for it.
- **Change:** `Thread hook = new Thread(PanelPower::on); Runtime.getRuntime().addShutdownHook(hook);`. At the end: `String last = on().replaceFirst("^OK", "OK restored:"); try { Runtime.getRuntime().removeShutdownHook(hook); } catch (IllegalStateException ignored) { } return last;`
- **Risk:** the panel is already on when the hook is removed. A helper that is killed still has its hook, and `IllegalStateException` covers a shutdown that has already begun.
- **Cost:** nothing.
- **Test:** by hand on the phone: end Run app with the panel off, ten times. The panel comes on and the wait is gone.

#### F8. Threads and helpers left behind when a link is lost (phone)
- **From:** R12-31, R1-23, R12-30 (part c).
- **Checked:** `Screen.java:711-777, 1662-1678`.
- **Now:**
  - The reader thread, interrupted in `q.put`, then calls `q.put(END)` on a full queue and blocks for ever: one thread and up to 512 KB for each lost link.
  - `injectorReady`, interrupted during its 17 s wait, returns without ending the helper it started.
- **Change:** remember the interrupt and use `q.offer(END)` in that case. In `injectorReady`, keep the process in a variable outside the `try`, call `Priv.destroy` in the `InterruptedException` branch and restore the interrupt flag.
- **Risk:** in the interrupted case the consumer is already gone, so a missing END harms nobody. The normal end still uses `put`.
- **Cost:** saves memory on the phone.
- **Test:** by hand: with the screenrecord engine, switch the hotspot off ten times during video. The phone app's thread count stays level.

#### F9. Activity Log: lost rows, a second writer, missing titles, and "on" when it is not (both)
- **From:** R1-03, R1-05, R1-13, R1-15, R2-03, R15-06b, R15-31 (part).
- **Checked:** `ActivityVpn.java:142-146, 386-423`; `ActivityLog.java:75-101, 124`; `ActivityApi.java:114-128`; `ActivityJson.java:22-28`; `ActivityLogCard.java:303-311`; `docs/ACTIVITY_LOG.md:100-110`.
- **Now:**
  - After a reconnect a late thread of the old engine still writes into the file through its own object.
  - The peer read drops rows with the same millisecond as the cursor.
  - Page titles and addresses are not sent to the other device, although the documentation promises them.
  - Without Android's OK the card says "On for this device." while nothing is recorded.
- **Change:**
  - `ActivityLog.close()` (synchronized, sets `closed`), called in `tearDown()` before `log = null`.
  - `readFrom`: `if (on || e.whenMs > since)`.
  - `entry()` adds "title" and "path" when they are not empty, and `entryFrom()` reads them.
  - `needsKeyAgain()` is also true for `State.PERMISSION`. The existing sentence and the "Resume with your password" button then appear, and that button asks for Android's OK again.
- **Risk:** `close()` only stops appending, and the next engine makes its own object. `on` means "read from the exact spot where the last page ended", so nothing is sent twice. Old versions ignore the extra fields.
- **Cost:** a few bytes per row with a title.
- **Test:** `ActivityLogTest` (two rows in one millisecond across a page), `ActivityApiTest`, `tools/activity_e2e.sh`.

#### F10. Fast Wi-Fi comes up after it was switched off (tablet)
- **From:** R12-46, R12-55, R1-04 and R12-148 (the part that can happen).
- **Checked:** `FastVpn.java:134-145, 184-215, 227-259, 263-281, 335-385`; `ActivityVpn.java:174-188`.
- **Now:**
  - During the first attempt the state is still OFF, so `stop()` sends nothing. After its probe (up to 6 s) the attempt checks only `wanted` and sets the VPN up.
  - Off and on again quickly: the late stop ends the newly started service.
  - With a pause and state PERMISSION, `resumeIfWanted` still calls `consent()`, which takes the VPN slot from another VPN app.
- **Change:**
  - Keep `private volatile int lastStart`, set at the top of `onStartCommand`.
  - One method `offNow(int startId)` with the lines of `onRevoke`, ending in `if (stopSelfResult(startId)) stopForeground(true);`. Use it in STOP, in `onRevoke`, and after the probe: `if (!Cfg.fastWanted(this)) { offNow(id); return; }`, with `id` read at the top of `attempt()`.
  - The STOP branch clears the choice only when `BY` is given, because Home and the tile have already done so.
  - `ActivityVpn`'s STOP also ends with `stopSelfResult(startId)`.
  - `resumeIfWanted`: with a pause, start only when OFF, then return in every case.
- **Risk:** `stopSelfResult` ends the service only when no newer start has come, and that newer start has its own attempt in the queue.
- **Cost:** one read of a setting per attempt.
- **Test:** `FastRulesTest`, `tools/fast_e2e.sh`. By hand: on and off within 2 s, then off and on; Android's key icon follows the switch.

#### F11. Floating phone and its texting card (tablet)
- **From:** R1-06, R1-08, R1-16, R12-72, R12-83.
- **Checked:** `FloatingPhoneController.java:237-261, 285-306, 637-683, 890-910`; `MiniTexts.java:96-160, 429-497`; `MiniTextView.java:140-144, 434, 471-476`; `MiniPhoneView.java:410-415`.
- **Now:**
  - After `stop()` a late answer still calls `update()`, and the listening or the window starts again.
  - The card's network loop dies at an unexpected `RuntimeException`.
  - Call in an app chat puts the digits of its internal key on the dial pad.
  - All conversations share one input box: words typed for one person stand ready to send in the next conversation.
  - Every new message scrolls a reader down.
- **Change:**
  - `private boolean stopped` (false in `start()`, first line of `stop()` sets it); `update()` and `say()` return when it is set; the four `() -> true` become `() -> !stopped`.
  - Catch `IOException | RuntimeException` in the loop and the network tasks.
  - The Call button passes "" when `PhoneNumbers.forSending(number).isEmpty()`, so the phone card opens with an empty number.
  - In `bind()`, THREAD branch: when `texts.key` differs from `boxKey`, keep the old words in a map under the old key and put in the words of the new key. `reset()` clears the map.
  - Follow only when near the end, when the mode or the conversation changed, or when the newest message is a new one of mine.
- **Risk:** the key only changes when another conversation opens (`showThread`, `showNew`), so words never move while someone types.
- **Cost:** a few unsent words in memory while the card is open.
- **Test:** `FloatingLogicTest`. The card needs "draw over other apps", so test by hand where Android allows it.

#### F12. Run app: a damaged picture restarts too much (tablet)
- **From:** R1-09, R12-63.
- **Checked:** `AppStream.java:477, 905-912, 1031-1061, 1077-1125`; the model is `ScreenTab.java:1064-1135`.
- **Now:** a damaged picture plans a new start after 100 ms, but the end of the old video is also handled as a drop. The sound restarts, the wait grows, and the limit of 6 in 30 s can be reset. "Tap here to try again" does not count as somebody being there, so the screen may go off.
- **Change:**
  - Field `resyncGen`, set to `g` where the 100 ms start is planned. In `ended`, after the first check: `if (g == resyncGen) { video = null; if (gotFrame) stoppedAt = android.os.SystemClock.elapsedRealtime(); return; }`
  - `somebodyIsHere();` as the first line of both "try again" listeners.
- **Risk:** the planned start still runs. The branch that gives up does not set the field.
- **Cost:** saves a sound restart.
- **Test:** `VideoRetryTest`, plus a case "damaged, then ended" that counts no drop.

#### F13. A dead sound output keeps the sound stream running in silence (tablet, low)
- **From:** R1-10.
- **Checked:** `PhoneSound.java:155-156`.
- **Now:** the answer of `track.write` is ignored, so a broken output counts as played.
- **Change:** `int w = track.write(pcm, 0, info.size); if (w < 0) throw new IOException("the sound output stopped (" + w + ")"); written += w / 4;`
- **Risk:** the caller already restarts the sound, at most three times.
- **Cost:** nothing.
- **Test:** by hand: connect and disconnect a headset during Run app; the sound returns.

#### F14. After an error the next copy on the phone is not told to the tablet (phone, low)
- **From:** R1-11.
- **Checked:** `PhoneClip.java:146-182`.
- **Now:** `pendingGets` is lowered on a time-out, but not on the error answer or an interruption. The next real copy is then taken for an answer.
- **Change:** `pendingGets = Math.max(0, pendingGets - 1);` before those two throws.
- **Risk:** it can only make LinkMeter report one change more, which the code's own comment calls harmless.
- **Cost:** nothing.
- **Test:** by hand: make a read fail (screen locked), copy on the phone, and it arrives.

#### F15. A stop during the start leaves the port taken (phone, tiny)
- **From:** R1-20.
- **Checked:** `SenderService.java:158-215`.
- **Now:** when `stop` comes while the port is being opened, the loop never runs and nobody closes the socket.
- **Change:** after the accept loop: `try { ss.close(); } catch (IOException ignored) { }`
- **Risk:** closing twice is harmless.
- **Cost:** nothing.
- **Test:** by hand: switch the service off and on quickly, ten times. No "port busy".

#### F16. "Black screen" on the phone falls away when the theme changes (phone)
- **From:** R1-22, R14-12.
- **Checked:** `app/src/main/AndroidManifest.xml:94, 106`; recorded in `HANDOFF.md` as "seen, not built".
- **Now:** `BlackoutActivity` lacks `uiMode` in `configChanges`. A change between light and dark builds it again, and its permission to show lasts only 20 s.
- **Change:** add `|uiMode`, as `MainActivity` has it.
- **Risk:** the screen is plain black, so nothing in it depends on the theme.
- **Cost:** nothing.
- **Test:** extend `tools/test/test_theme_switch.py`. By hand: switch the theme with the black screen on.

#### F17. Undo of a deleted conversation does not bring back its pin, archive mark and draft (tablet)
- **From:** R12-80.
- **Checked:** `TextsLocal.java:240-262`; `TextsTab.java:1911-1955`.
- **Now:** `clear()` also removes the pin, the archive mark and the draft, but Undo restores only the time. The phone usually refuses to delete, so Undo is the normal case.
- **Change:** `Before b = local.snapshot(key)` before `clear()`, holding cleared time, pin, archive mark and draft. `undoClear` calls `local.restore(key, b)`, which writes the draft only when there is no newer one. `clear` and `setCleared` stay for the tests.
- **Risk:** only the undo path changes.
- **Cost:** nothing.
- **Test:** `TextsLogicTest`: pinned conversation with a draft, delete, undo, all three are back.

#### F18. "Nothing of them stays here" is not quite true (tablet, privacy)
- **From:** R1-18, R12-76, R15-04, R15-05a.
- **Checked:** `TextsCache.java:78-137`; `TextsTab.java:694-704, 800-812, 852-871`; `TextThread.java:604-613, 1777, 1791`; `TextsVault.java` (wipe).
- **Now:** a save that is queued or still loading writes the copy again after it was switched off or erased. Opened attachments in `cache/texts-open` and small pictures in memory also stay.
- **Change:**
  - A static counter in `TextsCache`, raised by `clear()`. A save carries the value from before its request and is dropped when it no longer matches.
  - `wipeSavedCopy` also deletes `cache/texts-open`.
  - `Thumbs.dropPrefix("sms|")` in `wipeSavedCopy` and `TextsVault.wipe`.
- **Risk:** a dropped save is only a cache. The next answer is saved as usual when saving is on.
- **Cost:** nothing.
- **Test:** `TextsLogicTest`: take the counter, clear, save, and the store is empty.

#### F19. Too many or too large attachments are uploaded, refused and lost (tablet)
- **From:** R12-85, R15-03c.
- **Checked:** `TextThread.java:1055-1068`; `SmsApi.java:50-51, 875-889`.
- **Now:** the box and the attachments are cleared first and everything is uploaded. Only then does the phone say that the limit is 10 files or 20 MB.
- **Change:** at the top of `sendNow`, before `flow.sent()`: when `pending.size() > SmsApi.MAX_FILES`, or the known sizes add up to more than `SmsApi.MAX_TOTAL_FILES`, show the phone's own sentence as a Toast and return.
- **Risk:** unknown sizes count as 0, so nothing is refused that the phone would take.
- **Cost:** saves the upload.
- **Test:** on `go`: attach 11 pictures and press Send. The sentence appears and everything is still there.

#### F20. The state of a long or slow text can stick or be wrong (phone)
- **From:** R11-02, R12-96.
- **Checked:** `SmsResultReceiver.java:22-35, 63-69, 83-94`.
- **Now:** past 200 messages a random one is forgotten, perhaps one that is still going out. The status "still trying" (0x20 to 0x3f) counts as delivered and hides a later failure.
- **Change:** `LinkedHashMap`, so the oldest is forgotten first. A report with status 0x20 to 0x3f returns without doing anything.
- **Risk:** the message stays "sent" until the real report comes, which is true.
- **Cost:** nothing.
- **Test:** a unit test for the eviction order and for 0x00, 0x20 and 0x40.

#### F21. Conversations older than the newest 300 open empty (phone)
- **From:** R12-87.
- **Checked:** `SmsStore.java:876-886, 939-948, 1133-1142, 1200-1257, 1306-1317, 1352-1364`.
- **Now:** search finds an old message, but its conversation shows nothing. Delete and "read" report success without doing anything.
- **Change:** `rawThreads` notes in a field `cacheWhole` whether it saw every conversation. When a key is not found and `cacheWhole` is false, `threadIds`, `keyOfThread` and `header` call `rawThreads(5000, false)` once and look again.
- **Risk:** with fewer than 300 conversations nothing changes. The larger scan is kept until the database changes.
- **Cost:** one longer read on the phone, only when an old conversation is opened. Not measured.
- **Test:** `SmsProtocolTest` with 400 conversations. By hand if the phone has that many.

#### F22. Contacts stay empty, and older calls appear twice (tablet)
- **From:** R12-101, R12-102.
- **Checked:** `CallsTab.java:730-772, 898-929`.
- **Now:** leaving Calls during the first load throws the answer away while `contactsLoaded` stays true, so Contacts is empty until the app restarts. Two taps on "Show older calls" append the same 80 calls twice.
- **Change:** store the contacts (or set `contactsLoaded = false` on an error) before the session check. An answer for older calls is ignored when `before` is no longer the time of the last entry.
- **Risk:** the lists are only touched on the screen's thread, as today.
- **Cost:** nothing.
- **Test:** by hand with the phone: leave during loading and come back; tap twice quickly.

#### F23. A tap on "Answer" or "End call" can be lost (tablet)
- **From:** R15-14.
- **Checked:** `InCallView.java:156-162`.
- **Now:** every news of the call removes the big buttons and builds them again, also under a finger, and their disabled state is lost.
- **Change:** a field `Boolean ringShown`; rebuild only when `ringing` differs from it.
- **Risk:** the buttons depend only on `ringing`.
- **Cost:** saves work.
- **Test:** by hand: hold "End call" while the call changes, then let go. The call ends.

#### F24. Stop does nothing during "Getting ready…" (tablet)
- **From:** R12-14.
- **Checked:** `TransferEngine.java:131-152, 175-201`; `Transfers.java:86-115`; `Store.java:88-113`.
- **Now:** the listing of a big folder cannot be stopped. Deleting sends one screen update per item.
- **Change:** `plan(src, paths, cancel)` and `walk(root, cancel)` check once per folder and throw `Store.Cancelled`. `Transfers.run` catches it before `IOException` and sets `cancelled = true`. `deleteAll` updates at most every 150 ms, plus the last one.
- **Risk:** nothing has been changed on the disk at that point.
- **Cost:** saves screen updates.
- **Test:** `TransferEngineTest`: stop during the plan. By hand: a large folder, then Stop.

#### F25. A folder with more than 12,000 entries shows a size that is too small (both)
- **From:** R1-33, R12-10 (part), R15-07a, R15-07b.
- **Checked:** `FsApi.java:380-408`; `FilesTab.java:1270-1297`; `Store.java:96-113`.
- **Now:** the count takes the first 12,000 entries and calls the result exact. On this device it also builds a list of up to 200,000 rows only to add them up.
- **Change:** `duWalk` becomes static, takes the store, and sets a "partial" flag when `kids.size() >= DiskStore.MAX_LIST`, then goes on. `showDetails` uses it for this device too, without the 3 s limit, and shows the existing words "(so far: it is very large)".
- **Risk:** same numbers for normal folders.
- **Cost:** saves up to about 24 MB in a very large folder (calculated).
- **Test:** `FsProtocolTest` with a store that reports 12,000 entries.

#### F26. The tablet's own hotspot switches itself on after Stop (tablet)
- **From:** R12-50, R12-66.
- **Checked:** `TabletHotspot.java:128-191, 206-217, 258-306, 330-354`; `BootDriver.java:345-354`.
- **Now:** Android answers late. A stop during the start is overtaken by `createGroup` (up to 800 ms later) or by the answer, and the hotspot is on. An old look at the group can mark a new hotspot as off.
- **Change:**
  - `volatile boolean stopAsked` (false in `start()`, true in `stop()` after the "another app" return) and a counter `starts`.
  - `createGroup` returns when `stopAsked` is set or the counter moved on.
  - Its success with `stopAsked` set: `p2p.removeGroup(channel, null)`, set `stoppedAt`, return. The local-only `onStarted`: `reservation.close(); return;`
  - `poll()` compares the counter, and also sets `stoppedAt` and clears `ip`.
- **Risk:** the wanted behaviour "a late answer still turns the hotspot on" after a time-out stays, because a time-out does not set `stopAsked`.
- **Cost:** nothing.
- **Test:** by hand on the tablet only (the test machine has no Wi-Fi Direct): start and stop within a second, ten times.

#### F27. Fast Wi-Fi without the hotspot gives up after one failure (phone)
- **From:** R12-49.
- **Checked:** `FastDirect.java:165-190, 361-409`.
- **Now:** when Android ends the network, one new try is made. If it fails, `up` is already false and nothing tries again, although the comment promises "a few times". The start of the service does not try again either.
- **Change:** one method `again(app, planned)`: at most 5 tries, after 3, 6, 9, 12 and 15 s. It checks the generation, the setting and `paused` under `OPS`; success calls `watch`, failure calls `again`. The receiver and `resume()` use it, and `resume()` sets `againTries = 0`.
- **Risk:** Off and Stop raise the generation, which ends the tries.
- **Cost:** at most five attempts in 45 s.
- **Test:** by hand: switch the phone's Wi-Fi off and on; the network returns.

#### F28. The phone's safety nets are cleared before the work is done (phone)
- **From:** R12-21, R12-26.
- **Checked:** `Actions.java:343-346, 812-822, 938-941`; `Eco.java:229-242`.
- **Now:** "Airplane mode off" clears the safety timers first; if the command then fails, nobody tries again. A saver that was only partly applied throws before its timers are set.
- **Change:**
  - Run the command, then clear, in all three places only when `r.ok()`. Otherwise add the failure to the report.
  - `Eco.applyLocked`: when `a.changed` is not empty, call `arm(...)` and `watchScreen(app)` before the throw.
- **Risk:** switching airplane mode off once more is harmless.
- **Cost:** nothing.
- **Test:** `SystemSaverTest`. By hand: "Airplane mode off" with Shizuku stopped; the timer stays.

#### F29. The 5G comparison can switch 5G on although it was off (both)
- **From:** R12-28.
- **Checked:** `LeverRun.java:443-458, 683-705`.
- **Now:** when the first question fails, "5G was on" is assumed, and at the end 5G is "put back" to on.
- **Change:** when `!ok`, ask up to 3 more times, 3 s apart (stop at once on Cancel). If it still fails, set `cancelled = true` and call `end()`, before anything was switched. An answer without the field is treated as today.
- **Risk:** the run ends with the existing "Stopped" text instead of a wrong result.
- **Cost:** nothing.
- **Test:** `LeverRunTest`, whose fake link can already be "down".

#### F30. The phone is woken after you have left the Screen tab (tablet)
- **From:** R12-18.
- **Checked:** `ScreenTab.java:1763-1778`.
- **Now:** a Wake without an answer is repeated after 500 ms, also when the tab is hidden by then.
- **Change:** the condition becomes `!(wantOn && (sharingOff || !shown))`. The delayed step checks it again; when it no longer holds, call `power.failed(...)` and set `phoneOn = power.on()`.
- **Risk:** a Sleep is still repeated, as wanted.
- **Cost:** nothing.
- **Test:** by hand: Wake with the hotspot off, then switch to another tab.

#### F31. The speed test runs on with dead connections and counts foreign bytes (phone)
- **From:** R12-51 (part), R12-54, R14-11, R15-08 (part).
- **Checked:** `SpeedTest.java:333-405, 407-468`.
- **Now:** when every connection has failed, the phase still runs to its end. Threads that outlive the 4 s wait add their bytes to the next phase.
- **Change:** leave the loop when no thread is alive. One `AtomicLong` per transfer, handed to the pumps, and a `volatile` run number that `over(end, mine)` compares.
- **Risk:** a normal run measures exactly as before.
- **Cost:** saves time on a failed test.
- **Test:** by hand: switch mobile data off during the download phase. The test ends soon, with its reason.

### Needs a screen change, not built

Screen changes are off this round, so these wait for the owner:
- Hide the Call button in the texting card for app chats (rest of R1-06).
- Say why the Activity Log is not recording (rest of R15-06b).
- A contact without a number shows an empty line (R12-86d).
- Contacts whose number starts with `*` or `#` (R1-43).
- The screen finding R14-04.

### B. Slow or wasteful code and memory

The gains below are calculated from the code. None was measured, because a paired phone is needed.

#### F32. One extra question for every file sent (both)
- **From:** R12-05, R15-20.
- **Checked:** `RemoteStore.java:88-120, 212-240`; `FsApi.java:213-216`.
- **Now:** after each file the cached information is thrown away, so the next file asks `/fs/info` again. The other device then lists up to 9 folders only to count them.
- **Change:** keep the version in its own field, filled by `info()`; `modern()` reads that field and asks only when it is unknown. For checks that need no count, send `/fs/stat…&cnt=0`, so that folder is not listed.
- **Risk:** the free space is still asked again. An old app ignores the extra word.
- **Cost:** saves one request per file.
- **Test:** `FsProtocolTest`: ten files, one `/fs/info`.

#### F33. "Keep both" lists the whole folder again for every clash (both)
- **From:** R12-12.
- **Checked:** `TransferEngine.java:323-337, 419, 550, 587`.
- **Now:** 100 clashes in a folder of 5,000 files mean 100 full listings.
- **Change:** one map per run, from folder to the names taken there. Add each chosen name, then ask `stat` once for that name; if it exists after all, list again and choose again.
- **Risk:** a name that became free meanwhile only leads to a higher number.
- **Cost:** the names of one folder in memory during the run.
- **Test:** `TransferEngineTest`: count the calls of `list`, same names as before.

#### F34. Every copy on the other device waits at least 300 ms (tablet)
- **From:** R12-113.
- **Checked:** `RemoteStore.java:300-326`.
- **Now:** the first look comes after 300 ms, also for a tiny file.
- **Change:** wait 25, 50, 100, 200, and from then on 300 ms.
- **Risk:** the same questions, only the first ones sooner.
- **Cost:** up to four more small requests per item.
- **Test:** `TransferEngineTest`. By hand: copy 50 small files within the phone.

#### F35. Marking many conversations writes the whole file once per conversation (tablet)
- **From:** R1-32, R12-70, R15-11.
- **Checked:** `TextsLocal.java:158-165`; `TextsTab.java:1844, 1856, 1883, 1911, 1950, 2068, 2181`.
- **Now:** each step encrypts and writes the complete file on the screen's thread.
- **Change:** `begin()` and `end()` with a depth counter; inside, `save()` only sets `dirty`. Put them around the seven loops, with `end()` in a `finally`.
- **Risk:** the file is written before the tap is finished, as today.
- **Cost:** saves all writes but one.
- **Test:** `TextsLogicTest` with a store that counts writes: 20 conversations, one write.

#### F36. H.265 pictures are searched twice from start to end (tablet)
- **From:** R1-34.
- **Checked:** `HevcNals.java:12-45`; `VideoStream.java:415`.
- **Now:** two full scans and two arrays for every picture.
- **Change:** one method that returns both answers as flags and stops at the first picture unit (type below 32).
- **Risk:** parameter sets always stand before the picture, and all slices of a picture have the same kind.
- **Cost:** saves almost the whole scan of each picture.
- **Test:** `HevcNalsTest` with the present cases, comparing the old and the new answers.

#### F37. "Read" is sent again at every reload (both)
- **From:** R12-86e.
- **Checked:** `TextThread.java:624-626`; `TextsTab.java:278-296`; `SmsStore.java:1354-1357`.
- **Now:** each reload of an open conversation asks again, and each question starts two shell commands on the phone.
- **Change:** remember per conversation the newest message time and when it was asked. Skip when both the message is the same and the last question is less than 10 s old. Forget the entry on an `IOException`.
- **Risk:** the code asks more than once on purpose, because the notification can come after the message. After 10 s it still does.
- **Cost:** saves shell commands on the phone.
- **Test:** by hand: receive five messages in a row, and count the questions in the phone's log.

#### F38. Pictures kept in memory while nobody sees them (tablet)
- **From:** R1-35, R12-117, R15-12.
- **Checked:** `ScreenTab.java:646-673, 724-739, 1503`.
- **Now:** leaving the tab frees the sharp still, but not the last picture of the pictures mode. During Run app both stay.
- **Change:** in `onHide` also `if (pics != null) pics.setFrame(null, 0, 0);`. In `pauseForApp` the same for both, and `stillSeq = -1`.
- **Risk:** `still` is already freed this way. A new picture is fetched on return, so the old one is no longer shown for that moment.
- **Cost:** frees about 1 to 5 MB of a 128 MB heap.
- **Test:** by hand: pictures mode, Run app, and back; the picture returns.

#### F39. Reading the Activity Log makes about 56 MB of garbage (both)
- **From:** R1-30.
- **Checked:** `ActivityRecordFile.java:220-231` and the loop that calls it.
- **Now:** `skipFully` makes a new 4 KB array for each row, and the head of the last row is kept anew for each row.
- **Change:** pass one shared array in, and set `lastHead` once after the loop.
- **Risk:** none; the bytes read are the same.
- **Cost:** saves garbage collection with a full 2 MB log.
- **Test:** `ActivityRecordFileTest`, unchanged.

#### F40. Sorting by name makes up to four strings per number and comparison (both)
- **From:** R12-110, R15-19.
- **Checked:** `FileSort.java:18-66`; `FilesTab.java:737-741`; `FileBrowser.java:142-145`.
- **Now:** 5,000 photos need about 61,000 comparisons, on the screen's thread.
- **Change:** compare the digits in place: skip leading zeros but keep the last digit, then compare the lengths, then the characters.
- **Risk:** exactly the same order, including the last step of plain text.
- **Cost:** saves several hundred thousand small objects per sort.
- **Test:** `FilesCoreTest:177-184`, plus a random comparison of the old and the new method.

#### F41. Scaling a photo keeps two full copies (phone)
- **From:** R1-37.
- **Checked:** `ImageScale.java:45-61`; the model is `ThumbMaker.fit:60`.
- **Now:** every picture is painted on a white copy, also when it has no transparency.
- **Change:** do that only when `turned.hasAlpha()`; otherwise compress `turned` directly and recycle it.
- **Risk:** photos have no transparency, and turning by 90° adds none.
- **Cost:** saves one full bitmap per photo.
- **Test:** a turned photo and a transparent PNG give the same result as before.

#### F42. Requests nobody needs (tablet)
- **From:** R12-65, R12-141, R15-16b (part).
- **Checked:** `SignalTab.java:661-690`; `CallsTab.java:775-784, 860-867`.
- **Now:** the signal hunt sends one more question after Stop. "Calls seen" is sent at every visit, because the entries stay marked as new.
- **Change:**
  - First line of `huntStep`: `if (!hunting || me != huntRun || !shown) return;`
  - A field `seenUpTo`: send only when a new entry is later than it, and set it after a successful answer. The entries themselves stay as they are, so the list looks the same.
- **Risk:** a failed answer leaves the field, so it is sent again.
- **Cost:** saves requests.
- **Test:** by hand: open Recents twice; the second visit sends nothing.

### C. GUI and design improvements

Empty: the owner switched screen and settings improvements off for this round.

### D. New features and feature improvements

Empty. The reports proposed no new feature that belongs to this app.

### E. Organization, code quality and tests

Empty. The tests belong to each item above. For the build, the repo's own rules apply: no libraries, a separate review of the full diff written to `docs/PRERELEASE_REVIEW_v0.2.N.md`, and the release check against 0.2.369.

## 5. Disagreements between reviewers, and how I decided

- **Panel helper.** Six reports want the shutdown hook removed; R16-02 calls it harmless. Fixed (F7): the wait is real, `HANDOFF.md` names this repair, and it is one line.
- **Stopping the VPNs.** R1-04 wants a lock, R12-46 a second check after the probe, R12-148 is unsure. Second check (F10): with a lock the screen's thread could wait for a 6 s probe.
- **Log rows with the same time.** R1-13 wants changed times, R2-03 wants `>=`. Neither (F9): the file position is already exact, `>=` sends rows twice, and changed times falsify the log.
- **A stated file size that is wrong.** R12-07 wants every file checked by reading on, R16-08 has a doubt, R16-01 names only 0. Only 0 and unknown (F4): one more read can block for a long time.
- **`.lmpart` names.** R12-04, R13-01 and R14-07 want other names or a refusal, R15-10 a lock, R2-07 only has a doubt. Left as it is: only one transfer runs at a time, the phone ends a silent upload after 5 s, and unique names would leave orphans behind.
- **Opening the saved texts on the screen's thread.** R12-73 and R13-04 want it moved, R15-23 says keep. Kept: the first list appears from it at once.
- **Open requests after leaving a screen.** R15-02 wants a cancel protocol, R1-40 says they end by themselves. R1-40 is right, and the protocol would be about 200 lines of risk.
- **`getConnectionOwnerUid`.** R14-01 says it needs API 31, so the tablet's log stays empty. R12-145 says API 29. R12 is right.
- **Leftover picture-message files.** R12-97 wants a cleanup, R16-04 says not needed. Not needed: the normal path deletes them.
- **Refused picture message.** R12-94 says the retry cannot work. It can: every send uploads its files again.
- **A second "hold" of the video.** R12-53 wants the state cleared at "resume". Left out: the phone app waits for "held" and then "resumed", and this would break that order.
- **Speed result.** R12-51 wants it taken before the threads end. Left out: late bytes are counted together with their time, and the change would drop part of a slow upload.
- **Send key in a chat field.** R12-100 wants it to send. Left out: Enter as a new line is the owner's own order of round 39.
- **"No changes needed"** (R3, R8, R9) against the rest. The app closes within four taps (F1), so there is work to do.

## 6. Left out, and why

"Unmeasured" means the point is right in the code, but nobody has shown an effect, so it is not worth a risk.

**Report 1**
- R1-19 old folder load overwrites newer fields: wrong, old answers are dropped (`my != b.seq`).
- R1-21 late alarm after a stop (Eco): it only ends the saver.
- R1-24 retry chains (MirrorRate): cheap, and they end by themselves.
- R1-25 (with R12-166) sniffer fed with bytes that were not accepted: only when the 24 MB budget is used up in a connection's first bytes.
- R1-26 shared "truncated" flag: needs two listings at once, one over 12,000 entries.
- R1-27 (with R12-16) socket leak when skipping: dead path, every remote read starts at 0.
- R1-28 `Range: bytes=-`: caught per request, and nobody sends it.
- R1-29 tile call on API 34: wrong, `FastTile.java:26-29` returns earlier on the phone, and the tablet is API 29.
- R1-31 (with R12-19) 16 KB sniff buffer: lives only between the first packets.
- R1-36 (with R12-124) `stillTick`: already done, `ScreenTab.java:1265-1274`.
- R1-38 (with R12-57) zero-window probes: they belong to an app's own open connection, and the VPN goes down at each lock.
- R1-39 exact alarms: the report itself says no change.
- R1-40 replaced long request: ends by itself.
- R1-41 (with R12-32) accessibility nodes not recycled, R1-42 one more copy per packet: unmeasured.
- R1-43 numbers like *86 open "Which conversation?": needs a screen change.

**Report 2**
- R2-04 (with R12-91) duplicate send gets an empty id: wrong, the tablet reads it as "recorded".
- R2-05 lockdown read only at set-up: enough, a change needs a new set-up.
- R2-06 (with R12-150, R16-03) `shares.json` survives "Erase": only the names of at most 100 shares, needed for "open with" after a restart.
- R2-07 `.lmpart` name: section 5.
- R2-08 (with R10-05) an error counts as "name taken": only for old tablets.
- R2-09 fast start accepted for 60 s after a tile press: harmless.
- R2-10 log cursor lost: one row at most.
- R2-11 a measurement.

**Reports 3, 6, 8 and 9**
- R3-01 verdict "no changes". R3-02 20 ms decoder wait, R3-03 rotation check, R3-04 `sleep(0)`, R3-05 idle threads, R3-06 viewer rows, R3-07 statistics timer: the report itself says keep, and I agree.
- R3-08 hold and resume on real devices: section 7. R3-09 parts it did not read.
- R6-01 bitmaps, R6-02 DataFetcher, R6-03 UserPreferences, R6-05 Glide, R6-06 lazy lists: about files that do not exist here, and Glide breaks the no-library rule.
- R6-04 shrinking the code: already on (`app/build.gradle:43`). R6-07 and R6-08 "wishes": not the owner's.
- R8-01 and R9-01 verdict "none". R8-02 a measurement. R8-03, R9-02 and R9-03 say what was not tested or read.

**Reports 10 and 11**
- R10-02 `volatile`: 64-bit fields are read in one step on this processor, and old results are dropped. R10-03: `info()` is already cached. R10-05: with R2-08. R10-07: a measurement.
- R11-03 a shorter wait for the panel helper: not needed after F7. R11-04 and R11-05 keep as is: agreed. R11-06 token in clear text: the owner's known decision.

**Report 12, files**
- R12-04 `.lmpart`: section 5.
- R12-09 same-named opened files: the last one opened wins, and copies are cleaned after 24 h.
- R12-11 listing over 2 MB: needs 12,000 names of over 125 characters.
- R12-13 quadratic `itemsOf`, R12-112 two requests per sent file, R12-116 a thread per share: small and unmeasured.
- R12-15 stuck loading: I found no way to reach it. R12-16: with R1-27.
- R12-107 an extra listing of a folder that is not empty: moves only.
- R12-109 (with R15-18) cached shortcut counts: counts could be 30 s old, gain unmeasured.
- R12-111 row texts, R12-114 2 KB read buffer: not checked closely.
- R12-115 (with R15-15) PDF pages drawn for old taps: rare.

**Report 12, screen, Run app and phone**
- R12-17 boot search without a pause: only while the user waits, and a pause would make it slower.
- R12-19: with R1-31. R12-20 several screenshots at once: one button, and the memory is freed.
- R12-22 no queue for phone actions: a lock could hold "Hotspot on" behind a step of minutes.
- R12-23 profile queue, R12-24 still race, R12-38 pictures loop: harmless, the next answer replaces the old one.
- R12-25 listen limits in BootAssist: applied at the next event.
- R12-27 saver forgets its original first: on purpose, and the user is told.
- R12-29 keyboard not restored: the old one is written down first (`AppSession.java:452`).
- R12-32: with R1-41. R12-33 waiting key lost with the process: the card then asks for the password again.
- R12-34 reset of the screen options: a settings question.
- R12-35 and R12-47 VPN inbox without a limit: the apps' own 256 KB windows end it.
- R12-36 headset timer: only with that option on and Settings open.
- R12-37 the 5G test goes on alone: it must finish to put 5G back.
- R12-39 delayed calls kept in `onDestroy`: removing them all would drop that step. The dangerous ones are guarded in F3.
- R12-40 log rows: bounded by the 2 MB log. R12-41 boot check without a limit: ends after 30 min or by Cancel.
- R12-42 video set-up before the `try`: nothing there throws. R12-43 quick recorder restarts: never seen.
- R12-44 gaps in the restore notes: never seen, and restore tries both ways. R12-45 double end: each video ends once.
- R12-52 two hotspot choices at once: the last one wins. R12-53: section 5.
- R12-56 counter overflow: needs 30 h at 20,000 packets/s. R12-57: with R1-38.
- R12-58 `tearDown` closes twice: wrong, closing clears the descriptor.
- R12-59 late group, R12-60 name lookups without a limit, R12-61 128 MB of buffers, R12-62 surface after a failed start: theoretical.
- R12-64 (with R15-16a) compile time-out: runs once per install, in the background.
- R12-67 wall clock: needs a clock change within a 4 to 10 s wait.
- R12-68 a spot without a reading: it says so (`SignalHunt.java:239`). R12-69 freed memory unused for 1 s: only at the full budget.

**Report 12, texts and calls**
- R12-71 failed messages only in memory: right, but it needs its own round, because a half solution could send twice.
- R12-73: section 5. R12-74 double save per message, R12-75 fetch queues: the phone already groups changes.
- R12-78 a new message is not a draft: only in landscape, and without a recipient it has no place.
- R12-79 long conversation in memory, R12-81 draft saved on leaving, R12-82 "Mark all" takes the shown list, R12-84 one file loaded twice: by design or harmless.
- R12-86a unsent bubbles after Undo, R12-86b forwarding a picture, R12-86c shared search timer, R12-86f names in the card: small.
- R12-86d (with R14-04) "Send a text" is offered for a contact without a usable number: needs a screen change. This is the exact wording for both entries in the list above.
- R12-88 sent list written on the phone's main thread: tens of ms.
- R12-89 mixed-up pictures: needs two within 2 min.
- R12-90 (with R15-03b) upload holds a lock: there is one sender. R12-91: with R2-04.
- R12-92 lock during a file copy, R12-93 "more" missing, R12-95 long preview, R12-98 growing map, R12-99 name refresh: harmless or tiny.
- R12-94, R12-97, R12-100: section 5.
- R12-103 long text without a space: needs thousands of characters.
- R12-104 number of a failed call: the permission is checked before.
- R12-105 chat without a conversation: not in the tablet's list.
- R12-106 saver tapped on and off: needs two taps within a moment.

**Report 12, small notes**
- Screen code, unmeasured: R12-118 panel rebuilds, R12-119 double painting, R12-120 repaints, R12-121 date format, R12-122 icon shapes, R12-123 search in the app drawer.
- R12-125 frame lock: matters only with a second tablet.
- Unmeasured: R12-126a idle checks, R12-126b boot pool, R12-126c reader wait, R12-126d interface list, R12-126e clip length, R12-127 up ring, R12-128 `SpsFix` buffer, R12-129 and R12-140 contact search, R12-130 rescan after a contact change, R12-131 shell calls at delete, R12-132 chat duplicate check, R12-133 lookups per row, R12-134 links per bubble, R12-135 card bubbles, R12-136 call buttons, R12-137 720 px pictures, R12-138 copies with chats, R12-139 merge texts, R12-142a file sizes at clean-up, R12-142b size check after loading, R12-142c repeated query, R12-142d idle cache, R12-143 small maps, R12-144 list pictures.
- R12-145 checked and fine. R12-146 parts it did not read.
- R12-147 Bluetooth permission without a guard: wrong, `MainActivity.java:912-916` has it.
- R12-150: with R2-06. R12-151: with R15-17. R12-161 screen kept awake: by design. R12-166: with R1-25.
- The report itself calls these unproven, and I found nothing that proves them: R12-149 set in `uniqueIn`, R12-152 no `fsync`, R12-153 links, R12-154 deep folders, R12-155 plan of 200,000 entries, R12-156 one request per folder, R12-157 trusted-token race, R12-158 and R12-168 ignored `commit()`, R12-159 64 MB read cap, R12-160 odd characters, R12-165 empty shell answer, R12-167 long typed text, R12-169 double status question, R12-170 custom preset, R12-171 watcher thread, R12-172 log queue, R12-173 leftover reader, R12-174 1 MB decoder input, R12-175 300 ms wait, R12-176 wake lock of 15 min, R12-177 accept loop, R12-178 old signal spots, R12-179 format per character, R12-180 equal times, R12-181a to R12-181k eleven notes on texts, clipboard and calls, R12-182 main-thread costs, R12-183 icon size.

**Report 13**
- R13-01 and R13-04: section 5. R13-02 carrier address range: only the paired tablet uses the relay. R13-03 token cache: unmeasured.
- R13-05 checked and sound. R13-06 token in clear text, R13-07 pairing window, R13-08 public signing key, R13-09 plain PIN: the owner's known decisions.
- R13-10 plain JSON accepted, R13-11 row order, R13-12 documentation ranges, R13-13 early counting: no effect. R13-14 nothing was run.

**Report 14**
- R14-01: section 5. R14-03 "newer calls": wrong, they are API 29 and API 24. R14-04: with R12-86d.
- R14-05 lint check: touches `.github/`, which the pipeline does not merge by itself.
- R14-06 token: known. R14-07: section 5. R14-08 thread start and R14-09 out of memory in a request: theoretical.
- R14-10 keyboard left open: not checked closely. R14-13 a measurement.

**Report 15**
- R15-02 and R15-10: section 5. R15-03a refused files stay on the phone: not needed after F19. R15-03b: with R12-90.
- R15-05b late download opens a viewer: small.
- R15-06a VPN taken back when LinkMeter opens: the owner's rule, it stays on until the user switches it off.
- R15-06c tile looks active: on purpose, its subtitle gives the state.
- R15-09 old views in the picture queue: wrong, only wanted pictures are made.
- R15-13 Files reloads while hidden: cheap. R15-15: with R12-115. R15-16a: with R12-64.
- R15-17 (with R12-151) streamed listings, R15-21 text patterns, R15-22 buffer shift: unmeasured. R15-18: with R12-109.
- R15-23 to R15-27: the report itself says keep.
- R15-28a token, `/apk` and signing key, R15-29 Bluetooth without signatures: the owner's known decisions.
- R15-28b update file swapped within 0.8 s: needs a second paired tablet.
- R15-30 stalled control channel: not checked closely. R15-32 a measurement.

**Report 16**
- R16-02, R16-04, R16-08: section 5. R16-03: with R2-06. R16-05 cached phone address: dropped in an earlier round. R16-06 checked and sound. R16-07 known items. R16-09 nothing was run.

**Reports 4, 5, 7, 17 and 18** held no items.

## 7. The claims I could not confirm

- Hold and resume of the video on the real devices (R3-08).
- The timing of the tablet's own hotspot and of Fast Wi-Fi without the hotspot (F26, F27). The code is clear, but the test machine has no Wi-Fi Direct.
- How the phone (Android 17) behaves with a partly applied saver, with a theme change on the black screen, and with "still trying" delivery reports (F28, F16, F20).
- Whether the phone has more than 300 conversations, so that F21 can be seen there.
- The gain of F32 to F42 in seconds or megabytes. It is calculated from the code, not measured.
- Not checked closely, and therefore not kept: R12-111, R12-114, R14-10, R15-30, and most of report 12's small notes.

## 8. Coverage check

**Wishes:** none, so there are no W-numbers.

**Reading:** every line of the bundle was read. Most reports are stored with one word per line, so I joined those lines instead of reading them in steps of 300. For report 2 I compared both ways, and the text was the same. No part was unreadable.

| Report | Items | Kept | Left out | Where the kept items are |
|---|---|---|---|---|
| R1 | 43 | 27 | 16 | 01 F1; 02 F2; 07, 14 F3; 17 F5; 12 F7; 23 F8; 03, 05, 13, 15 F9; 04 F10; 06, 08, 16 F11; 09 F12; 10 F13; 11 F14; 20 F15; 22 F16; 18 F18; 33 F25; 32 F35; 34 F36; 35 F38; 30 F39; 37 F41 |
| R2 | 11 | 3 | 8 | 01 F5; 02 F7; 03 F9 |
| R3 | 9 | 0 | 9 | |
| R6 | 8 | 0 | 8 | |
| R8 | 3 | 0 | 3 | |
| R9 | 3 | 0 | 3 | |
| R10 | 7 | 3 | 4 | 06 F3; 04 F5; 01 F7 |
| R11 | 6 | 2 | 4 | 01 F7; 02 F20 |
| R12 | 205 | 47 | 158 | 48, 162, 163 F3; 07, 08, 77, 164 F4; 01, 02, 03, 108 F5; 06 F6; 30, 31 F8; 46, 55, 148 F10; 72, 83 F11; 63 F12; 80 F17; 76 F18; 85 F19; 96 F20; 87 F21; 101, 102 F22; 14 F24; 10 F25; 50, 66 F26; 49 F27; 21, 26 F28; 28 F29; 18 F30; 51, 54 F31; 05 F32; 12 F33; 113 F34; 70 F35; 86e F37; 117 F38; 110 F40; 65, 141 F42 |
| R13 | 14 | 0 | 14 | |
| R14 | 13 | 3 | 10 | 02 F7; 12 F16; 11 F31 |
| R15 | 40 | 15 | 25 | 01 F7; 06b, 31 F9; 04, 05a F18; 03c F19; 14 F23; 07a, 07b F25; 08 F31; 20 F32; 11 F35; 12 F38; 19 F40; 16b F42 |
| R16 | 9 | 1 | 8 | 01 F4 |
| R4, R5, R7, R17, R18 | 0 | 0 | 0 | |
| **Total** | **371** | **101** | **270** | |

**Parts of kept items that are left out:**
- R1-04, R12-07 and R12-51: the other half is in section 5.
- R1-14: errors at the start of the service cannot be reached.
- R12-10: search is only affected in folders of over 12,000 entries.
- R12-30: the lock during the 17 s start is harmless.
- R12-54: an empty answer from the speed server was never seen.
- R12-163: other dialogs are only lost when the font or language changes.
- R12-164: for the other workers no trigger is known.
- R15-16b: the phone information tries its next place and then ends.
- R15-31: the viewer's rows are bounded by the 2 MB log.

