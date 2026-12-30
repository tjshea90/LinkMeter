package fk;

import java.lang.reflect.*;
import java.util.*;

/** What the stand-in for Android does: views with children, text, focus and visibility, a main thread with its own clock, dialogs, toasts, preferences. */
public final class Fake {
    public static final Map<Object, Map<String, Object>> ST = Collections.synchronizedMap(new WeakHashMap<Object, Map<String, Object>>() );
    static final IdentityHashMap<Object, Map<String, Object>> state = new IdentityHashMap<>();
    static synchronized Map<String, Object> s(Object o) { return state.computeIfAbsent(o, k -> Collections.synchronizedMap(new HashMap<>())); }
    public static synchronized void forget() { state.clear(); prefs.clear(); }

    // ---- the main thread
    static final class Task { final long at; final long n; final Object token; final Runnable r; Task(long at, long n, Object t, Runnable r) { this.at = at; this.n = n; token = t; this.r = r; } }
    static long clock = 1_000_000, count; static final List<Task> tasks = new ArrayList<>();
    static synchronized void post(Runnable r, long ms) { tasks.add(new Task(clock + ms, count++, r, r)); }
    static synchronized Task due(long until) { Task b = null; for (Task t : tasks) if (t.at <= until && (b == null || t.at < b.at || t.at == b.at && t.n < b.n)) b = t; if (b != null) { tasks.remove(b); clock = Math.max(clock, b.at); } return b; }
    public static Thread main;
    public static final List<Throwable> crashes = new ArrayList<>();
    static void one(Task t) { try { t.r.run(); } catch (Throwable e) { crashes.add(e); } }
    public static int idle() { int n = 0; Task t; while ((t = due(clock)) != null) { one(t); n++; } return n; }
    public static void advance(long ms) { long to = clock + ms; Task t; while ((t = due(to)) != null) one(t); synchronized (Fake.class) { clock = Math.max(clock, to); } }
    /** Lets the background threads answer: until nothing has come in for a while. */
    public static void settle() { int quiet = 0; for (int k = 0; k < 400 && quiet < 14; k++) { quiet = idle() > 0 ? 0 : quiet + 1; try { Thread.sleep(4); } catch (InterruptedException e) { return; } } }

    public static final List<String> toasts = new ArrayList<>(); public static final List<Object> dialogs = new ArrayList<>();
    static final Map<String, Map<String, Object>> prefs = new HashMap<>();
    public static int screenW = 565, screenH = 916;
    static Object focus;

    // ---- conversions
    public static int i(Object o) { return o instanceof Number ? ((Number) o).intValue() : o instanceof Boolean ? ((Boolean) o ? 1 : 0) : o instanceof Character ? (Character) o : 0; }
    public static long j(Object o) { return o instanceof Number ? ((Number) o).longValue() : 0; }
    public static float f(Object o) { return o instanceof Number ? ((Number) o).floatValue() : 0; }
    public static double d(Object o) { return o instanceof Number ? ((Number) o).doubleValue() : 0; }
    public static Object ref(Object o, Class<?> want) { return o == null || want.isInstance(o) ? o : null; }

    static final sun.misc.Unsafe U; static { try { Field f = sun.misc.Unsafe.class.getDeclaredField("theUnsafe"); f.setAccessible(true); U = (sun.misc.Unsafe) f.get(null); } catch (Exception e) { throw new Error(e); } }
    static final Map<String, Object> singles = new HashMap<>();
    static synchronized Object single(String cls) { return singles.computeIfAbsent(cls, k -> { try { return U.allocateInstance(Class.forName(k)); } catch (Exception e) { throw new Error(e); } }); }
    static Object fresh(String cls) { try { return U.allocateInstance(Class.forName(cls)); } catch (Exception e) { throw new Error(e); } }
    static void set(Object o, String f, Object v) { try { Field x = null; for (Class<?> c = o.getClass(); x == null; c = c.getSuperclass()) try { x = c.getDeclaredField(f); } catch (NoSuchFieldException e) { /* up */ } x.setAccessible(true); x.set(o, v); } catch (Exception e) { throw new Error(e); } }

    static boolean is(Object o, String cls) { for (Class<?> c = o == null ? null : o.getClass(); c != null; c = c.getSuperclass()) if (c.getName().equals(cls)) return true; return false; }

    @SuppressWarnings("unchecked") static List<Object> kids(Object g) { return (List<Object>) s(g).computeIfAbsent("kids", k -> new ArrayList<>()); }
    static Object parent(Object v) { return s(v).get("parent"); }
    static boolean under(Object v, Object g) { for (Object x = v; x != null; x = parent(x)) if (x == g) return true; return false; }
    static Object invoke(Object target, String name, Object... args) { try { for (Class<?> c = target.getClass(); c != null; c = c.getSuperclass()) for (Method m : c.getDeclaredMethods()) if (m.getName().equals(name) && m.getParameterCount() == args.length && fits(m.getParameterTypes(), args)) { m.setAccessible(true); return m.invoke(target, args); } for (Class<?> c = target.getClass(); c != null; c = c.getSuperclass()) for (Class<?> q : c.getInterfaces()) for (Method m : q.getMethods()) if (m.getName().equals(name) && m.getParameterCount() == args.length) { m.setAccessible(true); return m.invoke(target, args); } } catch (InvocationTargetException e) { throw new RuntimeException(e.getCause()); } catch (IllegalAccessException e) { throw new Error(e); } return null; }
    static boolean fits(Class<?>[] t, Object[] a) { for (int i = 0; i < t.length; i++) if (a[i] != null && !t[i].isPrimitive() && !t[i].isInstance(a[i])) return false; return true; }

    static void setFocus(Object v) { if (focus == v) return; Object old = focus; focus = v; if (old != null) tellFocus(old, false); if (v != null && focus == v) tellFocus(v, true); }
    static void tellFocus(Object v, boolean on) { Object l = s(v).get("focusL"); if (l != null) invoke(l, "onFocusChange", v, on); }
    static void removed(Object g, Object v) { s(v).remove("parent"); if (focus != null && under(focus, v)) { Object f = focus; focus = null; tellFocus(f, false); } }

    static String text(Object v) { Object t = s(v).get("text"); return t == null ? "" : t.toString(); }
    static Object editable(Object v) {
        try { return Proxy.newProxyInstance(Fake.class.getClassLoader(), new Class<?>[] {Class.forName("android.text.Editable")}, (p, m, a) -> {
            String t = text(v);
            switch (m.getName()) { case "toString": return t; case "length": return t.length(); case "charAt": return t.charAt((Integer) a[0]); case "subSequence": return t.subSequence((Integer) a[0], (Integer) a[1]);
                case "getChars": t.getChars((Integer) a[0], (Integer) a[1], (char[]) a[2], (Integer) a[3]); return null; case "equals": return p == a[0]; case "hashCode": return System.identityHashCode(p); default: return m.getReturnType() == int.class ? 0 : m.getReturnType() == boolean.class ? (Object) false : null; } }); }
        catch (ClassNotFoundException e) { throw new Error(e); }
    }
    @SuppressWarnings("unchecked") static void setText(Object v, Object t) {
        String old = text(v); String now = t == null ? "" : t.toString(); s(v).put("text", now);
        List<Object> ws = (List<Object>) s(v).get("watch"); if (ws != null) for (Object w : new ArrayList<>(ws)) { invoke(w, "beforeTextChanged", old, 0, old.length(), now.length()); invoke(w, "onTextChanged", now, 0, old.length(), now.length()); invoke(w, "afterTextChanged", editable(v)); }
    }

    static Object pref(String name) {
        Map<String, Object> m; synchronized (Fake.class) { m = prefs.computeIfAbsent(name, k -> Collections.synchronizedMap(new HashMap<>())); }
        try { Class<?> sp = Class.forName("android.content.SharedPreferences"), ed = Class.forName("android.content.SharedPreferences$Editor");
            return Proxy.newProxyInstance(Fake.class.getClassLoader(), new Class<?>[] {sp}, (p, me, a) -> { switch (me.getName()) {
                case "contains": return m.containsKey(a[0]); case "getAll": return new HashMap<>(m);
                case "edit": return Proxy.newProxyInstance(Fake.class.getClassLoader(), new Class<?>[] {ed}, (q, mm, b) -> { String n = mm.getName(); if (n.startsWith("put")) { if (b[1] == null) m.remove(b[0]); else m.put((String) b[0], b[1]); return q; } if (n.equals("remove")) { m.remove(b[0]); return q; } if (n.equals("clear")) { m.clear(); return q; } if (n.equals("commit")) return true; return null; });
                case "toString": return name; case "hashCode": return 1; case "equals": return p == a[0];
                default: if (me.getName().startsWith("get")) { Object v = m.get(a[0]); return v == null ? a[1] : v; } return null; } }); } catch (ClassNotFoundException e) { throw new Error(e); }
    }

    static Object service(String n) { switch (n) { case "input_method": return single("android.view.inputmethod.InputMethodManager"); case "connectivity": return single("android.net.ConnectivityManager"); case "clipboard": return single("android.content.ClipboardManager"); case "keyguard": return single("android.app.KeyguardManager"); case "power": return single("android.os.PowerManager"); case "wifi": return single("android.net.wifi.WifiManager"); case "display": return single("android.hardware.display.DisplayManager"); default: return null; } }

    public static boolean secureLock; public static java.io.File dir;

    @SuppressWarnings("unchecked") public static Object call(String cls, String m, Object self, Object[] a) {
        if (m.equals("<init>")) { if (cls.equals("android/view/View") && a.length > 0) s(self).put("ctx", a[0]); if (cls.equals("android/app/Dialog") && a.length > 0) s(self).put("ctx", a[0]); if (cls.equals("android/app/AlertDialog$Builder") && a.length > 0) s(self).put("ctx", a[0]); return null; }
        if (cls.startsWith("android/os/Handler")) { switch (m) { case "post": post((Runnable) a[0], 0); return true; case "postDelayed": post((Runnable) a[0], j(a[a.length - 1])); return true; case "removeCallbacks": synchronized (Fake.class) { tasks.removeIf(t -> t.token == a[0]); } return null; case "removeCallbacksAndMessages": synchronized (Fake.class) { tasks.clear(); } return null; default: return null; } }
        if (cls.equals("android/os/Looper")) { if (m.equals("getMainLooper")) return single("android.os.Looper"); if (m.equals("myLooper")) return Thread.currentThread() == main ? single("android.os.Looper") : null; if (m.equals("getThread")) return main; if (m.equals("isCurrentThread")) return Thread.currentThread() == main; return null; }
        if (cls.equals("android/os/SystemClock")) { return m.equals("elapsedRealtimeNanos") ? (Object) (clock * 1_000_000L) : (Object) clock; }
        if (cls.equals("android/text/TextUtils")) { if (m.equals("isEmpty")) return a[0] == null || ((CharSequence) a[0]).length() == 0; if (m.equals("equals")) return Objects.equals(String.valueOf(a[0]), String.valueOf(a[1])); return null; }
        if (cls.equals("android/util/TypedValue") && m.equals("applyDimension")) return f(a[1]);
        if (cls.equals("android/widget/Toast")) { if (m.equals("makeText")) { Object t = fresh("android.widget.Toast"); s(t).put("text", String.valueOf(a[1])); return t; } if (m.equals("show")) toasts.add(text(self)); return null; }
        if (cls.startsWith("android/content/") || cls.startsWith("android/app/Activity") || cls.startsWith("android/view/ContextThemeWrapper")) {
            switch (m) {
                case "getSystemService": return a[0] instanceof Class ? single(((Class<?>) a[0]).getName()) : service((String) a[0]);
                case "getApplicationContext": case "getBaseContext": return self; case "getResources": return resources(); case "getPackageName": return "com.tj.linkmeter";
                case "getSharedPreferences": return pref((String) a[0]); case "getFilesDir": case "getCacheDir": case "getNoBackupFilesDir": case "getExternalFilesDir": return dir; case "getContentResolver": return single("android.content.ContentResolver");
                case "getWindow": return single("android.view.Window"); case "getText": case "getString": return ""; case "getMainLooper": return single("android.os.Looper"); default: break; }
        }
        if (cls.equals("android/content/res/Resources")) { if (m.equals("getDisplayMetrics")) return metrics(); if (m.equals("getConfiguration")) return configuration(); return null; }
        if (cls.equals("android/app/KeyguardManager")) return m.equals("isDeviceSecure") || m.equals("isKeyguardSecure") ? secureLock : null;
        if (cls.startsWith("android/app/AlertDialog$Builder")) {
            if (m.equals("create") || m.equals("show")) { Object d = fresh("android.app.AlertDialog"); s(d).putAll(s(self)); if (m.equals("show")) { s(d).put("showing", true); dialogs.add(d); } return d; }
            if (m.equals("setItems")) { s(self).put("items", a[0]); s(self).put("itemsL", a[1]); } if (m.equals("setTitle")) s(self).put("title", String.valueOf(a[0])); if (m.equals("setMessage")) s(self).put("message", String.valueOf(a[0])); if (m.equals("setView")) s(self).put("view", a[0]);
            if (m.endsWith("Button") && a.length == 2) { String w = m.startsWith("setPos") ? "-1" : m.startsWith("setNeg") ? "-2" : "-3"; s(self).put("b" + w, String.valueOf(a[0])); s(self).put("l" + w, a[1]); }
            return self;
        }
        if (cls.equals("android/app/Dialog") || cls.equals("android/app/AlertDialog")) {
            switch (m) { case "show": s(self).put("showing", true); dialogs.add(self); return null; case "isShowing": return s(self).get("showing") == Boolean.TRUE; case "dismiss": s(self).put("showing", false); return null; case "cancel": { Object l = s(self).get("cancelL"); if (l != null) invoke(l, "onCancel", self); invoke(self, "dismiss"); return null; }
                case "setOnCancelListener": s(self).put("cancelL", a[0]); return null; case "setTitle": s(self).put("title", String.valueOf(a[0])); return null; case "setView": s(self).put("view", a[0]); return null; case "getContext": return s(self).get("ctx"); case "getCurrentFocus": { Object v = s(self).get("view"); return focus != null && v != null && under(focus, v) ? focus : null; }
                case "setButton": s(self).put("b" + a[0], String.valueOf(a[1])); s(self).put("l" + a[0], a[2]); return null; case "getButton": return s(self).computeIfAbsent("btn" + a[0], k -> fresh("android.widget.Button")); default: return null; }
        }
        if (cls.startsWith("android/view/inputmethod/InputMethodManager")) { if (m.startsWith("hideSoftInput")) { keyboard = false; return true; } if (m.startsWith("showSoftInput")) { keyboard = true; return true; } return null; }
        if (cls.startsWith("android/view/") || cls.startsWith("android/widget/")) {
            switch (m) {
                case "getContext": return s(self).get("ctx"); case "getResources": return resources();
                case "addView": { if (a.length == 0) return null; Object v = a[0]; Object p = parent(v); if (p != null) throw new IllegalStateException("The specified child already has a parent. You must call removeView() on the child's parent first."); int at = a.length > 1 && a[1] instanceof Integer && a.length < 4 && !(a.length == 3 && a[2] instanceof Integer) ? (Integer) a[1] : -1; List<Object> k = kids(self); if (at < 0 || at > k.size()) k.add(v); else k.add(at, v); s(v).put("parent", self); return null; }
                case "removeView": if (kids(self).remove(a[0])) removed(self, a[0]); return null; case "removeAllViews": { List<Object> k = new ArrayList<>(kids(self)); kids(self).clear(); for (Object v : k) removed(self, v); return null; }
                case "getChildCount": return kids(self).size(); case "getChildAt": { int n = i(a[0]); return n >= 0 && n < kids(self).size() ? kids(self).get(n) : null; } case "indexOfChild": return kids(self).indexOf(a[0]);
                case "getParent": return parent(self); case "setVisibility": s(self).put("vis", a[0]); return null; case "getVisibility": return s(self).getOrDefault("vis", 0);
                case "setOnClickListener": s(self).put("click", a[0]); return null; case "performClick": case "callOnClick": { Object l = s(self).get("click"); if (l != null) invoke(l, "onClick", self); return l != null; }
                case "setOnFocusChangeListener": s(self).put("focusL", a[0]); return null; case "requestFocus": if (is(self, "android.widget.EditText")) setFocus(self); return true; case "hasFocus": case "isFocused": return focus == self; case "clearFocus": if (focus == self) setFocus(null); return null;
                case "setEnabled": s(self).put("en", a[0]); return null; case "isEnabled": return s(self).getOrDefault("en", true); case "setTag": s(self).put("tag" + (a.length > 1 ? a[0] : ""), a[a.length - 1]); return null; case "getTag": return s(self).get("tag" + (a.length > 0 ? a[0] : ""));
                case "setText": if (is(self, "android.widget.TextView")) setText(self, a[0]); return null; case "getText": return is(self, "android.widget.EditText") ? editable(self) : text(self); case "length": return text(self).length();
                case "addTextChangedListener": ((List<Object>) s(self).computeIfAbsent("watch", k -> new ArrayList<>())).add(a[0]); return null; case "setHint": s(self).put("hint", String.valueOf(a[0])); return null; case "getHint": return s(self).get("hint");
                case "setContentDescription": s(self).put("desc", a[0]); return null; case "getContentDescription": return s(self).get("desc"); case "setChecked": s(self).put("chk", a[0]); return null; case "isChecked": return s(self).getOrDefault("chk", false);
                case "post": post((Runnable) a[0], 0); return true; case "postDelayed": post((Runnable) a[0], j(a[1])); return true; case "removeCallbacks": synchronized (Fake.class) { tasks.removeIf(t -> t.token == a[0]); } return true;
                case "setBackground": s(self).put("bg", a[0]); return null; case "getBackground": return s(self).get("bg"); case "setImageDrawable": s(self).put("img", a[0]); return null; case "getDrawable": return s(self).get("img");
                case "getWidth": return screenW; case "getHeight": return screenH; case "getPaint": return single("android.text.TextPaint"); case "setAdapter": s(self).put("adapter", a[0]); return null; case "getAdapter": return s(self).get("adapter");
                case "addOnLayoutChangeListener": s(self).put("layoutL", a[0]); return null;
                default: return null; }
        }
        return null;
    }
    public static boolean keyboard;
    static Object metrics() { Object o = single("android.util.DisplayMetrics"); set(o, "density", 1f); set(o, "widthPixels", screenW); set(o, "heightPixels", screenH); set(o, "densityDpi", 160); set(o, "scaledDensity", 1f); return o; }
    static Object configuration() { Object o = single("android.content.res.Configuration"); set(o, "screenWidthDp", screenW); set(o, "screenHeightDp", screenH); set(o, "fontScale", 1f); return o; }
    static Object resources() { return single("android.content.res.Resources"); }

    // ---- looking at the screen
    public static void walk(Object v, java.util.function.Consumer<Object> c) { if (v == null || i(s(v).getOrDefault("vis", 0)) != 0) return; c.accept(v); if (is(v, "android.view.ViewGroup")) for (Object k : new ArrayList<>(kids(v))) walk(k, c); }
    public static List<String> words(Object root) { List<String> l = new ArrayList<>(); walk(root, v -> { if (is(v, "android.widget.EditText")) l.add("[" + s(v).get("hint") + ": " + text(v) + "]"); else if (is(v, "android.widget.TextView") && !text(v).isEmpty()) l.add(text(v)); else if (s(v).get("desc") != null && s(v).get("click") != null) l.add("<" + s(v).get("desc") + ">"); }); return l; }
    public static Object find(Object root, String words) { Object[] r = {null}; walk(root, v -> { if (r[0] == null && !is(v, "android.widget.EditText") && (text(v).equals(words) || words.equals(s(v).get("desc")))) r[0] = v; }); return r[0]; }
    public static Object box(Object root, String hint) { Object[] r = {null}; walk(root, v -> { if (is(v, "android.widget.EditText") && hint.equals(s(v).get("hint"))) r[0] = v; }); return r[0]; }
    public static boolean press(Object root, String words) { Object v = find(root, words); if (v == null) return false; for (Object x = v; x != null; x = parent(x)) if (s(x).get("click") != null) { invoke(s(x).get("click"), "onClick", x); return true; } return false; }
    public static void type(Object box, String t) { setFocus(box); setText(box, t); }
    public static Object lastDialog() { return dialogs.isEmpty() ? null : dialogs.get(dialogs.size() - 1); }
    public static Object get(Object o, String k) { return s(o).get(k); }
}
