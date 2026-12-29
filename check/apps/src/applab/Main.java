package applab;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Color;
import android.os.Bundle;
import android.util.Log;
import android.view.Gravity;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/** A screen that says in the log what Android does to it, with a code field that nothing saves (as a sign-in's code screen). */
public class Main extends Activity {
    static int made;
    final int me = ++made;
    EditText code;
    TextView tick;
    int ticks;
    boolean fast;
    boolean resumed;
    BroadcastReceiver todo;

    void say(String s) {
        Log.i("applab", getPackageName() + " " + getClass().getSimpleName() + "#" + me + " " + s + " display " + getDisplay0());
    }

    int getDisplay0() {
        try {
            return getWindowManager().getDefaultDisplay().getDisplayId();
        } catch (RuntimeException e) {
            return -1;
        }
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        say(b == null ? "created" : "created again");
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setGravity(Gravity.CENTER);
        l.setBackgroundColor(getPackageName().hashCode() | 0xFF808080);
        TextView t = new TextView(this);
        t.setText(getPackageName() + " " + getClass().getSimpleName() + " #" + me);
        t.setTextSize(26);
        t.setTextColor(Color.BLACK);
        l.addView(t);
        code = new EditText(this);
        code.setSaveEnabled(false);
        code.setHint("code");
        code.setId(1000);
        l.addView(code, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        tick = new TextView(this);
        tick.setTextSize(20);
        l.addView(tick);
        setContentView(l);
        if (getClass() == Main.class) {
            todo = new BroadcastReceiver() {
                @Override
                public void onReceive(Context c, Intent i) {
                    String what = i.getStringExtra("do");
                    say("told: " + what);
                    if ("second".equals(what)) {
                        startActivity(new Intent(Main.this, Second.class));
                    } else if ("other".equals(what)) {
                        startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setClassName(i.getStringExtra("app"), "applab.Main").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    } else if ("finish".equals(what)) {
                        finish();
                    } else if ("fast".equals(what)) {
                        fast = true;
                        frame();
                    } else if ("still".equals(what)) {
                        fast = false;
                    } else if ("type".equals(what)) {
                        code.setText(i.getStringExtra("text"));
                    } else if ("read".equals(what)) {
                        int[] at = new int[2];
                        code.getLocationOnScreen(at);
                        say("code=" + code.getText() + " ticks=" + ticks + " at " + (at[0] + code.getWidth() / 2) + " " + (at[1] + code.getHeight() / 2));
                    }
                }
            };
            registerReceiver(todo, new IntentFilter("applab.DO." + getPackageName()), Context.RECEIVER_EXPORTED);
        }
        if (getPackageName().endsWith(".hop") && b == null && getClass() == Main.class) {
            startActivity(new Intent().setClassName("lab.one", "applab.Second")); // opens another app's screen as it starts
        }
    }

    void frame() {
        if (fast && !isDestroyed()) {
            ticks++;
            if (resumed) {
                tick.setText("moving " + ticks);
            }
            tick.postOnAnimation(this::frame);
        }
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        say("new intent");
    }

    @Override
    protected void onStart() {
        super.onStart();
        say("started");
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        say("resumed");
    }

    @Override
    public void onTopResumedActivityChanged(boolean top) {
        say("top " + top);
    }

    @Override
    public void onWindowFocusChanged(boolean f) {
        say("focus " + f);
    }

    @Override
    public boolean dispatchTouchEvent(android.view.MotionEvent e) {
        if (e.getActionMasked() != android.view.MotionEvent.ACTION_MOVE) {
            say("touch " + e.getActionMasked() + " at " + (int) e.getRawX() + " " + (int) e.getRawY());
        }
        return super.dispatchTouchEvent(e);
    }

    @Override
    public boolean dispatchKeyEvent(android.view.KeyEvent e) {
        say("key " + e.getKeyCode() + " " + e.getAction());
        return super.dispatchKeyEvent(e);
    }

    @Override
    protected void onPause() {
        super.onPause();
        resumed = false;
        say("paused");
    }

    @Override
    protected void onStop() {
        super.onStop();
        say("stopped");
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (todo != null) {
            unregisterReceiver(todo);
        }
        say("destroyed, finishing " + isFinishing() + " changing " + isChangingConfigurations());
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration c) {
        super.onConfigurationChanged(c);
        say("config " + c);
    }
}
