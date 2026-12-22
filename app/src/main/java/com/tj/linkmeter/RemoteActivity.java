package com.tj.linkmeter;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The OTHER device's Activity Log as this device sees it: one request to the /activity/* route ActivityApi answers.
 * Pure Java (goes through a {@link RemoteStore.Link}), so it is tested against the real server code over a real
 * socket. There is only this one method because the sync is symmetric (see ActivityApi) — "viewing this device"
 * never goes through here at all, it reads {@link ActivityLog#readAll} directly with the key this device's own
 * unlock just derived.
 */
final class RemoteActivity {
    /** One answer: whether the other device's switch is on, whether it currently holds no key to read its own log
     * with (its switch is off, or needs its password again), and whatever rows it had newer than what was asked. */
    static final class Answer {
        boolean wanted;
        boolean locked;
        final List<ActivityEntry> rows = new ArrayList<>();
    }

    private final RemoteStore.Link link;

    RemoteActivity(RemoteStore.Link link) {
        this.link = link;
    }

    /** Wait before asking again after an answer to a request that asked the other device to hold on. 0: ask at once. */
    static long retryPauseMs(Answer a, long tookMs) {
        return a.rows.isEmpty() && (a.locked || tookMs < 1000) ? 5000 : 0;
    }

    private static IOException problem(int code, String body) {
        if (code == 401) {
            return new IOException("the other device does not know this one (not paired)");
        }
        String err;
        try {
            err = Json.str(Json.parseObject(body), "err", "");
        } catch (IOException e) {
            err = "";
        }
        return new IOException(err.isEmpty() ? "the other device answered with error " + code : err);
    }

    /** The other device's rows newer than {@code since} (0: everything it still has), oldest first. Holds on at the
     * other device for up to {@code waitSec} seconds (0: answers at once) if it has nothing new yet. */
    Answer rows(long since, int waitSec) throws IOException {
        int w = Math.max(0, Math.min(waitSec, ActivityApi.MAX_WAIT_S));
        String target = "/activity/log?since=" + since + (w > 0 ? "&wait=" + w : "");
        Client.Resp r = link.call("GET", target, (w + 12) * 1000);
        if (r.code != 200) {
            throw problem(r.code, r.body);
        }
        Map<String, Object> m;
        try {
            m = Json.parseObject(r.body);
        } catch (IOException e) {
            throw new IOException("the other device sent something unreadable");
        }
        Answer a = new Answer();
        a.wanted = Json.bool(m, "wanted", false);
        a.locked = Json.bool(m, "locked", false);
        for (Map<String, Object> o : Json.objects(m, "rows")) {
            a.rows.add(ActivityJson.entryFrom(o));
        }
        return a;
    }
}
