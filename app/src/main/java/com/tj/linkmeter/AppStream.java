package com.tj.linkmeter;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.SurfaceHolder;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Tablet: one of the phone's apps shown full screen on the tablet. The app RUNS on the phone, on a display of its own that the
 * phone's screen never shows (so the phone can stay locked, dark or in a pocket), and the tablet shows that display's video and
 * sends touches and typing back. So an app the tablet cannot run (TikTok, a betting app) works on the tablet as if it were there.
 *
 * Built on the same parts as the Screen tab: the phone's built-in video engine (ScreenEncoder, "new display" mode), VideoStream to
 * show it, CtlChannel for touches (the phone's touch helper sends them to that display), TypingView for the keyboard. Needs the
 * hotspot link and Shizuku on the phone, like the Screen tab. NOT TRIED ON A DEVICE when written.
 */
final class AppStream {
    private final MainActivity act;
    private final ScreenPrefs prefs;
    private final String pkg;
    private final String label;

    private Dialog dlg;
    private AspectSurfaceView vid;
    private FrameLayout stage;
    private TypingView typing;
    private TextView msg;
    private boolean typingOn;

    private volatile boolean surfaceReady;
    private volatile boolean open;
    private boolean started;
    private boolean gotFrame;
    private boolean paused;
    private int failures;
    private int gen;
    private VideoStream video;
    private CtlChannel ctl;
    private String engine = "";

    /** The Screen tab stops its own video while an app is shown (two streams would only cost both batteries) and starts it again after. */
    private static Runnable onOpenHook;
    private static Runnable onCloseHook;

    private AppStream(MainActivity act, String pkg, String label) {
        this.act = act;
        this.prefs = new ScreenPrefs(act);
        this.pkg = pkg;
        this.label = label;
    }

    // ------------------------------------------------------------ choosing the app

    /** Asks the phone which apps it has, lets the user pick one, and shows it. */
    static void pick(final MainActivity act, Runnable onOpen, Runnable onClose) {
        onOpenHook = onOpen;
        onCloseHook = onClose;
        pick(act);
    }

    static void pick(final MainActivity act) {
        Toast.makeText(act, "Asking the phone for its apps…", Toast.LENGTH_SHORT).show();
        Call.runOverHotspot(act, "GET", "/screen/apps", 10000, (ok, text, json) -> {
            if (!ok || json == null || !json.has("apps")) {
                new AlertDialog.Builder(act).setTitle("The phone's apps")
                        .setMessage("The phone did not send its list of apps: " + text
                                + "\n\nThis needs the hotspot link, and an up-to-date LinkMeter on the phone.")
                        .setPositiveButton("OK", null).show();
                return;
            }
            final List<String> names = new ArrayList<>();
            final List<String> pkgs = new ArrayList<>();
            JSONArray arr = json.optJSONArray("apps");
            for (int i = 0; arr != null && i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o != null) {
                    names.add(o.optString("n"));
                    pkgs.add(o.optString("p"));
                }
            }
            showPicker(act, names, pkgs);
        });
    }

    private static void showPicker(final MainActivity act, final List<String> names, final List<String> pkgs) {
        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        final EditText filter = new EditText(act);
        filter.setHint("Search the phone's apps");
        filter.setSingleLine(true);
        box.addView(filter, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        final ListView list = new ListView(act);
        final List<Integer> shown = new ArrayList<>();
        final ArrayAdapter<String> ad = new ArrayAdapter<>(act, android.R.layout.simple_list_item_1, new ArrayList<String>());
        list.setAdapter(ad);
        box.addView(list, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(act, 360)));
        final Runnable refill = () -> {
            String f = filter.getText().toString().trim().toLowerCase(Locale.US);
            ad.clear();
            shown.clear();
            for (int i = 0; i < names.size(); i++) {
                if (f.isEmpty() || names.get(i).toLowerCase(Locale.US).contains(f) || pkgs.get(i).toLowerCase(Locale.US).contains(f)) {
                    ad.add(names.get(i));
                    shown.add(i);
                }
            }
            ad.notifyDataSetChanged();
        };
        filter.addTextChangedListener(new android.text.TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {
                refill.run();
            }

            @Override
            public void afterTextChanged(android.text.Editable s) {
            }
        });
        refill.run();
        final AlertDialog d = new AlertDialog.Builder(act).setTitle("Open on the phone, show here")
                .setView(box).setNegativeButton("Cancel", null).create();
        list.setOnItemClickListener((parent, v, pos, id) -> {
            int i = shown.get(pos);
            d.dismiss();
            new AppStream(act, pkgs.get(i), names.get(i)).show();
        });
        d.show();
    }

    // ------------------------------------------------------------ the full-screen view

    private void show() {
        final Context c = act;
        dlg = new Dialog(act, android.R.style.Theme_Black_NoTitleBar_Fullscreen) {
            @Override
            public void onWindowFocusChanged(boolean hasFocus) {
                super.onWindowFocusChanged(hasFocus);
                focus(hasFocus);
            }
        };
        LinearLayout root = new LinearLayout(c);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setBackgroundColor(Color.BLACK);

        stage = new FrameLayout(c);
        stage.setBackgroundColor(Color.BLACK);
        vid = new AspectSurfaceView(c);
        stage.addView(vid, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        msg = Ui.text(c, "Starting " + label + " on the phone…", 15, Ui.FG, false);
        msg.setGravity(Gravity.CENTER);
        msg.setBackgroundColor(0xB0000000);
        msg.setPadding(Ui.dp(c, 14), Ui.dp(c, 10), Ui.dp(c, 14), Ui.dp(c, 10));
        stage.addView(msg, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        typing = new TypingView(c);
        typing.setListener(new TypingView.Listener() {
            @Override
            public void text(String s) {
                sendText(s);
            }

            @Override
            public void key(int keyCode) {
                send("k " + keyCode);
            }

            @Override
            public void blocked() {
                Toast.makeText(act, "The phone never types * or #.", Toast.LENGTH_SHORT).show();
            }
        });
        stage.addView(typing, new FrameLayout.LayoutParams(1, 1));

        int item = Ui.dp(c, 56);
        BarColumn bar = new BarColumn(c, item);
        bar.addView(new BarButton(c, Icons.Kind.CLOSE, "Close", v -> dlg.dismiss()));
        bar.addView(new BarButton(c, Icons.Kind.BACK, "Back", v -> send("k 4")));
        bar.addView(new BarButton(c, Icons.Kind.KEYBOARD, "Type", v -> toggleTyping()));
        bar.addView(new BarButton(c, Icons.Kind.RECENTS, "Apps", v -> {
            dlg.dismiss();
            pick(act);
        }));
        FrameLayout barFrame = new FrameLayout(c);
        barFrame.setBackgroundColor(0xFF0B0D10);
        barFrame.addView(bar, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        root.addView(stage, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        root.addView(barFrame, new LinearLayout.LayoutParams(item, ViewGroup.LayoutParams.MATCH_PARENT));
        dlg.setContentView(root);

        Window w = dlg.getWindow();
        if (w != null) {
            w.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING);
            immersive();
        }
        dlg.setOnKeyListener((d, code, e) -> {
            if (code == KeyEvent.KEYCODE_BACK) {
                if (e.getAction() == KeyEvent.ACTION_UP) {
                    if (typingOn) {
                        toggleTyping();
                    } else {
                        send("k 4"); // the tablet's Back is the app's Back; the Close button leaves
                    }
                }
                return true;
            }
            return false;
        });
        dlg.setOnDismissListener(d -> end());

        vid.setListener((action, x, y) -> {
            CtlChannel cc = ctl;
            if (cc == null || cc.isDead()) {
                if (action == 0) {
                    connectCtl();
                }
                return;
            }
            cc.send((action == 0 ? "d " : (action == 1 ? "m " : "u ")) + x + " " + y);
        });
        vid.getHolder().addCallback(new SurfaceHolder.Callback() {
            @Override
            public void surfaceCreated(SurfaceHolder holder) {
                surfaceReady = true;
                maybeStart();
            }

            @Override
            public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
            }

            @Override
            public void surfaceDestroyed(SurfaceHolder holder) {
                surfaceReady = false;
                stopVideo();
            }
        });
        stage.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> maybeStart());
        open = true;
        if (onOpenHook != null) {
            onOpenHook.run();
        }
        dlg.show();
        immersive();
    }

    private void immersive() {
        Window w = dlg == null ? null : dlg.getWindow();
        if (w != null) {
            w.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
        }
    }

    // ------------------------------------------------------------ video and touch

    private void maybeStart() {
        if (!open || started || paused || !surfaceReady || stage.getWidth() <= 0 || stage.getHeight() <= 0) {
            return;
        }
        started = true;
        startVideo();
        connectCtl();
    }

    private void startVideo() {
        stopVideo();
        final String host = Net.phoneHost(act);
        if (host.isEmpty()) {
            say("The tablet is not on the phone's hotspot.");
            return;
        }
        int sw = stage.getWidth();
        int sh = stage.getHeight();
        int shortSide = Math.max(432, Math.min(1080, prefs.vidWidth())) / 16 * 16;
        int longSide = Math.min(1920, Math.round(shortSide * (float) Math.max(sw, sh) / Math.min(sw, sh) / 16f) * 16);
        int w = sw <= sh ? shortSide : longSide;
        int h = sw <= sh ? longSide : shortSide;
        int dpi = Math.max(120, shortSide * 160 / 360); // apps lay themselves out for a phone 360 dp wide, whatever the picture size
        String q = "app=" + pkg + "&w=" + w + "&h=" + h + "&dpi=" + dpi + "&br=" + (prefs.vidKbps() * 1000L)
                + "&fps=" + Math.max(30, prefs.vidFps() == 0 ? 60 : prefs.vidFps()) + "&smart=" + (prefs.smartBitrate() ? 1 : 0);
        gotFrame = false;
        final int g = ++gen;
        say(failures > 0 ? "Reconnecting…" : "Starting " + label + " on the phone…");
        video = new VideoStream(host, Cfg.token(act), q, vid.getHolder().getSurface(), prefs.decoder(), prefs.lowDelay() != 2,
                new VideoStream.Events() {
                    @Override
                    public void onInfo(final int pw, final int ph, final int vw, final int vh) {
                        act.ui.post(() -> {
                            if (g == gen) {
                                vid.setPhoneSize(pw, ph); // in app mode the "phone size" is the app's own display
                                vid.setAspect(pw, ph);
                            }
                        });
                    }

                    @Override
                    public void onEngine(String text) {
                        engine = text;
                    }

                    @Override
                    public void onFrame() {
                        act.ui.post(() -> {
                            if (g == gen) {
                                gotFrame = true;
                                failures = 0;
                                msg.setVisibility(View.GONE);
                            }
                        });
                    }

                    @Override
                    public void onStats(int fps, int kbps) {
                    }

                    @Override
                    public void onDamaged(String why) {
                        act.ui.post(() -> {
                            if (g == gen && open && !paused) {
                                act.ui.postDelayed(() -> {
                                    if (g == gen && open && !paused) {
                                        startVideo();
                                    }
                                }, 100);
                            }
                        });
                    }

                    @Override
                    public void onEnd(final String why, boolean screenOff) {
                        act.ui.post(() -> ended(g, why));
                    }
                });
        video.start();
    }

    private void ended(int g, String why) {
        if (g != gen || !open || paused) {
            return;
        }
        video = null;
        if (!gotFrame || failures >= 3) {
            say(why + (engine.isEmpty() ? "" : "\n(video engine: " + engine + ")") + "\n\nTap here to try again.");
            msg.setOnClickListener(v -> {
                msg.setOnClickListener(null);
                failures = 0;
                startVideo();
            });
            return;
        }
        failures++;
        say("Reconnecting…");
        act.ui.postDelayed(() -> {
            if (g == gen && open && !paused) {
                startVideo();
            }
        }, 700);
    }

    private void stopVideo() {
        gen++;
        VideoStream v = video;
        video = null;
        if (v != null) {
            v.stop();
        }
    }

    private void say(String text) {
        if (msg != null) {
            msg.setText(text);
            msg.setVisibility(View.VISIBLE);
        }
    }

    private void connectCtl() {
        final String host = Net.phoneHost(act);
        if (host.isEmpty() || !open) {
            return;
        }
        new Thread(() -> {
            try {
                CtlChannel old = ctl;
                if (old != null && !old.isDead()) {
                    return;
                }
                CtlChannel n = CtlChannel.open(host, Cfg.token(act), true);
                if (!open) {
                    n.close();
                    return;
                }
                ctl = n;
            } catch (IOException e) {
                act.ui.post(() -> Toast.makeText(act, "Touch is not available: " + e.getMessage(), Toast.LENGTH_LONG).show());
            }
        }, "linkmeter-app-ctl").start();
    }

    private void send(String line) {
        CtlChannel cc = ctl;
        if (cc != null && !cc.isDead()) {
            cc.send(line);
        } else {
            connectCtl();
        }
    }

    private void sendText(String text) {
        String s = TypingFilter.keep(text);
        for (int i = 0; i < s.length(); i += 60) {
            String part = s.substring(i, Math.min(s.length(), i + 60));
            StringBuilder sb = new StringBuilder("t ");
            for (int j = 0; j < part.length(); j++) {
                sb.append(String.format(Locale.US, "%04x", (int) part.charAt(j)));
            }
            send(sb.toString());
        }
    }

    private void toggleTyping() {
        InputMethodManager imm = (InputMethodManager) act.getSystemService(Context.INPUT_METHOD_SERVICE);
        typingOn = !typingOn;
        if (typingOn) {
            typing.setSuggestions(prefs.keyboardSuggestions());
            typing.setIncognito(prefs.keyboardIncognito());
            typing.requestFocus();
            typing.post(() -> imm.showSoftInput(typing, 0));
        } else {
            imm.hideSoftInputFromWindow(typing.getWindowToken(), 0);
            typing.clearFocus();
        }
    }

    // ------------------------------------------------------------ leaving, and saving the batteries

    private final Runnable autoPause = new Runnable() {
        @Override
        public void run() {
            if (!open) {
                return;
            }
            // the tablet's screen went elsewhere (Home, another app, the screen turning off): the video would only waste both batteries
            paused = true;
            stopVideo();
            CtlChannel cc = ctl;
            ctl = null;
            if (cc != null) {
                cc.close();
            }
            say("Paused to save the batteries.\nTap here to continue " + label + ".");
            msg.setOnClickListener(v -> {
                msg.setOnClickListener(null);
                paused = false;
                started = false;
                maybeStart();
            });
        }
    };

    private void focus(boolean has) {
        if (!open) {
            return;
        }
        act.ui.removeCallbacks(autoPause);
        if (has) {
            immersive();
        } else if (!paused) {
            act.ui.postDelayed(autoPause, 30000);
        }
    }

    private void end() {
        boolean wasOpen = open;
        open = false;
        if (wasOpen && onCloseHook != null) {
            onCloseHook.run();
        }
        act.ui.removeCallbacks(autoPause);
        stopVideo();
        CtlChannel cc = ctl;
        ctl = null;
        if (cc != null) {
            cc.close();
        }
        InputMethodManager imm = (InputMethodManager) act.getSystemService(Context.INPUT_METHOD_SERVICE);
        if (typing != null) {
            imm.hideSoftInputFromWindow(typing.getWindowToken(), 0);
        }
    }
}
