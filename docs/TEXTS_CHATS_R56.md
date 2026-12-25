# Round 56: a Texts tab that misses nothing and sleeps when it is not open

Tj's words (2026-12-20): "The text feature still isn't getting all new incoming texts. This is possibly due to my phone receiving texts
while the linkmeter app is off on the tablet, or maybe when linkmeter is sleeping on the phone. I want the app to show all new unread text
messages from my phone to the tablet app. Consider if it would work better to share the google messages app itself ... or maybe a light
text app which mimics google messages and syncs to the real google messages on the phone. ... as lightweight and easy on the phone and
tablet batteries as possible, and when I'm not using the texts tab, it shouldn't be using the phone or tablet battery in the background.
It should properly sleep until I use it." Then a separate focused audit of the new code, then build and release.

## 1. Why texts are still missed (read in the code, not seen on a device)

1. **The sleep theory does not explain it for ordinary texts (SMS/MMS).** The tablet never keeps its own stream of texts: every time the
   Texts tab opens, it asks the phone for its state, then the stamp, then the list (`TextsTab.applyState` -> `startPolling` -> `onNews(first)`
   -> `loadThreads`), and the phone reads Android's own messages database at that moment (`SmsStore.rawThreads`). A text that came while
   the tablet app was off or the phone app was asleep is in that database (Google Messages writes every SMS/MMS there as the default
   messaging app), so it shows the next time the tab opens. Round 51 fixed the one real case where a fetch failure left the list old.
2. **Chat (RCS) messages are never in that database.** Google Messages keeps "chat features" messages in its own private database. Google's
   own documentation of RCS archival (https://developer.android.com/work/dpc/rcs-messages-archival) shows the one exception: on a FULLY
   MANAGED (company) phone an admin can make Google Messages write RCS to the Telephony provider. On a personal phone nothing does. So
   every text from a contact who uses Google Messages or an iPhone with RCS, which is most contacts on Verizon/Total Wireless today, is
   invisible to LinkMeter, whether the apps were awake or not. This matches "still isn't getting ALL new texts": some arrive (SMS), some
   never do (chats). This is the main cause.
3. **A battery fault found on the way (phone):** once the tablet had used Texts once, the phone kept its observers of the texts and the
   contacts databases and their thread for as long as the service lived (`SmsService.sleep()` exists but nothing ever calls it). On a
   Samsung the contacts database changes all the time (sync, "last contacted"), and each change re-read the whole contact book 4 s later
   (`SmsStore.scheduleBookRefresh`), all day, with the Texts tab closed.

## 2. What Android 16 allows (the designs Tj named, compared)

| Design | Sees chats (RCS)? | Misses texts that came while asleep? | Two-way (reply, mark read)? | Battery when the tab is closed |
|---|---|---|---|---|
| Read Android's messages database (what LinkMeter did) | No, never | No, for SMS/MMS | Send SMS: yes. Mark read/delete: no (only the default messaging app may write it) | None once fixed (see 3) |
| Become the phone's default messaging app | No: RCS is Google's, and LinkMeter would replace Google Messages | No | Yes for SMS | Not acceptable: breaks Google Messages |
| Read Google Messages' notifications (Notification access) | Yes, every message that notifies, with sender, text and time | Not while it is still unread: a waiting notification is read when the tab opens | Reply and "Mark as read" through the notification's own buttons, as Android Auto and watches do | None if it is switched off between uses (requestUnbind / requestRebind) |
| Show the real Google Messages (Run app) | Yes, everything | No | Yes, everything | Video streaming only while it is open; nothing when closed |
| A "light Google Messages" app syncing with the real one | Not possible: Google gives no API to its database or its RCS service (closed; RCS is tied to Google's servers) | | | |

## 3. The design built (round 56)

A hybrid that uses what Android allows, and nothing runs while the Texts tab is closed:

1. **SMS/MMS from the database, as before** (complete history, read at the moment the tab asks).
2. **Chats (RCS) from Google Messages' notifications** (`ChatListener`, a NotificationListenerService on the PHONE):
   - It is bound ONLY while the tablet is using Texts. The first /sms/* request of a visit asks Android to bind it
     (`NotificationListenerService.requestRebind`); 90 s after the tablet's last Texts request it unbinds itself (`requestUnbind`). After a
     phone restart Android binds it once; it sees Texts is not in use and unbinds at once. Unbound, Android does not call it at all.
   - When it is bound it reads the notifications that are still waiting (`getActiveNotifications`): every unread chat is still there as a
     MessagingStyle notification with its messages, so chats that arrived while both apps slept are caught the moment the tab opens.
     While bound, new ones arrive as they post.
   - It keeps what it saw in a small file on the phone (`ChatLog`, private to the app, capped), so a chat stays readable on the tablet
     after it was read on the phone.
   - It matches a chat to the person's SMS conversation (by the number in the notification's person, the contact behind it, or the
     conversation's name/number), so one person is one conversation, as in Google Messages. A message that is also in the SMS database
     (Google Messages notifies SMS too) is shown once. Group chats it cannot match stay their own conversation.
   - Reply: through the notification's reply button (`RemoteInput`), as a chat. Opening an unread conversation on the tablet presses the
     notification's "Mark as read", so Google Messages marks it read too (this also works for SMS conversations, which LinkMeter could not
     mark read before).
3. **"Messages app" button in the Texts tab**: opens the real Google Messages from the phone on the tablet (the Run app path) for
   anything the light view cannot do (pictures in chats, reactions in chats, a chat whose notification is gone, settings).
4. **Phone sleeps after Texts**: 90 s after the last Texts request the observers of the messages and contacts and their thread stop
   (`TextsIdle` + `SmsService.idleCheck`), with the notification listener. The tablet already did no Texts work outside the tab (and the
   small badge watch while LinkMeter is on screen).

The number on the Texts button while another LinkMeter tab is in front: the tablet asks the phone once a minute as a background look
(`bg=1`), which wakes nothing of Texts on the phone (review R4); the Texts tab itself asks live while it is open.

What the notification way cannot do (said plainly): Android keeps at most 25 messages in one notification, so after a long time away only
the newest 25 unread of one conversation can be caught; a chat that was read or swiped away on the phone BEFORE the tablet's Texts tab opened
is not seen (it is no longer new or unread; the Messages app button shows it); pictures inside chats are not readable (Google Messages
gives the picture only to the system); Android 15+ hides one-time codes in notifications from apps like LinkMeter; a reply to a chat
works while Google Messages keeps its reply button usable (after that, the reply goes as an SMS to the same number if one is known).

## 4. Status (keep true)
- [x] phone: TextsIdle + idle sleep of observers (`SmsService.serve` begin/end, `idleLook`)
- [x] phone: ChatListener, ChatHub, ChatLog, ChatMerge (pure, tested), SmsApi v4 (state chats, merged threads/thread, chat reply, mark read, search, delete)
- [x] phone: grant notification access through Shizuku (SmsAccess)
- [x] tablet: chats banner + Allow button + menu item, Messages app button (`AppStream.open`), chat-only subtitle "Chat (RCS)", group names in a chat, mark read not latched on v4 (no per-bubble chat label: left out to keep the bubbles as they are)
- [x] tests in tools/test.sh (`ChatsTest`, about 115 checks; SmsV2Test now expects protocol 4)
- [x] type-check with javac (whole app, exit 0)
- [x] separate review: docs/PRERELEASE_REVIEW_v0.2.324.md (1 High, 3 Medium, 11 Low; all fixed, see its last section)
- [x] second fresh re-check of the fixes (same file, N1-N6)
- [ ] release (the closing plain checkpoint; expected v0.2.324)

## 5. Checks for Tj (on the devices; never send a text from someone else's account to test)

1. Install the new release on BOTH the phone and the tablet.
2. Tablet, Texts tab: if an amber line says chats are not shown yet, tap Allow (it uses Shizuku on the phone). If it cannot, on the phone:
   Settings > Notifications > Device and app notifications > LinkMeter > on. The amber line then goes.
3. Ask someone who uses Google Messages or an iPhone to send you a message (a chat), and leave it unread on the phone. Open Texts on the
   tablet: the message shows in that person's conversation within a few seconds, and the list says it is new.
4. Close LinkMeter on the tablet (or switch the tablet's screen off), get another chat on the phone, wait a few minutes, open Texts again:
   it is there too. That is the "while asleep" case.
5. Open that conversation on the tablet: on the phone, Google Messages' notification for it goes away (marked read there too).
6. Answer from the tablet: the person gets it as a chat (blue/RCS bubble in Google Messages on the phone).
7. Tap the speech-bubble button at the top of the Texts list: the real Google Messages opens on the tablet (Run app).
8. A one-time code text left unread on the phone shows once in the tablet's list, with no "Sensitive notification content hidden" bubble.
9. Battery: leave the tablet on another tab, or close it, for an hour; Settings > Battery on the phone should show no extra LinkMeter use.

## Round 71 (2026-12-25): the listener stays bound

"Texts from 3 people on my phone, none on the tablet." The design above bound the listener only while the tablet used Texts, so a chat
opened on the phone first was lost (section 3 said so as a limit; in real use it is the normal case). Now it is bound while the phone's
"Let the tablet use my texts" switch is on. Sections 3 (points 2 and 4) and the "cannot" paragraph are out of date on this one point.
Still not seen: chats that came before the listener was bound and were opened before it, and anything that makes no notification
(a muted conversation, a chat open on the phone's screen while it arrives).
