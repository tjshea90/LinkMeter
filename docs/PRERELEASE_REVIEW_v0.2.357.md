# Pre-release review: round 71 (the chats' listener stays bound)

One fresh-context reviewer, given the diff since v0.2.355 and the user's words. 0 High, 1 Medium, 6 Low.

| # | Finding | Done |
|---|---|---|
| M1 | Text or chat was decided only at the tablet's next visit: a text deleted on the phone meanwhile would show as a chat; a long backlog would be decided on a request thread | Fixed: `ChatHub.settle` decides as the notification arrives, and once more 3 minutes later. `ChatCatchPreviewTest.aTextDeletedBeforeTheTabletLooksIsNotShownAsAChat` fails without it |
| L1 | Just after a restart of the phone, notifications not yet put back would mark kept messages read | Fixed: no `syncActive` in the first 5 minutes after boot |
| L2 | A dropped binding was not asked for again until a visit | Fixed: `disconnected` calls `use()` |
| L3 | After the user stops the phone's service, a restart or update binds the listener again | Left: the consent is the Texts switch, which is still on; what it keeps stays on the phone |
| L4 | The whole log read and written for every message | Fixed: let go 30 s after the last one, not at once |
| L5 | Android now hands every notification to LinkMeter's process | Accepted, told to the user with the release |
| L6 | Two comments out of date | Fixed |
