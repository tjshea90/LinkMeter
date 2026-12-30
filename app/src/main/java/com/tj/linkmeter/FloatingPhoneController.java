package com.tj.linkmeter;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.PixelFormat;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import java.io.IOException;
import java.util.List;

/**
 * Tablet only: everything the floating phone does (docs/FLOATING_PHONE.md), apart from being a service. A small dark card drawn over every
 * app that pops up by itself when the phone rings or a call is on, shows who and how long, the headset's battery, a green Call / Answer and
 * a red End / Decline button, two Bluetooth buttons (the headset's link to the phone, and to this tablet) and a dial pad that opens and
 * closes; the user can drag it anywhere and it remembers the place. It is the phone's remote control and nothing more: the call is placed,
 * answered and ended by the phone through the same /call/* routes as the Calls tab (so the same guard refuses emergency numbers and
 * codes), and the call's sound is the headset's business with the phone.
 *
 * <p>Two hosts run it, and only one at a time: {@link FloatingPhoneService} draws it with Android's "Display over other apps"
 * ({@code TYPE_APPLICATION_OVERLAY}); {@link FloatingPhoneAccess} draws it as an accessibility overlay
 * ({@code TYPE_ACCESSIBILITY_OVERLAY}), which needs no such permission and so works on Android 10 Go tablets, where Android turns that
 * permission off. It holds the one {@link CallWatch} of the process like the app's screens do. What it shows and when is decided by
 * {@link FloatRules}; what is drawn is {@link MiniPhoneView}.
 */
final class FloatingPhoneController implements MiniPhoneView.Host {
    static final String ACTION_SHOW = "com.tj.linkmeter.FLOAT_SHOW";
    static final String ACTION_OFF = "com.tj.linkmeter.FLOAT_OFF";
    private static final long WARN_MS = 7_000;
    private static final long SAY_MS = 5_000;
    /** How long the card stays when the phone cannot be heard in the middle of a call. */
    private static final long OFFLINE_MS = 20_000;

    private static volatile FloatingPhoneController active;

    /** The controller that is running (the service's or the accessibility service's), or null. */
    static FloatingPhoneController active() {
        return active;
    }

    static boolean running() {
        return active != null;
    }

    /** Looks again at what to show (the app came to the front or went away, a setting changed). Does nothing when nothing runs. */
    static void poke() {
        final FloatingPhoneController s = active;
        if (s != null) {
            s.ui.post(s::refresh);
        }
    }

    /** "Show the phone now": keeps the card up until its cross is pressed. */
    static boolean showNow() {
        final FloatingPhoneController s = active;
        if (s == null) {
            return false;
        }
        s.ui.post(() -> s.command(ACTION_SHOW));
        return true;
    }

    private final Context ctx;
    private final int windowType;
    private final Runnable stopHost;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private WindowManager wm;
    /** The big X that shows while a card is dragged (a card let go over it closes). */
    private FloatTrash trash;
    /** Which card is being dragged with the X on the screen: 1 the phone card, 2 the texting card, 0 none. */
    private int trashOwner;
    private MiniPhoneView view;
    private WindowManager.LayoutParams lp;
    private CallWatch watch;
    /** This controller holds one listening on the shared {@link CallWatch} (only while it can do something with what it hears, see {@link #syncHold}). */
    private boolean holding;
    /** On the tablet's elapsed clock: when the floating phone last had a reason to exist (a call, the user's own request, or the service starting). */
    private long busyAt;
    /** When this controller last asked for its own service to be switched off (it asks again only after a while if that did not take). */
    private long offAskedAt;
    private final Runnable offCheck = this::update;
    private TabletHeadset tablet;
    private boolean pinned;
    /** The user closed the card while a call was on: it stays away until that call is over (the call itself is never touched). */
    private boolean dismissed;
    private boolean armed;
    private boolean phoneBusy;
    private boolean tabletBusy;
    /** Volume presses sent and not answered yet. */
    private int volPending;
    /** The volume the user switched the row to with its chip, or null: the call's while a call is on, else the media's. */
    private String volChosen;
    private boolean volCallWas;
    private String message = "";
    private boolean messageBad;
    private long endedAt;
    private long offlineSince;
    private long lastElapsed;
    private String lastCall = "";
    private MiniPhoneView.Model model = new MiniPhoneView.Model();
    // ---- the lists of the open card, asked for once and kept for a while (the card is drawn again each time it shows)
    private List<Calls.Entry> recentsCache;
    private long recentsAt;
    private List<Sms.Person> contactsCache;
    private long contactsAt;
    private static final long RECENTS_FRESH_MS = 30_000;
    private static final long CONTACTS_FRESH_MS = 5 * 60_000;
    // ---- the small texting card: its own window, drawn and moved like the phone's
    private MiniTexts texts;
    private MiniTextView textView;
    private WindowManager.LayoutParams textLp;
    /** The user has the texting card open (it hides while LinkMeter's own screens are in front and comes back). */
    private boolean textOpen;
    /** Where a card was before the keyboard lifted it to the top of the screen (-1: it was not lifted). */
    private int phoneLiftedFrom = -1;
    private int textLiftedFrom = -1;
    private final CallWatch.Listener watchListener = w -> update();
    private final Runnable tabletListener = this::update;
    /**
     * Round 55 (T1, docs/POWER_REVIEW_R55_TABLET.md): the tablet's screen is on. While it is off nothing of the floating phone can be seen, so it
     * does not listen to the phone, the texting card does not wait for news and the card's clock does not tick ({@link FloatServiceRules});
     * the cards themselves stay where they are. UI thread only.
     */
    private boolean lit = true;
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (FloatServiceRules.cardTick(view != null, lit)) {
                tickText();
                ui.postDelayed(this, 1000);
            }
        }
    };
    private final Runnable disarm = () -> {
        armed = false;
        say("", false, 0);
    };
    private final Runnable clearSay = () -> say("", false, 0);
    private final BroadcastReceiver screenOn = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            boolean on = !Intent.ACTION_SCREEN_OFF.equals(i.getAction());
            if (on == lit) {
                return;
            }
            lit = on;
            // round 55 (T1): off, the floating phone lets go of the phone (and the texting card of its news); on, it listens again
            update();
            if (on) {
                if (watch != null) {
                    watch.refresh(); // the tablet was asleep: a request left open may be dead; ask the phone at once, not after its timeout
                }
                if (view != null) {
                    ui.removeCallbacks(tick);
                    ui.post(tick); // the call's length goes on from the phone's own clock
                }
            }
        }
    };

    /** Is the tablet's screen on (Android's "interactive")? Unknown counts as on: the floating phone then works as it always did. */
    private static boolean interactive(Context c) {
        try {
            android.os.PowerManager pm = (android.os.PowerManager) c.getSystemService(Context.POWER_SERVICE);
            return pm == null || pm.isInteractive();
        } catch (RuntimeException e) {
            return true;
        }
    }

    /**
     * @param windowType {@code TYPE_APPLICATION_OVERLAY} or {@code TYPE_ACCESSIBILITY_OVERLAY}
     * @param stopHost ends the host (the foreground service stops itself; the accessibility service stays)
     */
    FloatingPhoneController(Context ctx, int windowType, Runnable stopHost) {
        this.ctx = ctx;
        this.windowType = windowType;
        this.stopHost = stopHost;
    }

    /** {@link #stop} was called: nothing is shown or listened to any more. UI thread only (but read by the helpers' "go on?"). */
    private volatile boolean stopped;

    /** Starts listening to the phone's calls. Pair with {@link #stop}. */
    void start() {
        stopped = false;
        active = this;
        wm = ctx.getSystemService(WindowManager.class);
        trash = new FloatTrash(ctx, wm, windowType);
        watch = CallWatch.shared(ctx);
        // no listening is started here: update() below holds the watch only while the pop-up, "Show the phone now" or the texting card wants it
        busyAt = SystemClock.elapsedRealtime(); // the service has just come on: it stays at least a linger, whatever else is true
        if (FloatingPhone.takePendingShow()) {
            pinned = true; // "Show the phone now" switched the service on: the card it was for shows at once
            dismissed = false;
        }
        tablet = TabletHeadset.of(ctx); // listened to only while the card is up (show/hide)
        try {
            IntentFilter f = new IntentFilter(Intent.ACTION_SCREEN_ON);
            f.addAction(Intent.ACTION_SCREEN_OFF);
            ctx.registerReceiver(screenOn, f);
            // round 55 (T1): a service that starts with the screen off (after a restart) does not listen until it comes on. Read AFTER the
            // receiver is in place (review R5): a screen that comes on in between is then still heard.
            lit = interactive(ctx);
        } catch (RuntimeException ignored) {
            // the screen-on nudge is a convenience (and without it the floating phone simply listens as before round 55)
            lit = true;
        }
        update();
    }

    /** One of the host's commands: {@link #ACTION_SHOW} keeps the card up, {@link #ACTION_OFF} switches the floating phone off. */
    void command(String action) {
        if (ACTION_OFF.equals(action)) {
            Cfg.setFloatOn(ctx, false);
            FloatingPhone.sync(ctx);
            stopHost.run();
            return;
        }
        if (ACTION_SHOW.equals(action)) {
            pinned = true;
            dismissed = false;
        }
        refresh();
    }

    /** Looks again, and makes sure the watch listens (calls may have started to work since). */
    void refresh() {
        if (watch != null) {
            watch.ensureRunning();
        }
        update();
    }

    void stop() {
        stopped = true;
        if (active == this) {
            active = null;
        }
        ui.removeCallbacksAndMessages(null);
        trash.hide();
        hideText();
        if (texts != null) {
            texts.close();
            texts = null;
        }
        hide();
        if (watch != null) {
            watch.removeListener(watchListener);
            if (holding) {
                holding = false;
                watch.stop();
            }
        }
        try {
            ctx.unregisterReceiver(screenOn);
        } catch (RuntimeException ignored) {
            // it was not registered
        }
    }

    /** The screen turned: keep the card on it. */
    void configurationChanged() {
        ui.post(this::place);
        ui.post(this::placeText); // round 75 (F32): the texting card too (nothing to do when it is not there)
    }

    // ------------------------------------------------------------------ what to show

    private static String leadName(Calls.Call c) {
        String n = c.name == null ? "" : c.name.trim();
        if (n.isEmpty() && (c.number == null || c.number.isEmpty())) {
            return c.incoming ? "Unknown caller" : "Phone call";
        }
        return CallRules.shown(n, c.number);
    }

    /** Looks at everything the floating phone draws: the phone card and the small texting card. */
    private void update() {
        if (stopped) {
            return; // round 76 (F11): a late answer must not start the listening or a card again
        }
        syncHold();
        updatePhone();
        syncText();
        syncService();
    }

    /**
     * Listens to the phone only where it can do something with what it hears ({@link FloatServiceRules#wantsWatch}): the pop-up is switched on,
     * the user asked to see the phone, the dial pad is open or the texting card is open. Before this, a service that was switched on but whose
     * pop-up was off kept one long request open at the phone all day for nothing.
     */
    private void syncHold() {
        if (watch == null) {
            return;
        }
        boolean want = FloatServiceRules.wantsWatch(Cfg.floatOn(ctx), pinned, textOpen, view != null && view.expanded(), lit);
        if (want && !holding) {
            holding = true;
            watch.addListener(watchListener);
            watch.start();
        } else if (!want && holding) {
            holding = false;
            watch.removeListener(watchListener);
            watch.stop();
        }
    }

    /**
     * Accessibility on demand ({@link FloatServiceRules}): while this controller is the accessibility service's and the user chose to have the
     * service on only while it is used, takes the service out of Android's list of enabled services a moment after the last reason for it (the
     * list is edited by {@link FloatAccessToggle}, which does nothing without the one-time permission). Android then unbinds the service and the
     * app's process is free to go. {@link FloatingPhone#demand} and {@link FloatingPhone#showNow} switch it on again.
     */
    private void syncService() {
        ui.removeCallbacks(offCheck);
        if (windowType != WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY || !FloatingPhone.onDemandActive(ctx)) {
            return;
        }
        final long now = SystemClock.elapsedRealtime();
        final boolean callOn = !lastCall.isEmpty();
        final boolean asked = pinned || (view != null && view.expanded()); // the user asked to see the phone, or is using its dial pad
        // While a call is on the phone answers at least every RemoteCalls.WAIT_S seconds (a long request) and every answer looks again, so busyAt is
        // never much older than that when the call ends (55 s since the battery audit of 2026-12-21, still under FloatServiceRules.LINGER_MS = 90 s); the linger counts from there.
        if (callOn || asked || textOpen) {
            busyAt = now;
        }
        final long since = now - busyAt;
        if (FloatServiceRules.wantOn(Cfg.floatOn(ctx), Cfg.callsWatch(ctx), callOn, asked, textOpen, since)) {
            if (!callOn && !asked && !textOpen) {
                ui.postDelayed(offCheck, Math.max(1_000, FloatServiceRules.LINGER_MS - since + 200)); // lingering: look again when it is over
            }
            return;
        }
        if (offAskedAt != 0 && now - offAskedAt < 30_000) {
            ui.postDelayed(offCheck, 30_000 - (now - offAskedAt) + 200); // asked a moment ago and it did not take: try again later
            return;
        }
        offAskedAt = now;
        FloatAccessToggle.disableAsync(ctx);
        ui.postDelayed(offCheck, 30_500); // still here after half a minute: ask again
    }

    /** Looks at the phone's picture and the tablet's Bluetooth, and shows, changes or hides the card. */
    private void updatePhone() {
        final long now = SystemClock.elapsedRealtime();
        Calls.Call lead = watch.lead();
        boolean ok = watch.status() == CallWatch.OK;
        String state;
        if (ok) {
            offlineSince = 0;
            state = lead != null ? lead.state : "";
            if (!state.isEmpty()) {
                lastElapsed = 0;
                String st = CallRules.status(lead, watch.elapsed(lead));
                if (!st.equals("Incoming call") && !st.equals("Calling…")) {
                    lastElapsed = watch.elapsed(lead);
                }
                endedAt = 0;
            } else if (!lastCall.isEmpty()) {
                recentsAt = 0; // the call that just ended is in the phone's list now: the Recents tab asks again
                endedAt = now; // a call just ended: its length stays readable for a moment
                ui.postDelayed(this::update, FloatRules.LINGER_MS + 150);
            }
        } else {
            // The phone cannot be heard: that says nothing about the call. The card stays (its buttons off, "Can't reach the phone") for a
            // little while, then goes without claiming that the call ended.
            if (offlineSince == 0) {
                offlineSince = now;
                ui.postDelayed(this::update, OFFLINE_MS + 150);
            }
            state = !lastCall.isEmpty() && now - offlineSince < OFFLINE_MS ? lastCall : "";
        }
        dismissed = FloatRules.stillDismissed(dismissed, lastCall, state);
        lastCall = state;

        FloatRules.In in = new FloatRules.In();
        in.enabled = Cfg.floatOn(ctx);
        in.canDraw = FloatingPhone.canShow(ctx);
        in.pinned = pinned;
        in.dismissed = dismissed;
        in.padOpen = view != null && view.expanded();
        in.appInFront = FloatingPhone.appInFront();
        in.call = state;
        in.endedAt = endedAt;
        in.now = now;
        if (!in.canDraw) {
            stopHost.run(); // Android took the permission back: nothing can be drawn
            return;
        }
        if (!FloatRules.visible(in)) {
            hide();
            return;
        }
        show();
        if (view == null) {
            return; // Android refused the window (round 35, LM-04: this was a crash); the next update stops the service
        }
        buildModel(lead, ok, state, now);
        view.bind(model);
    }

    private void buildModel(Calls.Call lead, boolean ok, String state, long now) {
        MiniPhoneView.Model m = new MiniPhoneView.Model();
        Calls.Now n = watch.latest();
        m.call = state;
        m.offline = !ok;
        if (!state.isEmpty() && lead != null) {
            m.title = leadName(lead);
            m.subtitle = ok ? CallRules.status(lead, watch.elapsed(lead)) : FloatRules.idleLine(watch.status());
        } else if (!state.isEmpty()) {
            m.title = "Phone call";
            m.subtitle = FloatRules.idleLine(watch.status());
        } else if (endedAt > 0 && now - endedAt < FloatRules.LINGER_MS) {
            m.title = "Phone";
            m.subtitle = FloatRules.endedLine(lastElapsed);
        } else {
            m.title = "Phone";
            m.subtitle = FloatRules.idleLine(watch.status());
        }
        m.headsetOnPhone = ok && !n.headset.isEmpty();
        m.headsetName = n.headset;
        m.battery = n.headsetBattery;
        TabletHeadsetRules.Facts f = tablet.facts("", n.headset, m.headsetOnPhone);
        TabletHeadsetRules.Dev d = TabletHeadsetRules.pick(f);
        m.tabletOn = d != null && d.connected;
        m.tabletAble = f.hasBluetooth && f.bluetoothOn && d != null;
        if (!BatteryRules.known(m.battery) && m.tabletOn) {
            m.battery = BatteryRules.best(m.battery, tablet.battery(d.addr)); // the phone did not say: this tablet may know
        }
        m.batteryShown = m.headsetOnPhone || m.tabletOn;
        m.headsetName = m.headsetOnPhone ? n.headset : d != null ? d.name : "";
        m.phoneBusy = phoneBusy;
        m.tabletBusy = tabletBusy;
        boolean callOn = !state.isEmpty();
        if (callOn != volCallWas) {
            volCallWas = callOn;
            volChosen = null; // a call began or ended: the row goes back to the volume that matters now
        }
        m.volumeStream = volChosen != null ? volChosen : VolumeRules.defaultStream(callOn);
        m.volume = VolumeRules.row(n.volume, m.volumeStream, ok, m.headsetOnPhone, callOn);
        m.volumeShown = ok && m.headsetOnPhone && !n.volume.old;
        m.volumeBusy = volPending > 0;
        m.askFirst = Cfg.callsHeadsetAsk(ctx);
        m.armed = armed;
        m.message = message;
        m.messageIsBad = messageBad;
        model = m;
    }

    private void tickText() {
        Calls.Call lead = watch.lead();
        if (lead != null && watch.status() == CallWatch.OK && view != null && model != null) { // the card may be gone (round 35, LM-04)
            model.subtitle = CallRules.status(lead, watch.elapsed(lead));
            view.bind(model);
        }
    }

    // ------------------------------------------------------------------ the window

    /** The height of a card's top strip (the part the user grabs): the card may slide down to it, and its middle is what the X looks at. */
    private int headerPx() {
        return Ui.dp(ctx, 40);
    }

    private int screenW() {
        DisplayMetrics dm = ctx.getResources().getDisplayMetrics();
        return dm.widthPixels;
    }

    private int screenH() {
        DisplayMetrics dm = ctx.getResources().getDisplayMetrics();
        return dm.heightPixels;
    }

    private void show() {
        if (view != null) {
            return;
        }
        view = new MiniPhoneView(ctx, this);
        lp = new WindowManager.LayoutParams(Ui.dp(ctx, MiniPhoneView.WIDTH_DP), WindowManager.LayoutParams.WRAP_CONTENT,
                windowType,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL, PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        int x = Cfg.floatX(ctx);
        int y = Cfg.floatY(ctx);
        if (x < 0 || y < 0) {
            x = screenW(); // never moved: the right edge, a bit down (place() keeps it on the screen)
            y = screenH() / 6;
        }
        lp.x = x;
        lp.y = y;
        lp.setTitle("LinkMeter floating phone");
        try {
            wm.addView(view, lp);
        } catch (RuntimeException e) {
            view = null; // Android refused (the permission went): the next update stops the service
            return;
        }
        tablet.add(tabletListener); // the tablet's Bluetooth is listened to only while the card is up
        if (recentsCache != null) {
            view.setRecents(recentsCache, "");
        }
        if (contactsCache != null) {
            view.setContacts(contactsCache, "");
        }
        view.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (r - l != or - ol || b - t != ob - ot) {
                place(); // the card has its size (first layout) or the pad opened or closed: keep all of it on the screen
            }
        });
        ui.postDelayed(tick, 1000);
    }

    private void hide() {
        ui.removeCallbacks(tick);
        if (view == null) {
            return;
        }
        try {
            wm.removeView(view);
        } catch (RuntimeException ignored) {
            // it was not attached
        }
        view = null;
        if (trashOwner == 1) {
            trashOwner = 0;
            trash.hide();
        }
        phoneLiftedFrom = -1;
        armed = false;
        tablet.remove(tabletListener);
    }

    /** Puts the card where it is allowed to be: all of it on the screen. */
    private void place() {
        if (view == null) {
            return;
        }
        int w = view.getWidth() > 0 ? view.getWidth() : lp.width;
        int h = view.getHeight() > 0 ? view.getHeight() : Ui.dp(ctx, 110);
        int[] c = FloatRules.clamp(lp.x, lp.y, w, h, screenW(), screenH(), Ui.dp(ctx, 6));
        lp.x = c[0];
        lp.y = c[1];
        apply();
    }

    private void apply() {
        if (view == null) {
            return;
        }
        try {
            wm.updateViewLayout(view, lp);
        } catch (RuntimeException ignored) {
            // the view is going away
        }
    }

    // ------------------------------------------------------------------ the Host: what the user presses

    private void say(String text, boolean bad, long forMs) {
        if (stopped) {
            return;
        }
        message = text == null ? "" : text;
        messageBad = bad;
        ui.removeCallbacks(clearSay);
        if (forMs > 0 && !message.isEmpty()) {
            ui.postDelayed(clearSay, forMs);
        }
        update();
    }

    private void afterRequest(Calls.Result r, IOException e, String okSay) {
        String problem = e != null ? TextsTab.explain(e) : r != null && !r.ok ? r.why : "";
        if (!problem.isEmpty()) {
            say(problem, true, SAY_MS * 2);
        } else if (!okSay.isEmpty()) {
            say(okSay, false, SAY_MS);
        }
    }

    @Override
    public void answer() {
        watch.answer((r, e) -> afterRequest(r, e, ""));
    }

    @Override
    public void hangup() {
        watch.hangup((r, e) -> afterRequest(r, e, ""));
    }

    @Override
    public void dial(String number) {
        armed = false;
        watch.dial(number, (r, e) -> {
            afterRequest(r, e, "");
            if (r != null && r.ok && e == null && view != null) {
                view.clearTyped();
                view.setExpanded(false); // the call's own line takes over; the pad closes to leave the screen free
            }
        });
    }

    @Override
    public void warnHeadset() {
        armed = true;
        ui.removeCallbacks(disarm);
        ui.postDelayed(disarm, WARN_MS);
        say(FloatRules.headsetWarning(model.headsetName), false, WARN_MS);
    }

    @Override
    public void typedChanged() {
        armed = false;
        ui.removeCallbacks(disarm);
        if (!message.isEmpty()) {
            say("", false, 0);
        }
    }

    @Override
    public void phoneBluetooth() {
        if (phoneBusy || tabletBusy) {
            return;
        }
        if (model.headsetOnPhone) {
            phoneBusy = true;
            say(HandOverRules.working(HandOverRules.Step.DISCONNECT_PHONE, model.headsetName), false, 0);
            watch.headsetDisconnect((r, e) -> {
                phoneBusy = false;
                afterRequest(r, e, r != null && r.ok && !r.out.isEmpty() ? r.out : "");
                if (r != null && r.ok && e == null && r.out.isEmpty()) {
                    say("", false, 0);
                }
            });
            return;
        }
        // connecting it to the phone first lets go of this tablet (one connection at a time)
        phoneBusy = true;
        HeadsetHandOver.toPhone(ctx, watch, "", () -> !stopped, text -> say(text, false, 0), (ok, text, bad) -> {
            phoneBusy = false;
            say(text, bad, text.isEmpty() ? 0 : SAY_MS * 2);
        });
    }

    @Override
    public void tabletBluetooth() {
        if (tabletBusy || phoneBusy) {
            return;
        }
        final TabletHeadsetRules.Facts f = tablet.facts("", model.headsetName, model.headsetOnPhone);
        final TabletHeadsetRules.Dev d = TabletHeadsetRules.pick(f);
        if (!f.hasBluetooth) {
            say("This tablet has no Bluetooth.", true, SAY_MS);
            return;
        }
        if (!f.bluetoothOn) {
            tabletBusy = true;
            say("Switching the tablet's Bluetooth on…", false, 0);
            tablet.switchOn(ctx, () -> !stopped, way -> {
                tabletBusy = false;
                say(way == TabletHeadsetRules.Way.DONE ? "Bluetooth is on. Press again to connect the headset."
                        : way == TabletHeadsetRules.Way.ASKED ? "Android's Bluetooth list is open: switch Bluetooth on there."
                        : "The tablet would not switch Bluetooth on.", way == TabletHeadsetRules.Way.FAILED, SAY_MS * 2);
            });
            return;
        }
        if (d == null) {
            say(f.bonded.isEmpty() ? "No headset is paired with this tablet yet. Pair it in the list that opens."
                    : "Several devices are paired with this tablet: choose the headset in the app (Calls > headset).", false, SAY_MS * 2);
            if (f.bonded.isEmpty()) {
                TabletHeadset.openList(ctx);
            }
            return;
        }
        tabletBusy = true;
        if (d.connected) {
            say(HandOverRules.working(HandOverRules.Step.DISCONNECT_TABLET, d.name), false, 0);
            tablet.disconnect(ctx, d.addr, () -> !stopped, way -> {
                tabletBusy = false;
                say(TabletHeadsetRules.afterDisconnect(way, d.name), way == TabletHeadsetRules.Way.FAILED, SAY_MS * 2);
            });
            return;
        }
        // connecting it to this tablet first lets the phone go (one connection at a time)
        HeadsetHandOver.toTablet(ctx, watch, () -> !stopped, text -> say(text, false, 0), (ok, text, bad) -> {
            tabletBusy = false;
            say(text, bad, text.isEmpty() ? 0 : SAY_MS * 2);
        });
    }

    @Override
    public void volumeStep(int by) {
        VolumeRules.Row row = model.volume;
        if (!row.enabled) {
            if (!row.why.isEmpty()) {
                say(row.why, true, SAY_MS * 2); // a dimmed button says why instead of nothing
            }
            return;
        }
        if (volPending >= 3) {
            return; // three are on their way: the phone does them in turn
        }
        volPending++;
        update();
        watch.volume(model.volumeStream, by, (r, e) -> {
            volPending--;
            afterRequest(r, e, ""); // the bars show a step that worked; only a refusal is said
            update();
        });
    }

    @Override
    public void volumeSwitch() {
        volChosen = VolumeRules.other(model.volumeStream);
        update();
    }

    @Override
    public void needRecents(boolean force) {
        final long now = SystemClock.elapsedRealtime();
        if (!force && recentsCache != null && now - recentsAt < RECENTS_FRESH_MS) {
            if (view != null) {
                view.setRecents(recentsCache, "");
            }
            return;
        }
        watch.fetch(rc -> rc.log(60, 0), (list, e) -> {
            if (list != null) {
                recentsCache = list;
                recentsAt = SystemClock.elapsedRealtime();
            }
            if (view != null) {
                view.setRecents(list, e == null ? "" : TextsTab.explain(e));
            }
        });
    }

    @Override
    public void needContacts(boolean force) {
        final long now = SystemClock.elapsedRealtime();
        if (!force && contactsCache != null && now - contactsAt < CONTACTS_FRESH_MS) {
            if (view != null) {
                view.setContacts(contactsCache, "");
            }
            return;
        }
        watch.fetch(rc -> rc.contacts("", CallApi.MAX_CONTACTS), (list, e) -> {
            if (list != null) {
                contactsCache = list;
                contactsAt = SystemClock.elapsedRealtime();
            }
            if (view != null) {
                view.setContacts(list, e == null ? "" : TextsTab.explain(e));
            }
        });
    }

    @Override
    public void openTexts(String number) {
        textOpen = true;
        if (texts == null) {
            texts = new MiniTexts(ctx, () -> {
                if (textView != null) {
                    textView.bind();
                }
            });
        }
        texts.open(number == null ? "" : number);
        syncText();
        ui.post(this::update); // round 75 (F32): an open texting card is also a reason to listen to the phone and to keep the service on
    }

    @Override
    public void wantKeyboard(boolean on) {
        phoneLiftedFrom = keyboardFor(view, lp, on, phoneLiftedFrom);
    }

    @Override
    public void dragBy(int dx, int dy) {
        if (view == null) {
            return;
        }
        lp.x += dx;
        lp.y += dy;
        int[] c = FloatRules.clamp(lp.x, lp.y, view.getWidth(), Math.min(view.getHeight(), headerPx()), screenW(), screenH(), 0);
        lp.x = c[0];
        lp.y = c[1];
        apply();
        trashOwner = 1;
        trash.show();
        trash.setHot(trash.isOver(lp.x, lp.y, view.getWidth(), headerPx()));
    }

    @Override
    public void dragEnd() {
        if (view == null) {
            trash.hide();
            return;
        }
        boolean drop = trash.hot() && trash.isOver(lp.x, lp.y, view.getWidth(), headerPx());
        trash.hide();
        if (drop) {
            closed(); // let go over the big X: the same as the cross (a call that is on goes on; only the card goes)
            return;
        }
        int[] c = FloatRules.snap(lp.x, lp.y, view.getWidth(), view.getHeight(), screenW(), screenH(), Ui.dp(ctx, 6));
        lp.x = c[0];
        lp.y = c[1];
        apply();
        Cfg.setFloatPos(ctx, lp.x, lp.y);
    }

    @Override
    public void sizeChanged(boolean expanded) {
        ui.post(this::update); // an open pad keeps the card up; a closed one lets it go when nothing else holds it
    }

    @Override
    public void closed() {
        pinned = false;
        endedAt = 0;
        dismissed = !lastCall.isEmpty(); // a call is on: only the card goes away, the call stays; it comes back with the next call
        if (view != null) {
            view.setExpanded(false); // an open pad would keep it on the screen
        }
        update();
    }

    // ------------------------------------------------------------------ the small texting card (its own window)

    /** Shows or hides the texting card to match what the user has open and where LinkMeter's own screens are. */
    private void syncText() {
        boolean want = FloatRules.textVisible(FloatingPhone.canShow(ctx), FloatingPhone.appInFront(), textOpen);
        if (want) {
            showText();
            if (textView != null) {
                textView.bind();
            }
            if (texts != null) {
                // round 55 (T1): the card's waiting request only while the screen is on; start() asks for the list at once when it begins again
                if (FloatServiceRules.textWatch(textView != null, lit)) {
                    texts.start();
                } else {
                    texts.stop();
                }
            }
        } else {
            hideText();
        }
    }

    private final MiniTextView.Host textHost = new MiniTextView.Host() {
        @Override
        public void wantKeyboard(boolean on) {
            textLiftedFrom = keyboardFor(textView, textLp, on, textLiftedFrom);
        }

        @Override
        public void dragBy(int dx, int dy) {
            if (textView == null) {
                return;
            }
            textLp.x += dx;
            textLp.y += dy;
            int[] c = FloatRules.clamp(textLp.x, textLp.y, textView.getWidth(), Math.min(textView.getHeight(), headerPx()), screenW(), screenH(), 0);
            textLp.x = c[0];
            textLp.y = c[1];
            applyText();
            trashOwner = 2;
            trash.show();
            trash.setHot(trash.isOver(textLp.x, textLp.y, textView.getWidth(), headerPx()));
        }

        @Override
        public void dragEnd() {
            if (textView == null) {
                trash.hide();
                return;
            }
            boolean drop = trash.hot() && trash.isOver(textLp.x, textLp.y, textView.getWidth(), headerPx());
            trash.hide();
            if (drop) {
                closed();
                return;
            }
            int[] c = FloatRules.snap(textLp.x, textLp.y, textView.getWidth(), textView.getHeight(), screenW(), screenH(), Ui.dp(ctx, 6));
            textLp.x = c[0];
            textLp.y = c[1];
            applyText();
            Cfg.setFloatTextPos(ctx, textLp.x, textLp.y);
        }

        @Override
        public void closed() {
            textOpen = false;
            if (textView != null) {
                textView.reset();
            }
            syncText();
            ui.post(FloatingPhoneController.this::update); // round 75 (F32): the listening and the service may end with it
        }

        @Override
        public void callNumber(String number) {
            // the phone card takes the number: its green button calls it, with the same guard and the same warning about the headset
            pinned = true;
            dismissed = false;
            updatePhone();
            if (view != null) {
                view.prefill(number);
            }
        }

        @Override
        public void sizeChanged() {
            ui.post(FloatingPhoneController.this::placeText);
        }
    };

    private void showText() {
        if (textView != null || texts == null) {
            return;
        }
        textView = new MiniTextView(ctx, textHost, texts);
        textLp = new WindowManager.LayoutParams(Ui.dp(ctx, MiniTextView.WIDTH_DP), WindowManager.LayoutParams.WRAP_CONTENT, windowType,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL, PixelFormat.TRANSLUCENT);
        textLp.gravity = Gravity.TOP | Gravity.START;
        int x = Cfg.floatTextX(ctx);
        int y = Cfg.floatTextY(ctx);
        if (x < 0 || y < 0) {
            // never moved: to the left of the phone card (or the left edge), at the same height
            int w = Ui.dp(ctx, MiniTextView.WIDTH_DP);
            x = lp != null ? lp.x - w - Ui.dp(ctx, 8) : Ui.dp(ctx, 8);
            y = lp != null ? lp.y : screenH() / 8;
        }
        textLp.x = x;
        textLp.y = y;
        textLp.setTitle("LinkMeter floating texts");
        try {
            wm.addView(textView, textLp);
        } catch (RuntimeException e) {
            textView = null; // Android refused (the permission went): the next update stops the host
            return;
        }
        textView.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (r - l != or - ol || b - t != ob - ot) {
                placeText(); // the card has its size (first layout) or another screen of it is on: keep all of it on the screen
            }
        });
        // (its waiting request is started by syncText, the only caller, and only while the tablet's screen is on: round 55, T1)
    }

    private void hideText() {
        if (texts != null) {
            texts.stop();
        }
        if (textView == null) {
            return;
        }
        textView.reset();
        try {
            wm.removeView(textView);
        } catch (RuntimeException ignored) {
            // it was not attached
        }
        textView = null;
        if (trashOwner == 2) {
            trashOwner = 0;
            trash.hide();
        }
        textLiftedFrom = -1;
    }

    private void placeText() {
        if (textView == null) {
            return;
        }
        int w = textView.getWidth() > 0 ? textView.getWidth() : textLp.width;
        int h = textView.getHeight() > 0 ? textView.getHeight() : Ui.dp(ctx, 200);
        int[] c = FloatRules.clamp(textLp.x, textLp.y, w, h, screenW(), screenH(), Ui.dp(ctx, 6));
        textLp.x = c[0];
        textLp.y = c[1];
        applyText();
    }

    private void applyText() {
        if (textView == null) {
            return;
        }
        try {
            wm.updateViewLayout(textView, textLp);
        } catch (RuntimeException ignored) {
            // the view is going away
        }
    }

    /**
     * A card's window may take Android's keyboard only while somebody types in a box of it: until then it is a window that never takes
     * focus (so it cannot steal the typing of the app under it). While the keyboard is up the card is lifted to the top of the screen, so
     * the keyboard cannot cover it, and it hears the touches outside it (they end the typing). Returns where the card was before it was
     * lifted (to put it back), or -1.
     */
    private int keyboardFor(View v, WindowManager.LayoutParams l, boolean on, int liftedFrom) {
        if (v == null || l == null) {
            return -1;
        }
        int back = liftedFrom;
        if (on) {
            l.flags &= ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
            l.flags |= WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH;
            l.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN | WindowManager.LayoutParams.SOFT_INPUT_STATE_UNCHANGED;
            if (back < 0) {
                back = l.y;
            }
            l.y = Ui.dp(ctx, 8);
        } else {
            l.flags |= WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
            l.flags &= ~WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH;
            if (back >= 0) {
                l.y = back;
                back = -1;
            }
        }
        try {
            wm.updateViewLayout(v, l);
        } catch (RuntimeException ignored) {
            // the view is going away
        }
        return back;
    }
}
