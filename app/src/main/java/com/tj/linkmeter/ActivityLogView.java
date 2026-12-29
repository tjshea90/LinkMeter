package com.tj.linkmeter;

import android.app.Dialog;
import android.graphics.drawable.ColorDrawable;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import javax.crypto.SecretKey;

/**
 * The Activity Log viewer: reached only from the unlocked {@link ActivityLogCard}'s "View the log" button, never
 * a main tab (docs/plan/progress/network-activity-log.md "Next" point 1). A plain full-size {@link Dialog} rather
 * than a new tab or a change to {@link MainActivity}'s own screen-switching, since this is reached from either of
 * two different tabs (Settings on the tablet, the phone's own screen) and needs nothing from them once open.
 *
 * <p>"This device" reads {@link ActivityVpn#file} locally with {@code localKey} — the key the card's OWN unlock
 * just derived, NOT {@link ActivityVpn#runningLog}'s resident key, so this works even while the switch is off, the
 * same requirement the sync route answers for a peer. "The other device" asks over the existing paired link with
 * {@link RemoteActivity}, the very route {@code ActivityApi} answers, showing its {@code locked}/{@code wanted}
 * flags plainly rather than letting "nothing to show" look like an empty history. Both sides poll while this
 * screen is open — the other device's poll really is a long poll (near-real-time news), the local side just
 * rereads its own small file every few seconds, which is simpler and just as timely for a domain-visit log.
 */
final class ActivityLogView {
    private static final long LOCAL_POLL_MS = 3000;
    private static final int REMOTE_WAIT_S = 20;

    /**
     * Battery audit 2026-12-21 (LM-T1): the viewer that is open, so that {@link MainActivity#onPause} can stop its two polling loops (the
     * 3 s local look and the 20 s long request to the other device) while the app is out of sight and {@link MainActivity#onResume}
     * can start them again. Touched on the main thread only.
     */
    private static ActivityLogView current;

    static void pauseOpen() {
        if (current != null) {
            current.pause();
        }
    }

    static void resumeOpen() {
        if (current != null && ActivityLogCard.expired()) {
            closeOpen(); // away for longer than the short while: the password is asked for again
            return;
        }
        if (current != null) {
            current.resume();
        }
    }

    /** The activity is being destroyed: its viewer goes with it. */
    static void closeOpen() {
        if (current != null && current.dialog != null) {
            current.dialog.dismiss();
        }
        current = null;
    }

    private final MainActivity act;
    private final SecretKey localKey;
    private volatile boolean open;
    /** Main thread only: true while the app is out of sight. */
    private boolean paused;
    /**
     * Which run of the two loops is current: bumped by every pause, resume and close, so a loop (or an answer that was on its way when
     * the app went away) of an older run ends or is dropped, and resuming never leaves two runs alive. Volatile: the remote thread reads it.
     */
    private volatile int gen;
    /** The one worker of the local look (was a new thread every 3 s); it ends 30 s after the last look. */
    private ExecutorService localWorker;
    /** Size and modification time of the log file when it was last read in full; -1 = not read yet. Read before the file is read. */
    private volatile long seenLen = -1;
    private volatile long seenMod = -1;
    /** Where the last applied read of this device's log ended, and that last record's length and first bytes (round 60, F9):
     * the next read starts there if the file was only appended to. -1: read the whole file. Set on the UI thread only. */
    private volatile long seenEnd = -1;
    private volatile int seenLastLen = -1;
    private volatile byte[] seenLastHead;
    private boolean other;
    /**
     * Main thread only: "The other device" has been tapped, so it is asked (until then nothing is sent to it). Once asking, the loop runs until
     * pause or close: a request in flight cannot be interrupted, so stopping it on every tab tap would stack held requests on the other device.
     */
    private boolean wantRemote;

    private final List<ActivityEntry> thisRows = new ArrayList<>();
    private final List<ActivityEntry> otherRows = new ArrayList<>();
    private String otherNote = "Asking the other device…";
    private long otherSince;

    private Dialog dialog;
    private TextView status;
    private Button thisBtn;
    private Button otherBtn;
    private RowAdapter adapter;

    ActivityLogView(MainActivity act, SecretKey localKey) {
        this.act = act;
        this.localKey = localKey;
    }

    void show() {
        Dialog d = new Dialog(act);
        dialog = d;
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        d.setContentView(build());
        d.setOnDismissListener(dd -> {
            open = false;
            gen++;
            if (localWorker != null) {
                localWorker.shutdown();
            }
            if (current == this) {
                current = null;
            }
        });
        d.show();
        Window w = d.getWindow();
        if (w != null) {
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            w.setBackgroundDrawable(new ColorDrawable(Ui.BG));
        }
        open = true;
        current = this;
        localWorker = Pools.single(r -> new Thread(r, "activity-log-view-local"));
        seenLen = -1;
        seenMod = -1;
        seenEnd = -1;
        seenLastLen = -1;
        seenLastHead = null;
        startLoops();
    }

    private void startLoops() {
        final int g = ++gen;
        pollLocal(g);
        if (wantRemote) {
            startRemote(g);
        }
    }

    private void startRemote(final int g) {
        final long since = otherSince; // the rows applied so far (UI thread); the worker then advances its own copy (round 59 review R1)
        new Thread(() -> pollRemote(g, since), "activity-log-view-remote").start();
    }

    /** The app went out of sight (or the screen went off): both loops stop; whatever they were doing ends without a trace (see {@link #gen}). */
    private void pause() {
        if (!open || paused) {
            return;
        }
        paused = true;
        gen++;
    }

    /** The app is back: both loops start again at once, one of each. */
    private void resume() {
        if (!open || !paused) {
            return;
        }
        paused = false;
        startLoops();
    }

    private View build() {
        LinearLayout root = new LinearLayout(act);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);
        int pad = Ui.dp(act, 16);

        LinearLayout header = new LinearLayout(act);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(pad, Ui.dp(act, 14), Ui.dp(act, 8), Ui.dp(act, 4));
        TextView title = Ui.text(act, "Activity Log", 20, Ui.FG, true);
        header.addView(title, Ui.weight());
        header.addView(Ui.quiet(act, "Close", v -> dialog.dismiss()));
        root.addView(header);

        thisBtn = Ui.button(act, "This device", v -> select(false));
        otherBtn = Ui.button(act, "The other device", v -> select(true));
        LinearLayout tabs = Ui.row(act, thisBtn, otherBtn);
        tabs.setPadding(pad, Ui.dp(act, 4), pad, 0);
        root.addView(tabs);

        status = Ui.hint(act, "");
        status.setPadding(pad, Ui.dp(act, 8), pad, Ui.dp(act, 4));
        root.addView(status);

        adapter = new RowAdapter();
        ListView list = new ListView(act);
        list.setDivider(null);
        list.setAdapter(adapter);
        root.addView(list, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        select(false);
        return root;
    }

    private void select(boolean toOther) {
        other = toOther;
        Ui.paintChoice(thisBtn, !other);
        Ui.paintChoice(otherBtn, other);
        repaint();
        if (toOther && !wantRemote) {
            wantRemote = true;
            if (open && !paused) {
                startRemote(gen);
            }
        }
    }

    private void repaint() {
        if (other) {
            status.setText(otherNote);
        } else {
            status.setText(thisRows.isEmpty() ? "Nothing recorded on this device yet." : "");
        }
        adapter.notifyDataSetChanged();
    }

    // ------------------------------------------------------------------------------------------- this device

    private void pollLocal(final int g) {
        if (!open || paused || g != gen) {
            return;
        }
        localWorker.execute(() -> {
            List<ActivityEntry> rows = null;
            boolean append = false;
            ActivityRecordFile.Chunk chunk = null;
            final long baseEnd = seenEnd;
            File f = ActivityVpn.file(act);
            long len = f.length();
            long mod = f.lastModified();
            // unchanged since the last full read (an appended or rewritten log changes its size or its time): nothing to decrypt
            if (len != seenLen || mod != seenMod) {
                try {
                    ActivityRecordFile rf = new ActivityRecordFile(f);
                    ActivityLog log = new ActivityLog(rf, new AesGcmSealer(localKey));
                    // round 60, F9: a log that was only appended to since the last read is read from where that read ended
                    // (one decrypt per new row), not from its first row again every 3 s while the VPN writes
                    int plan = ActivityLocalRead.plan(len, baseEnd, baseEnd >= 0 && rf.endsWith(baseEnd, seenLastLen, seenLastHead));
                    append = plan == ActivityLocalRead.APPEND;
                    chunk = rf.readFrom(append ? baseEnd : 0);
                    rows = log.open(chunk.records);
                } catch (IOException e) {
                    rows = null; // seen* stay as they were: the next look reads again
                }
            }
            final List<ActivityEntry> got = rows;
            final boolean add = append;
            final ActivityRecordFile.Chunk read = chunk;
            act.ui.post(() -> {
                if (!open || paused || g != gen) {
                    return;
                }
                if (got != null && (!add || seenEnd == baseEnd)) {
                    seenLen = len; // only now that the rows are shown: a read of a stopped run (see gen) leaves the next look to read again
                    seenMod = mod;
                    if (!add) {
                        thisRows.clear();
                    }
                    thisRows.addAll(got);
                    if (read.lastLen >= 0) { // the read found records: the next look may start after the last of them
                        seenEnd = read.end;
                        seenLastLen = read.lastLen;
                        seenLastHead = read.lastHead;
                    } else if (!add) {
                        seenEnd = -1; // an empty file: read it whole next time
                    }
                    if (!other) {
                        repaint();
                    }
                }
                act.ui.postDelayed(() -> pollLocal(g), LOCAL_POLL_MS);
            });
        });
    }

    // ------------------------------------------------------------------------------------------- the other device

    private void pollRemote(final int g, long since) {
        // `since` is this run's own: the next ask must not wait for the UI thread to apply the last answer, or the same rows come
        // back and show twice (round 59 review R1). `otherSince` is moved only by the applied answers, so a run that was stopped
        // before its answer was applied leaves the next run to ask from the same point again.
        boolean first = true;
        while (open && g == gen) {
            String host = Net.peerHost(act);
            if (host.isEmpty()) {
                applyRemoteNote(g, FileBrowser.noPeer(act));
                sleepQuiet(5000);
                continue;
            }
            try {
                RemoteActivity ra = new RemoteActivity(new PeerLink(host, Net.peerToken(act), 8000));
                int wait = first ? 0 : REMOTE_WAIT_S; // the first look answers at once
                long asked = SystemClock.elapsedRealtime();
                RemoteActivity.Answer a = ra.rows(since, wait);
                first = false;
                for (ActivityEntry e : a.rows) {
                    since = Math.max(since, e.whenMs);
                }
                applyRemote(g, a);
                if (wait > 0) {
                    long pause = RemoteActivity.retryPauseMs(a, SystemClock.elapsedRealtime() - asked);
                    if (pause > 0) {
                        sleepQuiet(pause); // a log that is off or locked answers at once: asking again with no pause was a tight loop
                    }
                }
            } catch (IOException e) {
                applyRemoteNote(g, TextsTab.explain(e));
                sleepQuiet(5000);
            }
        }
    }

    private void sleepQuiet(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void applyRemoteNote(final int g, String note) {
        act.ui.post(() -> {
            if (g != gen) {
                return; // an answer of a run that was stopped
            }
            otherNote = note;
            if (other) {
                repaint();
            }
        });
    }

    private void applyRemote(final int g, RemoteActivity.Answer a) {
        act.ui.post(() -> {
            if (g != gen) {
                return; // an answer of a run that was stopped: the run that replaced it asks again from the same point, so no row is lost or doubled
            }
            for (ActivityEntry e : a.rows) {
                otherSince = Math.max(otherSince, e.whenMs);
            }
            otherRows.addAll(a.rows);
            otherNote = a.locked
                    ? (a.wanted ? "The other device's Activity Log needs its password again there (it was restarted); "
                            + "nothing can be read from here until then." : "The Activity Log is off on the other device.")
                    : otherRows.isEmpty() ? "Nothing recorded on the other device yet." : "";
            if (other) {
                repaint();
            }
        });
    }

    // ------------------------------------------------------------------------------------------- the list

    /** The rows being shown, oldest first as stored; the list shows them newest first by counting backwards (LM-T2: it used to copy and reverse the whole list for every row). */
    private List<ActivityEntry> shown() {
        return other ? otherRows : thisRows;
    }

    private final class RowAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return shown().size();
        }

        @Override
        public Object getItem(int i) {
            List<ActivityEntry> src = shown();
            return src.get(src.size() - 1 - i); // newest first
        }

        @Override
        public long getItemId(int i) {
            return i;
        }

        @Override
        public View getView(int i, View reuse, ViewGroup parent) {
            LinearLayout row;
            TextView host;
            TextView url;
            TextView detail;
            if (reuse instanceof LinearLayout && ((LinearLayout) reuse).getTag() != null) {
                row = (LinearLayout) reuse;
                host = (TextView) row.getChildAt(0);
                url = (TextView) row.getChildAt(1);
                detail = (TextView) row.getChildAt(2);
            } else {
                row = new LinearLayout(act);
                row.setOrientation(LinearLayout.VERTICAL);
                int h = Ui.dp(act, 16);
                row.setPadding(h, Ui.dp(act, 8), h, Ui.dp(act, 8));
                host = Ui.text(act, "", 16, Ui.FG, true);
                url = Ui.text(act, "", 12.5f, Ui.DIM, false);
                detail = Ui.text(act, "", 12.5f, Ui.DIM, false);
                row.addView(host);
                row.addView(url);
                row.addView(detail);
                row.setTag("r");
            }
            List<ActivityEntry> src = shown();
            ActivityEntry e = src.get(src.size() - 1 - i); // newest first
            // the browser-reading round (BrowserPageInfo) fills title/path on top of the plain domain capture; a row with
            // neither reads exactly as it always has.
            host.setText(!e.title.isEmpty() ? e.title : e.host.isEmpty() ? "(no hostname seen)" : e.host);
            url.setText(e.path);
            url.setVisibility(e.path.isEmpty() ? View.GONE : View.VISIBLE);
            String app = e.app.isEmpty() ? "Unknown app" : e.app;
            String when = TextTime.stamp(e.whenMs, System.currentTimeMillis(), TextTime.Env.device(false));
            detail.setText(app + " · " + when + (e.port > 0 ? " · :" + e.port : ""));
            return row;
        }
    }
}
