Round 71 (user: texts from 3 people on the phone, none on the tablet). Branch claude/exciting-mayer-kzkx2j.
Cause found in code: ChatListener is bound only while the tablet's Texts tab is in use, so a chat read on the phone before that is never kept.
Next: keep the listener bound while Texts is switched on (rest() vs release() in ChatHub), Robolectric test ChatCatchPreviewTest, Probe line, docs, one reviewer, release.
