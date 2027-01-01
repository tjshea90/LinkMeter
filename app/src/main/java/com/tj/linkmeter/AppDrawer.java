package com.tj.linkmeter;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Round 42 (G2 of the v0.2.279 Gemini review, the icon grid deferred since round 39): the Run app's app drawer. A launcher-style grid of the
 * phone's apps with their icons, a search box, and a row of the apps opened from the tablet (tap to go back to one, x to close it on the
 * phone, Close all for the rest). It replaces the plain text pop-ups of the first pick, Home and Recents.
 *
 * In the Run app it is a view INSIDE the Run app's window, not a dialog: a dialog took the window's focus, and after 30 s without focus the
 * Run app paused itself. Built for the low-end tablet: one GridView that reuses its cells, icons fetched once per app version from the phone
 * (GET /screen/appicon) and kept in memory and on disk by Thumbs (newest request first, two workers), a letter in a circle until an icon
 * arrives or when the phone is too old to send icons. The search is DrawerModel's (pure Java, tested).
 */
final class AppDrawer extends FrameLayout {
    /** What the drawer's taps do; called on the main thread. */
    interface Host {
        /** An app was tapped (grid or the row of opened apps). */
        void open(DrawerModel.App app);

        /** The x on an opened app, or Close all (several): close them on the phone. */
        void closeOnPhone(List<DrawerModel.App> apps);

        /** The drawer's own close button (or Back) closed it without a choice. */
        void dismissed();

        /** The app marked "shown now" was tapped (the drawer is closed already): back to it. */
        default void current(DrawerModel.App a) {
            dismissed();
        }
    }

    private final Host host;
    private final Thumbs thumbs;
    private final Thumbs.Loader icons;
    private final int iconPx;
    private final EditText search;
    private final TextView title;
    private final LinearLayout openedBox;
    private final LinearLayout chips;
    private final GridView grid;
    private final TextView empty;
    private final Adapter adapter = new Adapter();
    /** Pre-release R4: the letter stand-ins, made once per app and size (not on every redraw of the grid). */
    private final java.util.HashMap<String, Drawable> letters = new java.util.HashMap<>();
    private DrawerModel model;
    private boolean phoneIcons;
    private boolean canClose = true;

    AppDrawer(Context c, Host host) {
        super(c);
        this.host = host;
        this.thumbs = Thumbs.get(c);
        this.iconPx = Ui.dp(c, 48);
        final Context app = c.getApplicationContext();
        // the phone's address and the pairing are read at each fetch (the hotspot can give the phone a new address)
        this.icons = thumbs.bytes((path, px) -> fetch(Net.phoneHost(app), Cfg.token(app), path, px), ".png", true);
        setBackgroundColor(Look.FLOAT);
        setClickable(true); // nothing under the drawer (the app's picture) gets a touch while it is open
        setFocusable(true);
        setFocusableInTouchMode(true);

        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(c, 12);
        col.setPadding(pad, pad, pad, 0);
        addView(col, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // the top line: what the drawer is for, the search box, and a button that closes it
        LinearLayout top = new LinearLayout(c);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        title = Ui.text(c, "", 16, Ui.FG, true);
        title.setPadding(0, 0, Ui.dp(c, 12), 0);
        top.addView(title, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        search = new EditText(c);
        search.setHint("Search the phone's apps");
        search.setSingleLine(true);
        search.setTextColor(Ui.FG);
        search.setHintTextColor(Ui.DIM);
        search.setTextSize(15);
        search.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_EXTRACT_UI | EditorInfo.IME_FLAG_NO_FULLSCREEN);
        search.setBackground(Look.outlined(c, Ui.CARD_HI, Look.EDGE, Ui.dp(c, 20)));
        search.setPadding(Ui.dp(c, 16), Ui.dp(c, 8), Ui.dp(c, 16), Ui.dp(c, 8));
        top.addView(search, new LinearLayout.LayoutParams(0, Ui.dp(c, 44), 1f));
        TextView close = Ui.text(c, "Close", 15, Ui.FG, true);
        close.setGravity(Gravity.CENTER);
        close.setPadding(Ui.dp(c, 16), 0, Ui.dp(c, 16), 0);
        close.setBackground(pressable(c, 0x00000000));
        close.setOnClickListener(v -> {
            hide();
            this.host.dismissed();
        });
        top.addView(close, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(c, 44)));
        col.addView(top, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // the apps opened from the tablet (the recent ones still on the phone): back to one with a tap, closed on the phone with its x
        openedBox = new LinearLayout(c);
        openedBox.setOrientation(LinearLayout.VERTICAL);
        openedBox.setPadding(0, Ui.dp(c, 10), 0, 0);
        TextView ot = Ui.text(c, "Opened from the tablet", 12, Ui.DIM, true);
        openedBox.addView(ot);
        HorizontalScrollView hs = new HorizontalScrollView(c);
        hs.setHorizontalScrollBarEnabled(false);
        chips = new LinearLayout(c);
        chips.setOrientation(LinearLayout.HORIZONTAL);
        chips.setPadding(0, Ui.dp(c, 6), 0, 0);
        hs.addView(chips);
        openedBox.addView(hs, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        col.addView(openedBox, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        FrameLayout gridBox = new FrameLayout(c);
        grid = new GridView(c);
        grid.setNumColumns(GridView.AUTO_FIT);
        grid.setColumnWidth(Ui.dp(c, 92));
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setVerticalSpacing(Ui.dp(c, 4));
        grid.setFastScrollEnabled(true);
        grid.setSelector(new ColorDrawable(0x00000000)); // each cell draws its own press
        grid.setClipToPadding(false);
        grid.setPadding(0, Ui.dp(c, 10), 0, Ui.dp(c, 12));
        grid.setAdapter(adapter);
        grid.setOnItemClickListener((parent, v, pos, id) -> {
            DrawerModel.App a = adapter.get(pos);
            if (a != null) {
                choose(a);
            }
        });
        gridBox.addView(grid, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        empty = Ui.text(c, "", 14, Ui.DIM, false);
        empty.setGravity(Gravity.CENTER);
        gridBox.addView(empty, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(c, 120), Gravity.TOP));
        col.addView(gridBox, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        search.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int st, int cn, int af) {
            }

            @Override
            public void onTextChanged(CharSequence s, int st, int bf, int cn) {
                refill();
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });
        search.setOnEditorActionListener((v, actionId, e) -> {
            // Done on the keyboard with exactly one match opens it (as a launcher does); otherwise it only closes the keyboard
            if (adapter.getCount() == 1) {
                choose(adapter.get(0));
                return true;
            }
            hideKeyboard();
            return true;
        });
    }

    /** The phone's app list ({"apps":[{"n","p","u"}],"ic":1}) as the drawer's model; current is the app shown now (none at the first pick). */
    static DrawerModel model(JSONObject json, String current, List<String[]> recent, String realWords) {
        JSONArray arr = json == null ? null : json.optJSONArray("apps");
        int n = arr == null ? 0 : arr.length();
        String[] labels = new String[n];
        String[] pkgs = new String[n];
        long[] updated = new long[n];
        boolean[] real = new boolean[n];
        List<String> words = RealScreenRules.words(realWords);
        for (int i = 0; i < n; i++) {
            JSONObject o = arr.optJSONObject(i);
            labels[i] = o == null ? "" : o.optString("n");
            pkgs[i] = o == null ? "" : o.optString("p");
            updated[i] = o == null ? 0 : o.optLong("u", 0);
            // an app that stays on the phone's own screen says so (Options > Apps that stay on the phone's own screen)
            real[i] = !pkgs[i].isEmpty() && RealScreenRules.staysBy(pkgs[i], labels[i], words);
        }
        return new DrawerModel(labels, pkgs, updated, real, recent, current);
    }

    /** Shows the drawer with this list. phoneIcons: the phone answers /screen/appicon ("ic":1). canClose: the x and Close all are offered. */
    void set(String heading, DrawerModel m, boolean phoneIcons, boolean canClose) {
        title.setText(heading);
        title.setVisibility(TextUtils.isEmpty(heading) ? View.GONE : View.VISIBLE);
        this.model = m;
        this.phoneIcons = phoneIcons;
        this.canClose = canClose;
        fillChips();
        refill();
    }

    /** The list changed (an app was closed, a fresh list came): the search typed so far stays. */
    void update(DrawerModel m, boolean phoneIcons) {
        this.model = m;
        this.phoneIcons = phoneIcons;
        fillChips();
        refill();
    }

    DrawerModel model() {
        return model;
    }

    boolean showing() {
        return getVisibility() == View.VISIBLE && getParent() != null;
    }

    /** Opens it fresh: an empty search, the top of the list. The keyboard is NOT opened by itself (a tap on the search box opens it). */
    void reveal() {
        search.setText("");
        grid.setSelection(0);
        setVisibility(View.VISIBLE);
        requestFocus();
    }

    void hide() {
        hideKeyboard();
        search.clearFocus();
        setVisibility(View.GONE);
    }

    /** Room at the bottom for the tablet's keyboard (px), so the last row of the grid is not under it. */
    void keyboard(int px) {
        setPadding(0, 0, 0, Math.max(0, px));
    }

    private void choose(DrawerModel.App a) {
        hide();
        host.open(a);
    }

    private void hideKeyboard() {
        InputMethodManager imm = (InputMethodManager) getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null && search.getWindowToken() != null) {
            imm.hideSoftInputFromWindow(search.getWindowToken(), 0);
        }
    }

    private void refill() {
        if (model == null) {
            adapter.set(new ArrayList<>());
            empty.setText("Asking the phone for its apps…");
            empty.setVisibility(View.VISIBLE);
            return;
        }
        List<DrawerModel.App> l = model.search(search.getText().toString());
        adapter.set(l);
        if (l.isEmpty()) {
            empty.setText(model.all().isEmpty() ? "The phone sent no apps." : "No app matches that.");
            empty.setVisibility(View.VISIBLE);
        } else {
            empty.setVisibility(View.GONE);
        }
    }

    private void fillChips() {
        chips.removeAllViews();
        Context c = getContext();
        DrawerModel m = model;
        List<DrawerModel.App> opened = m == null ? new ArrayList<>() : m.opened();
        DrawerModel.App cur = m == null || m.current() == null ? null : m.find(m.current());
        if (cur != null) {
            chips.addView(chip(c, cur, true));
        }
        for (DrawerModel.App a : opened) {
            chips.addView(chip(c, a, false));
        }
        if (canClose && opened.size() > 1) {
            TextView all = Ui.text(c, "Close all", 13, Ui.FG, true);
            all.setGravity(Gravity.CENTER);
            all.setPadding(Ui.dp(c, 14), 0, Ui.dp(c, 14), 0);
            all.setBackground(pressable(c, Ui.CARD));
            all.setContentDescription("Close all the apps opened from the tablet except the one shown now");
            final List<DrawerModel.App> them = new ArrayList<>(opened);
            // two taps, so one stray tap does not close several apps (and what was open in them): the first one says what the second does
            final Runnable undo = () -> all.setText("Close all");
            all.setOnClickListener(v -> {
                if ("Close all".contentEquals(all.getText())) {
                    all.setText("Tap again to close " + them.size());
                    all.postDelayed(undo, 3000);
                } else {
                    all.removeCallbacks(undo);
                    all.setText("Close all");
                    host.closeOnPhone(them);
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(c, 44));
            lp.setMarginStart(Ui.dp(c, 4));
            chips.addView(all, lp);
        }
        openedBox.setVisibility(cur == null && opened.isEmpty() ? View.GONE : View.VISIBLE);
    }

    /** One opened app: icon and name (tap: go back to it), and an x that closes it on the phone (not on the app shown now). */
    private View chip(Context c, final DrawerModel.App a, boolean current) {
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(pressable(c, current ? Ui.CARD_HI : Ui.CARD));
        row.setPadding(Ui.dp(c, 8), 0, current || !canClose ? Ui.dp(c, 12) : 0, 0);
        ImageView iv = new ImageView(c);
        int small = Ui.dp(c, 28);
        bindIcon(iv, a, small);
        row.addView(iv, new LinearLayout.LayoutParams(small, small));
        TextView t = Ui.text(c, current ? a.label + " (shown now)" : a.label, 13, Ui.FG, current);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setMaxWidth(Ui.dp(c, 180));
        t.setPadding(Ui.dp(c, 8), 0, 0, 0);
        row.addView(t);
        if (!current) {
            row.setOnClickListener(v -> choose(a));
            if (canClose) {
                TextView x = Ui.text(c, "×", 20, Ui.DIM, false);
                x.setGravity(Gravity.CENTER);
                x.setContentDescription("Close " + a.label + " on the phone");
                x.setBackground(pressable(c, 0x00000000));
                x.setOnClickListener(v -> {
                    List<DrawerModel.App> one = new ArrayList<>();
                    one.add(a);
                    host.closeOnPhone(one);
                });
                row.addView(x, new LinearLayout.LayoutParams(Ui.dp(c, 44), Ui.dp(c, 44)));
            }
        } else {
            row.setOnClickListener(v -> {
                hide();
                host.current(a); // the app shown now: back to it
            });
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(c, 44));
        lp.setMarginEnd(Ui.dp(c, 6));
        row.setLayoutParams(lp);
        return row;
    }

    /** A letter in a circle now, the phone's icon when it comes (from memory at once, else from disk or the phone in the background). */
    private void bindIcon(ImageView iv, DrawerModel.App a, int px) {
        if (phoneIcons) {
            // round 44 (Gemini E3): an icon already in memory is shown at once, with no letter drawn first (one draw, no flash on scroll)
            String key = DrawerModel.iconKey(a.pkg, a.updated, iconPx);
            android.graphics.Bitmap hit = thumbs.peek(key);
            if (hit != null) {
                iv.setTag(key);
                iv.setImageBitmap(hit);
                return;
            }
        }
        String lk = px + "|" + a.pkg;
        Drawable letter = letters.get(lk);
        if (letter == null) {
            if (letters.size() > 600) {
                letters.clear();
            }
            letter = new LetterIcon(DrawerModel.initial(a.label), a.pkg.hashCode());
            letters.put(lk, letter);
        }
        iv.setImageDrawable(letter);
        if (!phoneIcons) {
            iv.setTag(null);
            return;
        }
        // every icon is fetched at the grid's size and shown smaller where needed: one copy per app on disk and in memory
        thumbs.load(iv, DrawerModel.iconKey(a.pkg, a.updated, iconPx), a.pkg, null, iconPx, icons);
    }

    /** One icon from the phone: GET /screen/appicon (a PNG at most a few KB); null when the phone has none for it. */
    private static byte[] fetch(String phone, String token, String pkg, int px) throws IOException {
        if (phone == null || phone.isEmpty()) {
            throw new IOException("no phone address");
        }
        Client.Stream st = Client.get(phone, "/screen/appicon?p=" + Http.enc(pkg) + "&px=" + px, token, 3000, 8000);
        try {
            if (st.code == 404) {
                return null; // gone from the phone: a letter stays
            }
            if (st.code != 200) {
                throw new IOException("the phone answered " + st.code); // busy or resting: asked again next time
            }
            ByteArrayOutputStream bo = new ByteArrayOutputStream(4096);
            byte[] b = new byte[4096];
            int n;
            while ((n = st.in.read(b)) > 0) {
                bo.write(b, 0, n);
                if (bo.size() > 256 * 1024) {
                    return null;
                }
            }
            return bo.toByteArray();
        } finally {
            st.close();
        }
    }

    private static Drawable pressable(Context c, int color) {
        StateListDrawable s = new StateListDrawable();
        GradientDrawable on = new GradientDrawable();
        on.setColor(Ui.PRESS);
        on.setCornerRadius(Ui.dp(c, 22));
        GradientDrawable off = Look.outlined(c, color, color == 0 ? 0 : Look.EDGE, Ui.dp(c, 22));
        s.addState(new int[] {android.R.attr.state_pressed}, on);
        s.addState(new int[0], off);
        return s;
    }

    /** The grid's cells: an icon and up to two lines of name; an app that stays on the phone's own screen says so in a third line. */
    private final class Adapter extends BaseAdapter {
        private List<DrawerModel.App> items = new ArrayList<>();

        void set(List<DrawerModel.App> l) {
            items = l;
            notifyDataSetChanged();
        }

        DrawerModel.App get(int pos) {
            return pos >= 0 && pos < items.size() ? items.get(pos) : null;
        }

        @Override
        public int getCount() {
            return items.size();
        }

        @Override
        public Object getItem(int pos) {
            return get(pos);
        }

        @Override
        public long getItemId(int pos) {
            return pos;
        }

        @Override
        public View getView(int pos, View convert, ViewGroup parent) {
            Cell cell;
            if (convert == null) {
                cell = new Cell(parent.getContext());
                convert = cell.root;
                convert.setTag(cell);
            } else {
                cell = (Cell) convert.getTag();
            }
            DrawerModel.App a = items.get(pos);
            cell.name.setText(a.label);
            cell.mark.setVisibility(a.real ? View.VISIBLE : View.GONE);
            cell.root.setContentDescription(a.real ? a.label + ", opens on the phone's own screen" : a.label);
            bindIcon(cell.icon, a, iconPx);
            return convert;
        }
    }

    private final class Cell {
        final LinearLayout root;
        final ImageView icon;
        final TextView name;
        final TextView mark;

        Cell(Context c) {
            root = new LinearLayout(c);
            root.setOrientation(LinearLayout.VERTICAL);
            root.setGravity(Gravity.CENTER_HORIZONTAL);
            root.setPadding(Ui.dp(c, 4), Ui.dp(c, 8), Ui.dp(c, 4), Ui.dp(c, 6));
            root.setBackground(pressable(c, 0x00000000));
            root.setMinimumHeight(Ui.dp(c, 104));
            icon = new ImageView(c);
            icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
            root.addView(icon, new LinearLayout.LayoutParams(iconPx, iconPx));
            name = Ui.text(c, "", 12, Ui.FG, false);
            name.setGravity(Gravity.CENTER_HORIZONTAL);
            name.setMaxLines(2);
            name.setEllipsize(TextUtils.TruncateAt.END);
            name.setPadding(0, Ui.dp(c, 6), 0, 0);
            root.addView(name, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            mark = Ui.text(c, "phone's screen", 10, Ui.ACCENT, false);
            mark.setGravity(Gravity.CENTER_HORIZONTAL);
            mark.setSingleLine(true);
            root.addView(mark, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            root.setLayoutParams(new GridView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
    }

    /** The stand-in icon: the name's first letter in a coloured circle (the colour follows the package, so it stays the same). */
    static final class LetterIcon extends Drawable {
        private static final int[] COLORS = {0xFF3F6FD8, 0xFF2E9E6B, 0xFFB5651D, 0xFF8E44AD, 0xFFC0392B, 0xFF16808C, 0xFF7F8C3B, 0xFF5D6D7E};
        private final String letter;
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Rect bounds = new Rect();

        LetterIcon(String letter, int hash) {
            this.letter = letter;
            fill.setColor(COLORS[(hash & 0x7FFFFFFF) % COLORS.length]);
            text.setColor(0xFFFFFFFF);
            text.setTextAlign(Paint.Align.CENTER);
            text.setFakeBoldText(true);
        }

        @Override
        public void draw(Canvas cv) {
            Rect b = getBounds();
            float r = Math.min(b.width(), b.height()) / 2f;
            cv.drawCircle(b.exactCenterX(), b.exactCenterY(), r, fill);
            text.setTextSize(r);
            text.getTextBounds(letter, 0, letter.length(), bounds);
            cv.drawText(letter, b.exactCenterX(), b.exactCenterY() + bounds.height() / 2f, text);
        }

        @Override
        public void setAlpha(int a) {
            fill.setAlpha(a);
            text.setAlpha(a);
        }

        @Override
        public void setColorFilter(ColorFilter f) {
            fill.setColorFilter(f);
            text.setColorFilter(f);
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }
}
