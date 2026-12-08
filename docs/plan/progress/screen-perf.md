# screen-share-perf (branch claude/phone-screen-sharing-performance-t4fhgx)
User words: screen share used to be fast; now lags, says "pictures only", loses connection. WiFi fine. Tablet saver off, 2.4GHz,
phone battery saver on, LinkMeter phone saver on. Wants fastest smoothest + battery efficient. ALSO asks: can phone run apps
(TikTok, Novig) and stream a dedicated full-screen view to the tablet (tablet cannot run them)?
DIAGNOSIS (code read, not seen on device): (1) no TCP_NODELAY on phone server socket / tablet Client sockets (touch lines + the
4-byte length then big payload hit Nagle+delayed ACK); (2) Screen.video quiet() polls every 1 ms (CPU wakeups; throttled under
Android battery saver => packets split => tablet 'damaged' x4 => fallBack("keeps arriving damaged") => Pictures);
(3) 2.4 GHz hotspot is the slow/noisy link.
PLAN: A) NODELAY + event-driven packetizer. B) built-in encoder engine in ShellMain 'stream' (MediaCodec, exact frames, fps cap,
CBR, keyframe on demand), opt-in, falls back to screenrecord. C) app streaming via virtual display (beta).
DONE: nothing yet

TESTS: full tools/test.sh passed (0 failures, no OFFLINE TESTS FAILED) on the code of 3505af4 minus one later one-line fix (Screen.video: clamp width before computing height, already in 3505af4). Release build OK. Nothing run on a device.
