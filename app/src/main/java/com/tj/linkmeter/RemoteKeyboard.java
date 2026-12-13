package com.tj.linkmeter;

import android.graphics.Matrix;
import android.inputmethodservice.InputMethodService;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.CursorAnchorInfo;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Phone only: the phone's keyboard while one of its apps is shown on the tablet (Run app). {@link AppSession} makes it the phone's
 * keyboard when the app is asked for (option "Open the tablet's keyboard by itself", ?kb=1) and puts the user's own keyboard back
 * a few seconds after the app ends (and at the next start of the service after a cut-off).
 *
 * It shows NOTHING on the phone (its keyboard is zero pixels tall). What it does:
 * - when the app asks for the keyboard (a tap in a text field, exactly as it would ask the phone's own keyboard), the tablet is told at
 *   once, with the kind of field, on the touch connection: "ime s type options" ({@link RemoteField}); the tablet opens its own
 *   keyboard, with the same keys (digits, e-mail, the field's Search / Send button). When the app lets the keyboard go: "ime h".
 * - where the field's cursor is ("ime c x top bottom", in the app display's pixels), so the tablet keeps that place above its keyboard.
 * - what the tablet types goes straight into the field (InputConnection.commitText): any character, emoji and accents included (the
 *   old way, key presses from the phone's key map, dropped every character the map has no key for), in order with Backspace and the
 *   arrow keys; Enter does the field's own action.
 *
 * Safety: if it is ever asked to show while no app is shown on the tablet (a cut-off left it the phone's keyboard), it switches the
 * phone back to the user's own keyboard by itself, so the phone is never left without a keyboard. * and # are never typed (TypingFilter,
 * checked by Screen before it gets here).
 */
public final class RemoteKeyboard extends InputMethodService {
    /** Gets the keyboard lines (one per connection of a tablet that asked for them). */
    interface Listener {
        void line(String line);
    }

    private static final CopyOnWriteArrayList<Listener> LISTENERS = new CopyOnWriteArrayList<>();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static volatile RemoteKeyboard live;
    /** A field is open (an app's text field has the phone's keyboard connection). */
    private static volatile boolean inputOn;
    /** That field's input type and options (0: it wants key presses, not text). */
    private static volatile int fieldType;
    private static volatile int fieldOptions;
    /** The last show / hide line, for a tablet that connects while a field is open. */
    private static volatile String lastState = RemoteField.HIDE;

    // counts for the Probe
    private static volatile int shows;
    private static volatile int hides;
    private static volatile int typed;
    private static volatile int leftBySelf;

    private int lastCaretTop = Integer.MIN_VALUE;
    private int lastCaretBottom = Integer.MIN_VALUE;
    private long lastCaretAt;

    static void listen(Listener l) {
        LISTENERS.add(l);
        if (live != null) {
            l.line(lastState);
        }
    }

    static void unlisten(Listener l) {
        LISTENERS.remove(l);
    }

    private static void emit(String line) {
        for (Listener l : LISTENERS) {
            try {
                l.line(line);
            } catch (RuntimeException ignored) {
                // that connection is going away
            }
        }
    }

    /** One line for the Probe. */
    static String report() {
        return "Tablet keyboard on the phone: " + (live == null ? "not running" : "running")
                + (AppSession.keyboardOn() ? ", the phone's keyboard now" : ", not the phone's keyboard now")
                + "; asked to show " + shows + "x, let go " + hides + "x, typed into a field " + typed + "x"
                + (leftBySelf > 0 ? ", switched back to your keyboard by itself " + leftBySelf + "x" : "")
                + "; tablets listening " + LISTENERS.size();
    }

    /** True when the tablet's typing can go straight into the app's text field (else Screen sends key presses as before). */
    static boolean canType() {
        return live != null && inputOn && fieldType != 0 && AppSession.keyboardOn();
    }

    /** Text from the tablet (already without * and #). Call only after {@link #canType}. */
    static void text(final String s) {
        MAIN.post(() -> {
            RemoteKeyboard k = live;
            InputConnection ic = k == null ? null : k.getCurrentInputConnection();
            if (ic != null && !s.isEmpty()) {
                ic.commitText(s, 1);
                typed++;
            }
        });
    }

    /** True for the keys this keyboard types into the field itself (editing keys and Enter); the rest stay key presses. */
    static boolean ownsKey(int code) {
        switch (code) {
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_DEL:
            case KeyEvent.KEYCODE_FORWARD_DEL:
            case KeyEvent.KEYCODE_TAB:
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_DPAD_DOWN:
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_MOVE_HOME:
            case KeyEvent.KEYCODE_MOVE_END:
            case KeyEvent.KEYCODE_PAGE_UP:
            case KeyEvent.KEYCODE_PAGE_DOWN:
                return true;
            default:
                return false;
        }
    }

    /** One key from the tablet. Call only after {@link #canType} and {@link #ownsKey}. */
    static void key(final int code) {
        key(code, false);
    }

    /**
     * Round 40 (M4 of docs/REVIEW_v0.2.279.md, Gemini B2, Mica A2): shifted is the tablet keyboard's Enter ("k 66 s", a NEW line). It used to
     * be dropped here, so a chat box that declares a Send action sent the message instead of starting a new line. Now a shifted Enter in a
     * field of several lines always types a new line (RemoteField.enterShifted); a single-line field still does its action (a search
     * still searches). A plain Enter (the bar's Enter) is unchanged: the field's own action.
     */
    static void key(final int code, final boolean shifted) {
        MAIN.post(() -> {
            RemoteKeyboard k = live;
            InputConnection ic = k == null ? null : k.getCurrentInputConnection();
            if (ic == null) {
                return;
            }
            if (code == KeyEvent.KEYCODE_ENTER) {
                int what = shifted ? RemoteField.enterShifted(fieldType, fieldOptions) : RemoteField.enter(fieldType, fieldOptions);
                if (what == RemoteField.ENTER_NEWLINE) {
                    ic.commitText("\n", 1);
                    return;
                }
                if (what > 0) {
                    ic.performEditorAction(what); // Search, Send, Go, Next, Done: what the field's own button does
                    return;
                }
            }
            if ((code == KeyEvent.KEYCODE_DEL || code == KeyEvent.KEYCODE_FORWARD_DEL) && android.text.TextUtils.isEmpty(ic.getSelectedText(0))
                    && fieldEdits(ic, code == KeyEvent.KEYCODE_DEL)) {
                // Round 43 (Tj: "the keyboard autocorrect doesn't work correctly"): a correction from the tablet's keyboard reaches the phone
                // as Backspaces and then the corrected word (TypingMirror). A Backspace sent as a key press goes through the app's queue of
                // key presses while the word goes straight into the field, so the word could land first and the Backspaces then ate its
                // end ("teh" corrected to "the " became "teht"). Deleting through the field itself keeps the order the tablet sent. A
                // selection is still erased by the key, as before (the field's own delete leaves a selection alone).
                boolean before = code == KeyEvent.KEYCODE_DEL;
                if (Build.VERSION.SDK_INT >= 24) {
                    ic.deleteSurroundingTextInCodePoints(before ? 1 : 0, before ? 0 : 1);
                } else {
                    ic.deleteSurroundingText(before ? 1 : 0, before ? 0 : 1);
                }
                return;
            }
            k.sendDownUpKeyEvents(code);
        });
    }

    /**
     * Pre-release R4: a delete goes through the field only when it is a real text field (not a terminal or game view, input type
     * "none") and there is a character on that side of the cursor. Otherwise it stays a key press, as before: an empty code box steps
     * back to the previous box, a chip field removes its last chip, and views that read only key presses still get one.
     */
    private static boolean fieldEdits(InputConnection ic, boolean before) {
        if ((fieldType & android.text.InputType.TYPE_MASK_CLASS) == android.text.InputType.TYPE_NULL) {
            return false;
        }
        CharSequence side = before ? ic.getTextBeforeCursor(1, 0) : ic.getTextAfterCursor(1, 0);
        return side != null && side.length() > 0;
    }

    // ------------------------------------------------------------ the keyboard service

    @Override
    public void onCreate() {
        super.onCreate();
        live = this;
    }

    @Override
    public void onDestroy() {
        if (live == this) {
            live = null;
            inputOn = false;
            lastState = RemoteField.HIDE; // round 40 (Gemini B6): a keyboard started again never replays a "show" of the one before
        }
        super.onDestroy();
    }

    @Override
    public View onCreateInputView() {
        return new View(this); // zero pixels tall: nothing is shown on the phone
    }

    @Override
    public boolean onEvaluateFullscreenMode() {
        return false;
    }

    @Override
    public boolean onEvaluateInputViewShown() {
        return true; // also with a hardware keyboard on the phone: the "keyboard" that shows is the tablet's
    }

    @Override
    public void onStartInput(EditorInfo attribute, boolean restarting) {
        super.onStartInput(attribute, restarting);
        inputOn = true;
        fieldType = attribute == null ? 0 : attribute.inputType;
        fieldOptions = attribute == null ? 0 : attribute.imeOptions;
    }

    @Override
    public void onFinishInput() {
        super.onFinishInput();
        inputOn = false;
    }

    @Override
    public boolean onShowInputRequested(int flags, boolean configChange) {
        if (!AppSession.keyboardOn() || !AppSession.active()) {
            // round 40 (Gemini B6): also in the seconds after the last app closed (its settings go back 5 s later): a field on the phone's
            // own screen then gets the user's own keyboard at once, not an invisible one
            leave();
            return false;
        }
        shows++;
        lastState = RemoteField.showLine(fieldType, fieldOptions);
        emit(lastState);
        return true;
    }

    @Override
    public void onStartInputView(EditorInfo info, boolean restarting) {
        super.onStartInputView(info, restarting);
        if (info != null && (info.inputType != fieldType || info.imeOptions != fieldOptions)) {
            fieldType = info.inputType;
            fieldOptions = info.imeOptions;
            if (!RemoteField.HIDE.equals(lastState)) {
                // round 40 (Gemini B6): the field said more about itself now than at onStartInput (some apps and web pages do): the tablet's
                // keyboard is told again, so it shows the right layout and Enter
                lastState = RemoteField.showLine(fieldType, fieldOptions);
                emit(lastState);
            }
        }
        lastCaretTop = Integer.MIN_VALUE;
        lastCaretBottom = Integer.MIN_VALUE;
        InputConnection ic = getCurrentInputConnection();
        if (ic != null) {
            try {
                // where the cursor is now and every time it moves (a field that scrolls, a page that moves)
                ic.requestCursorUpdates(InputConnection.CURSOR_UPDATE_IMMEDIATE | InputConnection.CURSOR_UPDATE_MONITOR);
            } catch (RuntimeException ignored) {
                // the tablet then keeps the place that was tapped above its keyboard
            }
        }
    }

    @Override
    public void onWindowHidden() {
        super.onWindowHidden();
        hides++;
        lastState = RemoteField.HIDE;
        emit(lastState);
    }

    @Override
    public void onUpdateCursorAnchorInfo(CursorAnchorInfo info) {
        if (info == null || Float.isNaN(info.getInsertionMarkerHorizontal())) {
            return;
        }
        float[] p = {info.getInsertionMarkerHorizontal(), info.getInsertionMarkerTop(), info.getInsertionMarkerHorizontal(),
                info.getInsertionMarkerBottom()};
        Matrix m = info.getMatrix(); // the field's coordinates -> the display's
        if (m != null) {
            m.mapPoints(p);
        }
        int x = Math.round(p[0]);
        int top = Math.round(Math.min(p[1], p[3]));
        int bottom = Math.round(Math.max(p[1], p[3]));
        long now = SystemClock.elapsedRealtime();
        // a few pixels or a few hundredths of a second are not worth a line (a typed letter moves the cursor sideways only)
        if (Math.abs(top - lastCaretTop) < 4 && Math.abs(bottom - lastCaretBottom) < 4 && now - lastCaretAt < 2000) {
            return;
        }
        lastCaretTop = top;
        lastCaretBottom = bottom;
        lastCaretAt = now;
        emit(RemoteField.caretLine(x, top, bottom));
    }

    /** Back to the user's own keyboard (the one AppSession saved), when this one is asked to show with no app on the tablet. */
    private void leave() {
        String orig = AppSession.origKeyboard(this);
        if (orig == null || orig.isEmpty()) {
            return;
        }
        try {
            switchInputMethod(orig);
            leftBySelf++;
        } catch (RuntimeException e) {
            // AppSession.recover puts it back at the next start of the service
        }
    }
}
