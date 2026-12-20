# Pre-release review for v0.2.324 (round 56: chats (RCS) from Google Messages' notifications, Texts sleeps when not in use)

Guards the release of branch `claude/texts-chats-r56` (expected CI run 324 = v0.2.324). Diff reviewed: `git diff 2bb8bdb..777981a`
(2bb8bdb = `main` = v0.2.323; 777981a = HEAD, three `wip:` commits: the plan, the phone side, the tablet side), 24 files, +2761 / -22 lines.
The reviewer was ONE separate fresh-context session (Opus 5.5, maximum effort) that got only the diff, the repo and Tj's request of
2026-12-20. It did not write the code and did not see the writer's reasoning. No app code was changed by the review.

## What was done about each finding (to be filled in by the writing session)

| Id | Sev | Done | Re-check |
| :- | :- | :- | :- |
| R1 | High | open | |
| R2 | Medium | open | |
| R3 | Medium | open | |
| R4 | Medium | open (a fix, or Tj's choice written here) | |
| R5 | Low | open | |
| R6 | Low | open | |
| R7 | Low | open | |
| R8 | Low | open | |
| R9 | Low | open | |
| R10 | Low | open | |
| R11 | Low | open | |
| R12 | Low | open | |
| R13 | Low | open | |
| R14 | Low | open | |
| R15 | Low | open | |

---

## How it was checked

- Read the whole diff, and the code around every touched method: the SmsApi routes, SmsStore's watching and contact book, SmsService,
  the tablet's Texts polling and badge watch (TextsTab), TextThread's send, reload and mark-read, the AppStream picker, TextsLocal's
  hide list, CrashNote, the server's socket timeouts (Http, SenderService).
- Type-check of the whole app: `/home/claude/tc/check.sh` gives `exit 0`.
- Offline tests: `tools/test.sh` ends `30 cases, 0 failed` (ChatsTest: `116 checks, 0 failed`).
- Android facts were checked against the real framework classes in the android-all 14 jar (`javap -c`), not from memory:
  `NotificationListenerService.getActiveNotifications(...)` returns `null` when the listener is not bound or on a `RemoteException`;
  `onDestroy()` calls `onListenerDisconnected()`; every listener callback is posted to `MyHandler(getMainLooper())`, the main thread;
  `requestRebind(c)` calls `INotificationManager.requestBindListener(c)` and `requestUnbind()` calls `requestUnbindListener(mWrapper)`;
  `Notification.MessagingStyle.MAXIMUM_RETAINED_MESSAGES = 25` (`addMessage` drops the oldest above 25); the message Bundle keys are
  `"text"`, `"time"`, `"sender"`, `"sender_person"`, `"type"` (exactly what `ChatHub.read` reads); `EXTRA_MESSAGES = "android.messages"`,
  `EXTRA_IS_GROUP_CONVERSATION = "android.isGroupConversation"`, `EXTRA_MESSAGING_PERSON = "android.messagingUser"`.
- Android 15+ redaction of one-time codes for untrusted listeners: the AOSP change "Restrict sensitive notifications from untrusted
  listeners" (https://gerrit.omnirom.org/plugins/gitiles/android_frameworks_base/+/9752502c0e863c613e22690a3969ede161f7814e%5E%21), its
  follow-up that gives the placeholder its text (https://gitlab.e.foundation/e/os/android_frameworks_base/-/commit/1587f28ca433329dd279b419428d1aee607a3b38),
  and reports that it reaches Samsung One UI 7 phones and Google Messages texts
  (https://us.community.samsung.com/t5/Galaxy-Watch/How-to-disable-Sensitive-notification-content-hidden/m-p/3223593,
  https://www.androidauthority.com/phone-link-sensitive-notifications-fix-3540158/).
- A proof harness OUTSIDE the repo (`/tmp/lmreview/proof/ReviewProof.java`, reproduced in Appendix A) drives the REAL SmsApi, ChatLog and
  ChatMerge of this branch with the fakes of SmsProtocolTest and ChatsTest. With the code as it is, it prints `PROVEN` for 7 scenarios
  (R1 twice, R2, R3, R4, R8, R9). Those checks would fail today, so they were NOT added to `tools/test.sh` (that would stop CI); each fix
  should move its check into `tools/test/ChatsTest.java`. Compile and run it from the repo with:
  `out=$(mktemp -d); javac -proc:none -encoding UTF-8 -nowarn -implicit:class -sourcepath app/src/main/java:tools/test -d "$out" tools/test/SmsProtocolTest.java tools/test/ChatsTest.java /tmp/lmreview/proof/ReviewProof.java && java -cp "$out" com.tj.linkmeter.ReviewProof`
- NOT verified: anything on a device. Also not verified: what Google Messages puts in the sender's `Person` uri (`tel:` or a contacts
  uri; a page about it could not be read, the fetch service's rate limit), what its notification holds after a conversation was read
  and a new message came, and whether it cancels and re-posts a conversation's notification on a new message.

## Summary

| Id | Sev | In one line | Where |
| :- | :- | :- | :- |
| R1 | High | A one-time-code text left unread on the phone becomes "Sensitive notification content hidden" chats, one more at every Texts visit, all unread; its conversation may be renamed "Messages" | ChatHub.java:265-292, ChatLog.java:186-188, 212-216, 245-253, ChatMerge.java:94-99, 128-135 |
| R2 | Medium | A chat placed by its name is its own unread row in the list (100 conversations) but opens empty, cannot be answered or marked read (every other route uses 300) | SmsApi.java:393-394 vs 443, 555, 637, 724, 762, 951, 985; ChatMerge.java:62-75; TextsTab.java:824 |
| R3 | Medium | A chat read on the phone while LinkMeter slept stays unread on the tablet once another message comes in that conversation | ChatLog.java:268-282, 237-253 |
| R4 | Medium | The phone's Texts side (now with the notification listener) stays awake whenever LinkMeter is in front on the tablet on ANY tab, because of the badge watch | TextsTab.java:552-571, 614; MainActivity.java:293-300; SmsService.java:59-66; SmsApi.java:330; SmsStore.java:890-891 |
| R5 | Low | Idle look race: a request between the look's two locks leaves Texts awake with no look pending | SmsService.java:74-86, 89-108 |
| R6 | Low | Worker gaps: a `null` snapshot marks every chat read; an uncaught throw ends the whole phone app | ChatHub.java:165, 177-201, 211-216, 223-237; CrashNote.java:39-56 |
| R7 | Low | After a sleep the buttons still say "active": an early mark-read can press an old "Mark as read" and lose an unseen chat | ChatHub.java:140-151, 482-503; TextsTab.java:509-512 |
| R8 | Low | Chat ids start again at c1 when the phone's chats file is lost; the tablet hides deleted messages by id | ChatLog.java:120, 492, 526-531; TextsLocal.java:298-300 |
| R9 | Low | The list counts an unread chat as read when a newer text exists, even an unread one | ChatMerge.java:214 |
| R10 | Low | "Mark all as read" still latches "refused" on a v4 phone, which also silences the per-conversation mark-read | TextsTab.java:1752-1765, 272 |
| R11 | Low | A chat can be filed under the wrong person or number (group flag only; first number of a multi-number contact) | ChatHub.java:276, 302-308, 343-349 |
| R12 | Low | The chats file is rewritten whole with fsync at every change; its cap counts copies of texts; no byte cap | ChatLog.java:38-41, 173-176, 445-456, 491, 534-563 |
| R13 | Low | A big answer the tablet stops reading keeps Texts awake until TCP gives up | SmsService.java:59-66; Http.java:83 |
| R14 | Low | Contact names read by Calls during the Texts sleep stay after Texts wakes | SmsStore.java:110-156, 180-205, 251-267 |
| R15 | Low | Any removal of a notification marks its conversation read (snooze, a re-post) | ChatHub.java:219-238 |

---

## High

### R1 (High): a one-time-code text left unread on the phone becomes ghost chats, one more at every visit

**Where.** `ChatHub.read` keeps every line of every MessagingStyle notification of the messaging app (ChatHub.java:265-292):

```java
Parcelable[] arr = x.getParcelableArray(Notification.EXTRA_MESSAGES);
...
CharSequence title = x.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE);
if (title == null) {
    title = x.getCharSequence(Notification.EXTRA_TITLE);
}
...
l.text = str(b.getCharSequence("text"));
l.time = b.getLong("time", 0);
Person who = b.getParcelable("sender_person");
CharSequence whoName = b.getCharSequence("sender");
l.mine = (who == null && whoName == null) || (who != null && self != null && samePerson(who, self));
```

`ChatLog.find` takes a line from someone else for one it already has only at the same time, or within 2 s (ChatLog.java:186-188):
`if (gap == 0 || (l.mine && gap < SmsMerge.SAME_MS) || (!l.mine && gap < 2000 && e.sender.equals(cut(l.sender, 200))))`. Any non-empty
title replaces the conversation's name (ChatLog.java:212-216: `if (!title.isEmpty() && !title.equals(c.title)) { c.title = title;`). A
new line is kept unread (ChatLog.java:253: `e.unread = !l.mine;`). A line the database has no copy of is a chat after 3 minutes, for good
(ChatMerge.java:94-99), and everything but `KIND_SMS` is shown (ChatMerge.java:128-135).

**Evidence (Android).** Android 15 and later give a listener that is not trusted (LinkMeter: no `RECEIVE_SENSITIVE_NOTIFICATIONS`, not a
companion app) a REDACTED copy of a notification that holds a one-time code. In the AOSP change (links in "How it was checked") the copy
has the app's label as its title, and for MessagingStyle a NEW style with ONE message built as
`redactedText, System.currentTimeMillis(), empty` where `empty = new Person.Builder().setName("").build()`; `redactedText` is the string
`redacted_notification_message`, "Sensitive notification content hidden". The same redaction is applied in
`getActiveNotificationsFromListener` (the snapshot at every bind), in `notifyPostedLocked` and in `notifyRemovedLocked`. The actions are
kept, with blank titles. So every delivery carries a NEW timestamp (the moment of delivery), an empty-named sender and the placeholder.

**What the code then does.** `read` sees one line: text "Sensitive notification content hidden", time = now, `mine = false` (`who` is a
Person with an empty name), sender "". `find` does not match it to the copy of the previous visit (minutes or hours apart, not 2 s), so
EVERY snapshot (every visit: the listener is bound again after each 90 s sleep) and every post adds a NEW unread entry. The copy's title
is the app's label ("Messages"); unless the copy still carries the old conversation title in its extras (the AOSP code builds a new
style without one), that label replaces the conversation's name. `SmsStore.hasCopy` never finds the placeholder in the database, so after 3
minutes each entry is `KIND_CHAT`, shown, unread, for good.

**Scenario (reproduced: Appendix A, `redactedCodeGhosts`).** The bank's short code 22395 texts "Your code is 482913". Tj leaves it unread
on the phone and opens the tablet's Texts tab three times that morning. The 22395 conversation then shows the real text (from the
database) and THREE bubbles "Sensitive notification content hidden", all unread; the list says 3 new (`nin=3`); with the app's label as
the title, the conversation's own name in the phone's copy is now "Messages". A code from a sender that never had a normal notification becomes a separate conversation
named "Messages". This happens with every code text left on the phone (banks, logins, deliveries) and grows by one per visit for as
long as the notification stays. The doc's limits (docs/TEXTS_CHATS_R56.md, end of section 3) say Android hides codes from LinkMeter, but
not that they turn into duplicates and ghost unread messages of TEXTS, which LinkMeter otherwise reads correctly from the database.

**Suggested fix.** In `ChatHub.read`, pass over a line that is the system's placeholder: its sender Person has an empty name (and no key
or uri) and its text equals the framework string `redacted_notification_message` (look it up once with
`Resources.getSystem().getIdentifier("redacted_notification_message", "string", "android")`, the English text as a fallback). When that
leaves no lines, still count the conversation as active (for `syncActive`) and keep its buttons, but do not let that notification's title
replace the conversation's name (it is the app's label). Add a ChatsTest check: three deliveries of the redacted copy, minutes apart,
change nothing that is shown.

**Check on the phone.** From another phone, text Tj's phone "Your code is 123456" and leave it unread. Open the tablet's Texts tab, leave
the tab for 2 minutes, open it again, wait 3 minutes: the conversation must show the text once, with no "Sensitive notification content
hidden" bubble.

---

## Medium

### R2 (Medium): a chat placed by its name is a row in the list but opens empty

**Where.** The list places chats among the conversations it lists: SmsApi.java:393-394
`List<Sms.Thread> merged = SmsMerge.threads(backend.threads(limit), outbox.all()); ChatView cv = chatView(merged);` with `limit` = 100
from the tablet (TextsTab.java:824: `l = remote().threads(100);`). Every other route places them among the 300 newest:
`chatView(backend.threads(300))` at SmsApi.java:443 (thread), 555 (chatThread), 637 (search), 724 (delete), 762 (read), 951 (chatSend),
985 (chatReplyIfNewest). For a chat whose notification gave no number, `ChatMerge.keyFor` (ChatMerge.java:62-75) looks for exactly one
conversation with that name IN THE LIST IT IS GIVEN; otherwise the chat is its own conversation, keyed by its `c:` id.

**Scenario (reproduced: `listAndOpenDisagree`).** Mom's text conversation is the 101st newest. A chat comes from Mom whose notification
gives no number (no `tel:` uri, or a contact the phone cannot read). The list (100) does not see Mom's conversation: the chat is its own
row "Mom", unread, at the top. Opening it asks `/sms/thread?key=c:...`, which places chats among the 300 newest, finds Mom's
conversation and files the chat under Mom's number: the opened row has 0 messages and is named "Chat"; Send answers "This chat is no
longer on the phone. Use the Messages app button to answer it."; mark read finds nothing to press (`convsOf` is empty) but answers
done, so the row stays unread on the phone. Until Mom's text conversation is among the 100 newest, that chat can be neither read nor
answered from the tablet. How often this happens depends on how often a notification gives no number (keyFor's name path), which was
not verified; the outcome for that conversation is total.

**Suggested fix.** Place chats the same way in every route: in `threads()` use `chatView(backend.threads(300))` (Mom's conversation then
gets a row keyed by Mom's number, which `ChatMerge.threads` already creates for a key that only chats have, and opening it works), or keep
one placement per stamp for all routes. Add the scenario to ChatsTest.

### R3 (Medium): a chat read on the phone while LinkMeter slept stays unread once another message comes

**Where.** `ChatLog.syncActive` (ChatLog.java:268-282) marks read only conversations that have NO notification:
`if (e.unread && !active.contains(e.conv)) { e.unread = false;`. `take` (ChatLog.java:237-253) adds the new lines and never touches
entries that are not in the notification.

**Scenario (reproduced: `staleUnreadAfterReadOnPhone`).** 9:00 Dana's chat "lunch?" arrives while the tablet's Texts tab is open: kept,
unread. Tj closes LinkMeter on the tablet; 90 s later the phone stops listening. 10:00 Tj reads Dana's chat on the phone (nobody
listens). 11:00 Dana writes "or tomorrow?". 12:00 Tj opens Texts on the tablet: the snapshot finds Dana's notification active again
(with the new message), adds "or tomorrow?" unread, and leaves "lunch?" unread. The tablet says 2 new, Google Messages 1. That is the
everyday way chats are used (read on the phone, then the next message), so the tablet's counts drift up over the day.

**Suggested fix.** In `snapshot()`, for each conversation whose notification is active, mark read its unread entries older than the
oldest line of that notification, when the notification holds fewer than `Notification.MessagingStyle.MAXIMUM_RETAINED_MESSAGES` (25)
lines (at 25 the older ones may only have been dropped by Android). Check first on the phone what the notification holds after a read
and a new message (assumed above: only the unread ones, as the code's own doc assumes).

### R4 (Medium): the phone's Texts side stays awake whenever LinkMeter is in front on the tablet on any tab

**Where.** While the tablet's app is in front on ANOTHER tab, the Texts badge watch asks the phone again and again
(TextsTab.java:552-571, 592-635; line 614: `String now = v2Phone && !since.isEmpty() ? r.stamp(since, POLL_WAIT_S) : r.stamp();`, with
`POLL_WAIT_S = 20`, line 48); `MainActivity.updateWatches` runs it for every tab not on show while the app is resumed
(MainActivity.java:293-300). On the phone, every `/sms/*` request is counted by TextsIdle (SmsService.java:59-66) and calls
`chats.use()` (SmsApi.java:330), which binds the listener; the stamp itself calls `SmsStore.stamp()`, whose first line is
`ensureWatching();` (SmsStore.java:890-891): the observers of the texts and contacts databases and their thread start again.

**What it costs.** While LinkMeter is in front on the tablet (Home, Screen and Run app, Files, Settings...), the phone keeps the
notification listener bound (every notification of every app is delivered to LinkMeter), the texts and contacts observers registered
(each contacts change re-reads the whole contact book, the fault docs/TEXTS_CHATS_R56.md section 1.3 describes), and a waiting stamp
request that looks at its stamp once a second. Texts on the phone sleeps only 90 s after the tablet's app leaves the front or its screen
goes off. Proven: `badgeStampWakesChats` (each badge-watch stamp request asks for the listener).

This contradicts docs/TEXTS_CHATS_R56.md section 3.2 ("It is bound ONLY while the tablet is using Texts") and Tj's words ("when I'm not
using the texts tab, it shouldn't be using the phone or tablet battery in the background. It should properly sleep until I use it").
Round 56 does improve on v0.2.323 here: before it, the observers ran all day once Texts had been used once; now they stop when LinkMeter
leaves the tablet's screen.

**Suggested fix (a choice for Tj: the number on the Texts button is an existing feature).** Either (a) the badge watch marks its requests
(for example `&bg=1`) and the phone neither counts them in TextsIdle, nor calls `chats.use()`, nor starts the observers for them (for
instance a plain look with `wait=0` once a minute, answered by `scanStamp()`); the badge then counts texts, and chats that came while the
listener slept appear when the Texts tab opens. Or (b) keep the live badge and write its true cost in the doc and in the note to Tj
(then this finding is closed with that written reason). Either way, correct section 3.2.

---

## Low

### R5 (Low): the idle look can leave Texts awake with no look pending

**Where.** `idleLook` decides under `IDLE` and clears `idlePending` later, under `SmsService.class` (SmsService.java:89-108); 
`scheduleIdleLook` returns when `idlePending` is true (SmsService.java:78-80). **Scenario.** The look decides "idle" and puts Texts to
sleep, then releases `IDLE`. A quick request (`/sms/state`) begins (awake again), ends and calls `scheduleIdleLook`, which sees
`idlePending == true` and returns. The look then sets `idlePending = false` and, with `next = -1`, posts nothing. Texts (observers,
thread, and the listener after the request's rebind) stays awake until some later `/sms/*` request ends; if that request was the
tablet's last, until the next visit. The window is tiny unless the main thread is descheduled between the two blocks, but the outcome
is exactly what the round set out to stop. **Fix.** One static Runnable `LOOK`; `scheduleIdleLook` does
`removeCallbacks(LOOK); postDelayed(LOOK, IDLE_MS)` with no flag; or `idleLook`, after `idlePending = false`, posts again when
`IDLE.awake()`.

### R6 (Low): two gaps in the listener's worker

(a) A `null` snapshot is read as "nothing on the phone". Android returns `null` from `getActiveNotifications()` when the listener is not
bound or on a `RemoteException` (android-all 14 bytecode: `if (!isBound()) return null;` and `catch (RemoteException) { ... return
null; }`). `snapshot()` then calls `log.syncActive(active)` with an empty set (ChatHub.java:189-201), which marks EVERY unread chat read
for good. Rare (a bound listener and a living system server do not return null), but cheap to close: return before `syncActive` when
`all == null`.

(b) The three tasks on `work` (ChatHub.java:165 `work.execute(() -> snapshot(l));`, 211-216, 223-237) have no try/catch. A
RuntimeException in `log.take`, `syncActive`, `markRead` or `changed()` ends the worker thread uncaught; `CrashNote` passes it to
Android's handler (CrashNote.java:39-56: `old.uncaughtException(t, e);`), which ends the WHOLE phone app, its foreground service and
hotspot control included. Round 55 (R1) added the same catch to the Shizuku readers for this reason. Fix: catch RuntimeException in each
task.

### R7 (Low): after a sleep the buttons still say "active", so an early mark-read can press an old "Mark as read"

**Where.** `ChatHub.sleep` (ChatHub.java:140-151) keeps `buttons` with their `active` flags; while unbound nobody updates them.
`markRead` (ChatHub.java:482-503) presses when `b.active`, without asking whether the listener is bound and has looked yet.
`TextsTab.onShow` (TextsTab.java:509-512) reloads an open conversation BEFORE `loadState()`, and the reload sends `/sms/read` when the
list says unread (TextThread.java:609-613). **Scenario.** A chat's notification was active when the phone stopped listening; Tj reads it
on the phone, and the person writes again (a notification LinkMeter has not seen). Tj turns the tablet on with that conversation open
and still unread in the tablet's list: the reload's `/sms/read` reaches the phone before the listener's first snapshot, the old button
is pressed, Google Messages marks the whole conversation read and removes the notification, and the snapshot finds nothing: the new
chat is never shown on the tablet. Narrow, but it loses a message. **Fix.** `sleep()` sets every `active` to false; `markRead` presses
only when `live != null` and the first snapshot after that bind has run.

### R8 (Low): chat ids start again at c1 when the phone's chats file is lost

**Where.** `private long next = 1;` (ChatLog.java:120); an unreadable file starts again (ChatLog.java:526-531); the tablet hides
deleted messages by id alone (TextsLocal.java:298-300: `return hidden.contains(id);`, up to 3000 ids). **Scenario (reproduced:
`idsComeBackAfterReset`).** Tj deletes chat c3 on the tablet. The phone's `files/chats/log.json` becomes unreadable (or LinkMeter's data
is cleared). A later, NEW chat gets id c3 and is hidden on the tablet. **Fix.** When the file is new or unreadable, start `next` from the
clock in seconds (10 digits; `CHAT_ID` is `c[0-9]{1,12}`).

### R9 (Low): the list counts an unread chat as read when a newer text exists, even an unread one

**Where.** ChatMerge.java:214: `if (m.unread && !m.mine && m.time > t.time - SAME_MS) { // an unread chat older than the conversation's
newest text was read`. **Scenario (reproduced: `olderUnreadChatDropped`).** Dana chats at 9:00 and texts (SMS) at 9:30; Tj has read
neither: the list says 1 new, the phone 2. **Fix.** Apply the rule only when the text conversation is read (`!t.unread`) or its newest
message is mine (an answer means the chat was seen).

### R10 (Low): "Mark all as read" still latches "the phone refuses" on a v4 phone

**Where.** `askPhoneRead` (TextsTab.java:1752-1765) sets `readRefused = true` when `doneKeys` is empty, with no version check;
`tellPhoneRead` returns at once when `readRefused` (TextsTab.java:272). Round 56 removed the latch from `tellPhoneRead` only (line 279).
**Scenario.** Tj selects old conversations that have no notification and taps "Mark all as read": nothing could be pressed, the latch
is set, and for the rest of the visit opening a new unread chat no longer presses its "Mark as read"; Google Messages keeps it unread and
notifying. **Fix.** The same `st == null || st.version < 4` condition as `tellPhoneRead`.

### R11 (Low): a chat can be filed under the wrong person or number

(a) A group is recognized only by `EXTRA_IS_GROUP_CONVERSATION` (ChatHub.java:276). A group notification without it would give the first
sender's number as the conversation's key (ChatHub.java:302-308), merge the group into that person's conversation, and a reply typed
there would go through the GROUP's reply button (`chatReplyIfNewest` answers through the newest chat's own conversation). Defensive fix:
a note with two or more different senders is a group.

(b) For a contacts uri, `numberOf` takes the contact's first number sorted by `IS_SUPER_PRIMARY DESC` only (ChatHub.java:343-349). For a
contact with several numbers and no default, that is any of them (a landline, say): the chat lands in a conversation keyed by that
number, and when the reply button is gone (the buttons live in memory only: a phone restart loses them) the answer goes as a TEXT to that
number. Fix: prefer the number that has a text conversation, else `TYPE_MOBILE`; when unsure, leave `addrKey` empty.

### R12 (Low): the chats file is rewritten whole, with fsync, at every change

**Where.** Every change saves the whole log (ChatLog.java:173-176, 534-563: `out.getFD().sync()`); the caps are by count only
(ChatLog.java:38-41: 3000 messages of up to 20,000 characters, written as raw UTF-8, so the worst case is tens of MB, which `load()`
reads whole into memory at ChatLog.java:491, where an OutOfMemoryError is not caught); `trim` (ChatLog.java:445-456) counts the
`KIND_SMS` entries (copies of texts the database already has) against the 3000, so with Tj's mix of texts and chats, chats are dropped
long before 180 days. Typical sizes are a few hundred KB, so this is about the "as light as possible" goal, not a crash today. **Fix.**
Keep `KIND_SMS` entries as a small signature without text (they are only needed so that `find` does not take them again), or drop them
after a day; cap the file by bytes; save at most once every few seconds from the worker.

### R13 (Low): a big answer the tablet stops reading keeps Texts awake

**Where.** `SmsService.serve` counts a request until `SmsHttp.serve` returns (SmsService.java:59-66); `Http.read` sets a timeout for
READS only (Http.java:83: `s.setSoTimeout(READ_MS);`); writes have no deadline. If the tablet vanishes in the middle of a big answer (a
picture through `/sms/part`, up to 24 MB), the write waits until TCP gives up (often 15 minutes), and TextsIdle stays awake (listener,
observers) that long. Older than this round for the server thread itself; new is that it now also holds Texts awake. **Fix.** A deadline
on `/sms/*` writes, or count a `/sms/part` answer in TextsIdle only for its first seconds.

### R14 (Low): contact names read by Calls during the Texts sleep stay after Texts wakes

**Where.** `stopWatching` drops the contact book (SmsStore.java:200-204); Calls' `nameFor` reads it again with no observer
(SmsStore.java:251-267); `ensureWatching` registers the contacts observer again but keeps that book (SmsStore.java:110-156). A contact
added while Texts slept then shows as a number in Texts until the next contacts change. **Fix.** In `ensureWatching`, when it registers,
set `book = null`. (Checked and fine: Calls never starts the observers itself: `nameFor`, `contacts` and `saveContact` do not call
`ensureWatching`.)

### R15 (Low, check on the phone): any removal of a notification marks its conversation read

**Where.** `ChatHub.removed` (ChatHub.java:219-238) marks the conversation read for every removal, also a notification snoozed on the
phone (`REASON_SNOOZED`), and a conversation notification that Google Messages cancels and posts again (if it does so; not verified).
Messages still unread in Google Messages then count as read on the tablet. **Fix.** Override
`onNotificationRemoved(StatusBarNotification, RankingMap, int reason)`, pass over `REASON_SNOOZED`, and give a removal a few seconds'
grace that a new post of the same conversation cancels.

---

## The brief's questions, answered

**Battery and sleep (does anything of Texts run when the Texts tab is not in use?).**
- Tablet: round 56 adds no background work (the banner, the menu items and the Messages app button act only when pressed; `AppStream.open`
  only when tapped). Texts work outside the tab: the older badge watch while LinkMeter is in front (R4), and the floating phone's texting
  card while it is up (MiniTexts: only while the card is up, which is use).
- Phone: the idle sleep works as designed. 90 s after the last `/sms/*` request the observers and their thread stop
  (`SmsService.sleep` -> `SmsStore.stopWatching`), the listener is let go (`ChatHub.sleep` -> `requestUnbind`; per AOSP's ManagedServices, not re-read here, that
  keeps the component "snoozed" until `requestRebind`, so the system's own rebinds skip it; the snooze is not kept across a restart,
  which is why the boot-time bind happens), and ChatHub's worker thread ends 20 s
  later. After a phone restart Android binds the listener once; `onListenerConnected` finds no hub (or Texts asleep) and lets go at once
  (one bind at boot, in a process that starts at boot anyway). After the Shizuku grant Android binds it at once; `connected()` lets go
  unless the tablet is using Texts. Calls' use of the shared store does not restart the observers. Exceptions: R4 (the badge watch), R5
  (a race), R13 (a blocked write).
- Threads: every listener callback and the idle look run on the main thread (verified in the framework), so `connected()` and the sleep
  never interleave; a late `onListenerConnected` after the sleep sees `textsAwake()` false and lets go. No file is written on the main
  thread: ChatLog is written by the worker and by request threads.

**Two requests at once, a request during the sleep, a slow snapshot.** `TextsIdle.begin` and the look share one lock, so a request that
starts during the sleep waits for it and then wakes Texts again (its `use()` rebinds; `sleep()` reset `rebindAt`). Two identical sends
are answered once (`recentSends`, also for chat replies). A snapshot that runs after the sleep gets a SecurityException from the system
(the listener is no longer registered), which is caught. A slow snapshot only delays the chats: the list fetched before it is replaced
when the snapshot's `changed()` answers the waiting stamp request. Left: R5, R7.

**Android 16 facts.** `requestRebind`/`requestUnbind`, the MessagingStyle keys, the semantic action numbers (reply 1, mark as read 2),
`RemoteInput.addResultsToIntent` plus `setResultsSource`, and `PendingIntent.send` of the messaging app's (broadcast) actions are used
correctly. The one-time-code redaction is not handled (R1). Android keeps at most 25 messages in a MessagingStyle notification, so after
a long sleep only the newest 25 of one conversation can be recovered: worth adding to the doc's limits for Tj.

**Merging and de-duplication.** One person is one conversation when the notification gives a number; a text the database has is shown
once (classification plus `copyOf`). Exceptions: R1 (redacted codes), R2 (name path), R11 (wrong person or number); unread counts:
R3, R9, R15. Replies go to the right conversation through the newest chat's own reply button, except R11.

**Privacy, caps, crash paths.** No message text is logged by the new code (no `Log`/LinkLog calls in ChatHub, ChatLog, ChatListener,
ChatMerge, TextsIdle); the chats file is app-private and `android:allowBackup="false"`; a notification that cannot be parsed is passed
over (`read` catches RuntimeException); a cut-off file starts again (R8 for its ids); the file is written atomically (temp file, fsync,
rename). Left: R6 (b), R12.

**Version mixes.**
- New phone (protocol 4) with a v0.2.323 tablet: chats appear in the list and open (the phone answers `c:` keys and `c12` ids on the old
  routes), answering a chat-only conversation works (the old tablet sends the `c:` address as given), delete, search and read work.
  Cosmetic: the old tablet's subtitle of a chat-only conversation shows the raw id `c:<16 hex digits>` (its `subtitle()` ends in
  `PhoneNumbers.pretty`), and in a group chat it shows no names on the bubbles (its `group` looks only at the addresses).
- v0.2.323 phone with the new tablet: no chats and no banner (`ch` is missing, read as `CHATS_UNKNOWN`), the Messages app button works
  (it uses only the older `/screen` routes), mark-read latches as before. The stamp is opaque to both sides.

## Verdict

NOT READY to release as it is. R1 (High) will show up with the first one-time-code text Tj leaves unread on the phone, and it grows with
every visit; R2, R3 and R4 (Medium) break the "fully functional, misses nothing, sleeps when not used" promises in narrower or
design-level ways. All four have small, local fixes (R4 may instead be accepted by Tj with the cost written down). The design itself
(texts from the database, chats from the notifications, the listener bound only while Texts is used, the phone's observers asleep
otherwise, the real Messages app one button away) is sound and is the right answer to Tj's question. After the fixes: type-check,
`tools/test.sh` with the Appendix A checks moved into ChatsTest, and each point above read again against its fix, then the release.

---

## Appendix A: the proof harness (`/tmp/lmreview/proof/ReviewProof.java`)

Output with the code as it is (777981a):

```
PROVEN:     R2 the list shows an unread 'Mom' chat row (key c:...), but opening it gives 0 messages named 'Chat', and a reply fails: This chat is no longer on the phone. Use the Messages app button to answer it.
PROVEN:     R1 one code text on the phone, three Texts visits: the conversation shows 3 'Sensitive notification content hidden' bubbles (3 unread) beside the real text; list newIn=3
PROVEN:     R1 and the conversation's own name became the app's label: 'Messages'
PROVEN:     R3 Google Messages shows 1 unread in Dana's chat, LinkMeter keeps 2 unread
PROVEN:     R4 three badge-watch stamp requests asked for the notification reader 3 times
PROVEN:     R8 an old chat had id c1; after the reset a NEW chat gets the same id c1 (the tablet hides by id: TextsLocal.isHidden)
PROVEN:     R9 an unread chat 30 min before an unread text: the list says 1 new (the phone has 2 unread)
7 scenarios proven
```

The harness, word for word (it needs nothing but the repo: the fakes come from tools/test/SmsProtocolTest.java and tools/test/ChatsTest.java):

```java
package com.tj.linkmeter;

import java.io.File;
import java.nio.file.Files;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Reviewer's proof harness for docs/PRERELEASE_REVIEW_v0.2.324.md (not part of the app or of tools/test.sh). Each block drives the REAL
 * SmsApi / ChatLog / ChatMerge of the branch with the fakes of SmsProtocolTest and ChatsTest, and prints PROVEN when the finding's
 * scenario happens with the code as it is.
 */
public final class ReviewProof {
    static int proven;

    static void show(boolean happened, String what) {
        System.out.println((happened ? "PROVEN:     " : "NOT SEEN:   ") + what);
        if (happened) {
            proven++;
        }
    }

    static ChatLog.Line line(String sender, String text, long time, boolean mine) {
        return ChatsTest.line(sender, text, time, mine);
    }

    public static void main(String[] args) throws Exception {
        listAndOpenDisagree();
        redactedCodeGhosts();
        staleUnreadAfterReadOnPhone();
        badgeStampWakesChats();
        idsComeBackAfterReset();
        olderUnreadChatDropped();
        System.out.println(proven + " scenarios proven");
    }

    /** R2: a chat placed by NAME is its own conversation in the list (limit 100) but merged when opened (300 threads): it opens empty. */
    static void listAndOpenDisagree() throws Exception {
        SmsProtocolTest.Fake fake = new SmsProtocolTest.Fake();
        SmsProtocolTest.Clock pclock = new SmsProtocolTest.Clock();
        ChatsTest.Clock clock = new ChatsTest.Clock();
        pclock.now = clock.now;
        ChatsTest.FakeChats chats = new ChatsTest.FakeChats(clock);
        File dir = Files.createTempDirectory("proof1").toFile();
        SmsApi api = new SmsApi(fake, chats, new SmsOutbox(new File(dir, "o"), pclock), new SmsStaging(new File(dir, "s"), pclock), pclock);
        long t0 = ChatsTest.T0;
        for (int i = 0; i < 100; i++) { // 100 conversations newer than Mom's
            String num = "555100" + String.format("%04d", i);
            Sms.Msg m = ChatsTest.msg("s" + (i + 10), num, "text " + i, t0 - 60_000L * (i + 1), false);
            m.address = "+1" + num;
            fake.db.add(m);
        }
        Sms.Msg mom = ChatsTest.msg("s5", "5552220000", "old text from mom", t0 - 30L * 24 * 3600_000, false);
        mom.address = "+15552220000";
        fake.db.add(mom);
        fake.names.put("5552220000", "Mom");
        String momChat = ChatLog.convId("com.google.android.apps.messaging", "s:mom");
        // the notification named the conversation "Mom" but its person gave no number (no tel: uri, or READ_CONTACTS missing)
        chats.log.take(ChatsTest.note(momChat, "Mom", "", "", line("Mom", "call me when you can", t0 - 600_000, false)));
        clock.now = t0;

        List<Map<String, Object>> list = Json.objects(ChatsTest.json(ChatsTest.call(api, "/sms/threads", "limit=100", null)), "threads");
        boolean ownRow = false;
        for (Map<String, Object> t : list) {
            ownRow |= Json.str(t, "key", "").equals(momChat) && Json.str(t, "name", "").equals("Mom") && Json.bool(t, "unread", false);
        }
        Map<String, Object> opened = ChatsTest.json(ChatsTest.call(api, "/sms/thread", "key=" + momChat + "&limit=100", null));
        int shown = Json.objects(opened, "msgs").size();
        String name = Json.str(opened, "name", "");
        Map<String, Object> sent = ChatsTest.json(ChatsTest.call(api, "/sms/send", "",
                "{\"to\":[\"" + momChat + "\"],\"text\":\"ok\",\"cid\":\"p1\"}"));
        show(ownRow && shown == 0 && name.equals("Chat") && !Json.bool(sent, "ok", true),
                "R2 the list shows an unread 'Mom' chat row (key c:...), but opening it gives " + shown + " messages named '" + name
                        + "', and a reply fails: " + Json.str(sent, "error", ""));
    }

    /**
     * R1: Android 15+ gives an untrusted listener a redacted copy of a notification with a one-time code: ONE MessagingStyle message, text
     * "Sensitive notification content hidden", sender a Person with an empty name, time System.currentTimeMillis() at each delivery, title
     * the app's label. Each delivery (every snapshot of a visit, every update) becomes a new unread "chat".
     */
    static void redactedCodeGhosts() throws Exception {
        SmsProtocolTest.Fake fake = new SmsProtocolTest.Fake();
        SmsProtocolTest.Clock pclock = new SmsProtocolTest.Clock();
        ChatsTest.Clock clock = new ChatsTest.Clock();
        pclock.now = clock.now;
        ChatsTest.FakeChats chats = new ChatsTest.FakeChats(clock);
        File dir = Files.createTempDirectory("proof2").toFile();
        SmsApi api = new SmsApi(fake, chats, new SmsOutbox(new File(dir, "o"), pclock), new SmsStaging(new File(dir, "s"), pclock), pclock);
        long t0 = ChatsTest.T0;
        Sms.Msg code = ChatsTest.msg("s1", "22395", "Your code is 482913", t0 - 120_000, false);
        code.address = "22395";
        code.unread = true;
        fake.db.add(code); // the real text, which LinkMeter reads from the database anyway
        String bank = ChatLog.convId("com.google.android.apps.messaging", "s:22395");
        // an earlier, unredacted notification of the same conversation gave its number
        chats.log.take(ChatsTest.note(bank, "22395", "22395", "22395", line("22395", "Welcome to your bank", t0 - 3_600_000, false)));
        for (ChatLog.Entry e : chats.log.all()) {
            chats.inDb.put(e.n, true); // pretend the database has that one
        }
        // three Texts visits while the code's notification is still on the phone (snapshot = getActiveNotifications, redacted each time)
        long[] visits = {t0, t0 + 300_000, t0 + 1_800_000};
        for (long v : visits) {
            clock.now = v;
            pclock.now = v;
            chats.log.take(ChatsTest.note(bank, "Messages", "", "", line("", "Sensitive notification content hidden", v, false)));
        }
        clock.now = t0 + 2_400_000; // 40 minutes on: every ghost is older than DECIDE_MS
        pclock.now = clock.now;
        List<Map<String, Object>> msgs = Json.objects(ChatsTest.json(ChatsTest.call(api, "/sms/thread", "key=22395&limit=100", null)), "msgs");
        int ghosts = 0;
        int unreadGhosts = 0;
        for (Map<String, Object> m : msgs) {
            if (Json.str(m, "body", "").equals("Sensitive notification content hidden")) {
                ghosts++;
                unreadGhosts += Json.bool(m, "unread", false) ? 1 : 0;
            }
        }
        List<Map<String, Object>> list = Json.objects(ChatsTest.json(ChatsTest.call(api, "/sms/threads", "limit=100", null)), "threads");
        long newIn = -9;
        for (Map<String, Object> t : list) {
            if (Json.str(t, "key", "").equals("22395")) {
                newIn = Json.num(t, "nin", -9);
            }
        }
        show(ghosts == 3 && unreadGhosts == 3, "R1 one code text on the phone, three Texts visits: the conversation shows " + ghosts
                + " 'Sensitive notification content hidden' bubbles (" + unreadGhosts + " unread) beside the real text; list newIn=" + newIn);
        show(chats.log.conv(bank).title.equals("Messages"), "R1 and the conversation's own name became the app's label: '"
                + chats.log.conv(bank).title + "'");
    }

    /**
     * R3: a chat seen at visit 1 (unread) is read on the phone while LinkMeter does not listen; then a new message comes in the same
     * conversation. At visit 2 the notification is active again (with only the new message), so the old one stays unread here forever.
     */
    static void staleUnreadAfterReadOnPhone() {
        ChatsTest.Clock clock = new ChatsTest.Clock();
        ChatLog log = new ChatLog(null, clock);
        long t0 = ChatsTest.T0;
        String dana = ChatLog.convId("com.google.android.apps.messaging", "s:dana");
        log.take(ChatsTest.note(dana, "Dana", "5551234567", "+15551234567", line("Dana", "lunch?", t0, false))); // visit 1 at 9:00
        log.syncActive(Collections.singletonList(dana));
        // 10:00 read on the phone (nobody listens); 11:00 a new message; 12:00 visit 2: the notification holds only the new message
        clock.now = t0 + 3 * 3600_000L;
        log.take(ChatsTest.note(dana, "Dana", "5551234567", "+15551234567", line("Dana", "or tomorrow?", t0 + 2 * 3600_000L, false)));
        log.syncActive(Collections.singletonList(dana));
        int unread = 0;
        for (ChatLog.Entry e : log.all()) {
            unread += e.unread ? 1 : 0;
        }
        show(unread == 2, "R3 Google Messages shows 1 unread in Dana's chat, LinkMeter keeps " + unread + " unread");
    }

    /** R4: the tablet's badge watch (another tab in front) only asks /sms/stamp; every such request asks for the chats' reader. */
    static void badgeStampWakesChats() throws Exception {
        SmsProtocolTest.Fake fake = new SmsProtocolTest.Fake();
        SmsProtocolTest.Clock pclock = new SmsProtocolTest.Clock();
        ChatsTest.Clock clock = new ChatsTest.Clock();
        ChatsTest.FakeChats chats = new ChatsTest.FakeChats(clock);
        File dir = Files.createTempDirectory("proof4").toFile();
        SmsApi api = new SmsApi(fake, chats, new SmsOutbox(new File(dir, "o"), pclock), new SmsStaging(new File(dir, "s"), pclock), pclock);
        String s0 = Json.str(ChatsTest.json(ChatsTest.call(api, "/sms/stamp", "", null)), "stamp", "");
        int before = chats.uses;
        for (int i = 0; i < 3; i++) {
            ChatsTest.call(api, "/sms/stamp", "since=" + s0 + "&wait=0", null); // what watchLoop sends (with wait=20 on a real phone)
        }
        show(chats.uses - before == 3, "R4 three badge-watch stamp requests asked for the notification reader " + (chats.uses - before) + " times");
    }

    /** R8: chat ids are "c" + a counter kept only in log.json: when that file is lost or unreadable, the counter starts again at 1. */
    static void idsComeBackAfterReset() throws Exception {
        ChatsTest.Clock clock = new ChatsTest.Clock();
        File f = new File(Files.createTempDirectory("proof9").toFile(), "log.json");
        ChatLog a = new ChatLog(f, clock);
        String conv = ChatLog.convId("com.google.android.apps.messaging", "s:x");
        a.take(ChatsTest.note(conv, "Sam", "", "", line("Sam", "first", ChatsTest.T0 - 1000, false)));
        String oldId = a.all().get(0).id();
        Files.write(f.toPath(), "{\"next\":".getBytes("UTF-8")); // cut off (or the app's data cleared)
        ChatLog b = new ChatLog(f, clock);
        b.take(ChatsTest.note(conv, "Sam", "", "", line("Sam", "a NEW message", ChatsTest.T0, false)));
        String newId = b.all().get(0).id();
        show(oldId.equals(newId), "R8 an old chat had id " + oldId + "; after the reset a NEW chat gets the same id " + newId
                + " (the tablet hides by id: TextsLocal.isHidden)");
    }

    /** R9: the list counts an unread chat as read when the person's newest TEXT is 10+ minutes newer, even when that text is unread too. */
    static void olderUnreadChatDropped() {
        long t0 = ChatsTest.T0;
        Sms.Thread t = new Sms.Thread();
        t.key = "5551234567";
        t.name = "Dana";
        t.addresses.add("+15551234567");
        t.time = t0;
        t.unread = true;
        t.newIn = 1;
        t.providerId = 1;
        Sms.Msg chat = ChatsTest.msg("c5", "5551234567", "chat at 9:00", t0 - 30 * 60_000L, false);
        chat.unread = true;
        Map<String, List<Sms.Msg>> by = new java.util.HashMap<>();
        by.put("5551234567", Collections.singletonList(chat));
        List<Sms.Thread> out = ChatMerge.threads(Collections.singletonList(t), by, new java.util.HashMap<String, String>(),
                new java.util.HashMap<String, String>());
        show(out.get(0).newIn == 1, "R9 an unread chat 30 min before an unread text: the list says " + out.get(0).newIn
                + " new (the phone has 2 unread)");
    }
}
```

---

## What was done about each finding (the writing session, 2026-12-20; every finding was read again in the code before its fix)

- **R1 (High), FIXED.** `ChatHub.isPlaceholder`: a line from a person with no name, key or uri whose words are Android's
  `redacted_notification_message` (looked up once in the system's resources, the English words as a fallback) is passed over; a notification
  left with no lines is `Note.redacted`: it still counts as active (so the conversation is not marked read) but `ChatLog.take` makes no
  conversation for it and never takes its title or group flag. ChatsTest `review()`: three hidden copies minutes apart change nothing.
  (The reviewer's harness still prints PROVEN for R1 because it feeds the placeholder line straight into ChatLog, past ChatHub's filter.)
- **R2 (Medium), FIXED.** `SmsApi.threads` places chats among the 300 newest conversations, as every other route does. ChatsTest: Mom's
  conversation beyond the 100 newest; her chat is filed under her number in the list and opens with her text and the chat. Harness: NOT SEEN.
- **R3 (Medium), FIXED (as suggested; to be confirmed on the phone).** `ChatHub.snapshot` -> `ChatLog.readBefore`: for a notification with
  fewer than 25 lines, unread entries older than its oldest line were read on the phone. ChatsTest checks `readBefore`. (The harness drives
  ChatLog directly, without the snapshot, so it still prints PROVEN.)
- **R4 (Medium), FIXED (choice a).** The tablet's badge watch, with a phone of protocol 4, asks once a minute as a background look
  (`bg=1`: `RemoteSms.quietStamp`, `threads(100, true)`, `state(true)`), and the phone answers it without counting it in TextsIdle, without
  `chats.use()`, without a wait (`SmsApi.waitSeconds`), and without starting the observers (`SmsStore.QUIET`, `SmsService.serve`). The number
  on the Texts button may then come up to a minute late; chats that came while the reader slept are counted when the Texts tab opens. An
  older phone is asked as before. ChatsTest: background looks do not wake the reader, a Texts tab look does. (Harness: it sends the old
  request without `bg=1`, so it still prints PROVEN; that is the old tablet's path.)
- **R5, FIXED.** One `LOOK` Runnable; every request's end does removeCallbacks + postDelayed; no flag.
- **R6, FIXED.** A null snapshot returns before `syncActive`; every task on ChatHub's worker catches RuntimeException.
- **R7, FIXED.** `sleep()` clears every `active`; `markRead` presses only while bound and after this bind's first look (`looked`).
- **R8, FIXED.** A new or lost file numbers from `seed()` (1000 numbers per second since 2023-11-14, 11 digits). The harness still prints
  PROVEN because its clock does not move between the two files; with any real time between them the numbers differ (ChatsTest checks it).
- **R9, FIXED.** An unread chat older than the newest text counts when the texts are unread too (`textsUnread`). Harness: NOT SEEN.
- **R10, FIXED.** `askPhoneRead` latches only on a phone older than protocol 4.
- **R11, FIXED.** Two or more different senders make a group; `numberOf` takes the default number, else the one mobile number, else the only
  number, else none.
- **R12, FIXED.** A copy of a text (KIND_SMS) older than a day becomes a tombstone (`gone`, now up to 3000); the words of all kept messages
  are capped at 1.5 M characters. Writes stay whole-file (only while Texts is used; a few hundred KB).
- **R13, FIXED.** `/sms/part` is not counted in TextsIdle.
- **R14, FIXED.** `ensureWatching` drops the contact book when it registers.
- **R15, FIXED.** `onNotificationRemoved(sbn, rankingMap, reason)`: a snooze is not a read, and a removal counts as read only if the
  conversation is not posted again within 3 s.
- The 25-message limit of a notification is now in docs/TEXTS_CHATS_R56.md's list of limits.
