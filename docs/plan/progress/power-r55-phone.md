# power-r55-phone (phone side power/speed review, round 55) - notes

## Done (audit, read in code)
- Resting phone: SenderService accept thread (blocking accept, pool 0 core/20 s keep-alive), BtServer (blocking RFCOMM accept,
  bounded wake holds, 90 s idle close), FastRelayCore (select() without timeout when idle), Radios receiver, Eco (non-wakeup alarm
  10 min only while saver on), Guard (only while LinkMeter's own radio change pending), RemoteProfile CHECK (only while a session is on),
  BootAssist (ends itself), HotspotSaverOff (event + 30 s nudge cap), Calls/Headset (receivers only if Calls on), Texts observers
  (after first /sms until service stops), Screen helper processes (inject/stream/audio/panel-hold only while their line is open),
  StreamGuard leases. Memory: every static collection bounded (icons LRU 1.5 MB, journals capped).
- Status /s (every 5 s while tablet Home tab open): ~20 cheap reads; real waste found:
  F1 fromRegistry: Shizuku shell "dumpsys telephony.registry|grep" every 15 s whenever Android gives no signal reading
     (airplane mode incl. LinkMeter's own deep sleep, no service): Android's SignalStrength IS the registry's data.
  F2 Updater.lastResult reads install.log on external storage every poll (forever after any tablet-driven update);
     versionCode/versionName = 2 getPackageInfo per poll for values fixed for the process lifetime.
- RemoteProfile: end() failure returns a sentence, CHECK retries every 15 s with a new thread + 2 shells, can pile threads.
- Texts observers stay after first use (contact reread 4 s after each contacts change): Low.

## Next
- Build F1 (pure CellRead + test), F2 (pure ReadCache/ttl + test), F3 RemoteProfile backoff + no pile-up (pure pace + test).
- Then docs/POWER_REVIEW_R55_PHONE.md, WIP save.
