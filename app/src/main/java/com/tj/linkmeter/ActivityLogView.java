package com.tj.linkmeter;

import android.app.Dialog;
import android.graphics.drawable.ColorDrawable;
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

    private final MainActivity act;
    private final SecretKey localKey;
    private volatile boolean open;
    /** Size and modification time of the log file when it was last read in full; -1 = not read yet. Read before the file is read. */
    private volatile long seenLen = -1;
    private volatile long seenMod = -1;
    private boolean other;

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
        d.setOnDismissListener(dd -> open = false);
        d.show();
        Window w = d.getWindow();
        if (w != null) {
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            w.setBackgroundDrawable(new ColorDrawable(Ui.BG));
        }
        open = true;
        seenLen = -1;
        seenMod = -1;
        pollLocal();
        new Thread(this::pollRemote, "activity-log-view-remote").start();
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
        thisBtn.setTextColor(other ? Ui.DIM : Ui.ACCENT);
        otherBtn.setTextColor(other ? Ui.ACCENT : Ui.DIM);
        repaint();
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

    private void pollLocal() {
        if (!open) {
            return;
        }
        new Thread(() -> {
            List<ActivityEntry> rows = null;
            File f = ActivityVpn.file(act);
            long len = f.length();
            long mod = f.lastModified();
            // unchanged since the last full read (an appended or rewritten log changes its size or its time): nothing to decrypt
            if (len != seenLen || mod != seenMod) {
                try {
                    rows = new ActivityLog(new ActivityRecordFile(f), new AesGcmSealer(localKey)).readAll();
                    seenLen = len;
                    seenMod = mod;
                } catch (IOException e) {
                    rows = null; // seen* stay as they were: the next look reads again
                }
            }
            List<ActivityEntry> got = rows;
            act.ui.post(() -> {
                if (!open) {
                    return;
                }
                if (got != null) {
                    thisRows.clear();
                    thisRows.addAll(got);
                    if (!other) {
                        repaint();
                    }
                }
                act.ui.postDelayed(this::pollLocal, LOCAL_POLL_MS);
            });
        }, "activity-log-view-local").start();
    }

    // ------------------------------------------------------------------------------------------- the other device

    private void pollRemote() {
        while (open) {
            String host = Net.peerHost(act);
            if (host.isEmpty()) {
                applyRemoteNote(FileBrowser.noPeer(act));
                sleepQuiet(5000);
                continue;
            }
            try {
                RemoteActivity ra = new RemoteActivity(new PeerLink(host, Net.peerToken(act), 8000));
                RemoteActivity.Answer a = ra.rows(otherSince, REMOTE_WAIT_S);
                applyRemote(a);
            } catch (IOException e) {
                applyRemoteNote(TextsTab.explain(e));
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

    private void applyRemoteNote(String note) {
        act.ui.post(() -> {
            otherNote = note;
            if (other) {
                repaint();
            }
        });
    }

    private void applyRemote(RemoteActivity.Answer a) {
        for (ActivityEntry e : a.rows) {
            otherSince = Math.max(otherSince, e.whenMs);
        }
        act.ui.post(() -> {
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

    private List<ActivityEntry> shown() {
        List<ActivityEntry> src = other ? otherRows : thisRows;
        List<ActivityEntry> rev = new ArrayList<>(src);
        Collections.reverse(rev); // newest first
        return rev;
    }

    private final class RowAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return shown().size();
        }

        @Override
        public Object getItem(int i) {
            return shown().get(i);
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
            ActivityEntry e = shown().get(i);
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
