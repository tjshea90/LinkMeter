package com.tj.linkmeter;

import static com.tj.linkmeter.PreviewTest.settle;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.ActivityManager;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ServiceController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.shadows.ShadowToast;

/**
 * "Accessibility is off by default" (docs/FLOATING_PHONE.md, {@link A11yOffRules}): the floating phone's accessibility service switches ITSELF off once,
 * at its first connect after the update that made off the default, and never again; the user's own switch-on stays; the app's own switch-on of the
 * advanced on-demand switch is not undone; and wherever the user asks for the floating phone while the service is off, a prompt takes them to
 * Android's Accessibility settings (Calls tab handset button, Settings > Floating phone). Android is the pretend one of Robolectric: "the service
 * asked Android to switch it off" is counted by the hook {@link FloatingPhoneAccess#disableForTest}. Run with
 * tools/preview.sh --tests "com.tj.linkmeter.AccessOffPreviewTest".
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 29, qualifiers = "w565dp-h916dp-port-170dpi")
public class AccessOffPreviewTest {
    private static final String OTHER = "com.tj.launcher/com.tj.launcher.TjAccessibilityService";
    private static final String MINE = "com.tj.linkmeter/.FloatingPhoneAccess";
    private static final String HANDSET = "Show the floating phone";
    private static final String POP_UP = "Pop up when the phone rings or a call is on";
    private static final String OFF_LINE = "Accessibility is off, as it always is until you switch it on";

    /** How many times the service asked Android to switch it off. */
    private int disabled;

    @Before
    public void setUp() throws Exception {
        CallWatch.dropForTest();
        RuntimeEnvironment.setFontScale(1.2f);
        FloatingPhone.canDrawForTest = false; // Android 10 Go: "Display over other apps" is off
        FloatingPhone.accessForTest = null;
        FloatingPhone.setAppInFront(false);
        FloatAccessToggle.canToggleForTest = false; // no permission for the advanced switch unless a test says so
        disabled = 0;
        FloatingPhoneAccess.disableForTest = () -> disabled++;
        resetStatic("demandAt");
        resetStatic("pendingShowAt");
        list(OTHER);
        Settings.Secure.putInt(ctx().getContentResolver(), "accessibility_enabled", 1);
    }

    @After
    public void tearDown() {
        FloatingPhoneAccess.disableForTest = null;
        CallWatch.testLink = null;
        TextsTab.testLink = null;
        FloatingPhone.canDrawForTest = null;
        FloatingPhone.accessForTest = null;
        FloatingPhone.setAppInFront(false);
        FloatAccessToggle.canToggleForTest = null;
        CallWatch.dropForTest();
    }

    // ------------------------------------------------------------ helpers

    private static Context ctx() {
        return RuntimeEnvironment.getApplication();
    }

    private static void resetStatic(String name) throws Exception {
        java.lang.reflect.Field f = FloatingPhone.class.getDeclaredField(name);
        f.setAccessible(true);
        f.setLong(null, 0L);
    }

    private static Object field(Object o, String name) throws Exception {
        java.lang.reflect.Field f = o.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(o);
    }

    private static int holds() throws Exception {
        return (Integer) field(CallWatch.shared(ctx()), "holds");
    }

    private static MiniPhoneView viewOf(FloatingPhoneController s) throws Exception {
        return (MiniPhoneView) field(s, "view");
    }

    /** Android's list of enabled accessibility services, as the user (or an older version) left it. */
    private static void list(String value) {
        Settings.Secure.putString(ctx().getContentResolver(), "enabled_accessibility_services", value);
    }

    private PretendCalls phone() throws Exception {
        PretendCalls pc = CallsPreviewTest.phone();
        Cfg.setMode(ctx(), Cfg.TABLET);
        Cfg.setCallsWatch(ctx(), true);
        Cfg.setFloatOn(ctx(), true);
        Cfg.setFloatOnDemand(ctx(), false);
        Cfg.clearFloatPos(ctx());
        return pc;
    }

    /** Android connects the accessibility service it has in its list. */
    private static ServiceController<FloatingPhoneAccess> connectService() throws Exception {
        ServiceController<FloatingPhoneAccess> sc = Robolectric.buildService(FloatingPhoneAccess.class).create();
        sc.get().onServiceConnected();
        settle();
        return sc;
    }

    /** Android unbinds a service that is switched off. */
    private static void unbind(ServiceController<FloatingPhoneAccess> sc) throws Exception {
        sc.destroy();
        settle();
        assertFalse(FloatingPhone.accessOn());
    }

    /** The tablet's screen; goTablet = Android calls this a low-RAM device and turns "Display over other apps" off (the user's tablet). */
    private MainActivity tabletScreen(boolean goTablet) throws Exception {
        phone();
        MainActivity a = PreviewTest.tablet();
        shadowOf((ActivityManager) a.getSystemService(Context.ACTIVITY_SERVICE)).setIsLowRamDevice(goTablet);
        return a;
    }

    private static View find(View v, String description) {
        if (description.contentEquals(String.valueOf(v.getContentDescription()))) {
            return v;
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View f = find(g.getChildAt(i), description);
                if (f != null) {
                    return f;
                }
            }
        }
        return null;
    }

    /** The first visible text that holds these words. */
    private static TextView textContaining(View v, String part) {
        if (v instanceof TextView && v.isShown() && ((TextView) v).getText().toString().contains(part)) {
            return (TextView) v;
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                TextView t = textContaining(g.getChildAt(i), part);
                if (t != null) {
                    return t;
                }
            }
        }
        return null;
    }

    /** Taps a switch line the way a finger does: the nearest clickable view at or above its title. */
    private static void tapSwitch(MainActivity a, String title) throws Exception {
        TextView t = textContaining(a.getWindow().getDecorView(), title);
        assertNotNull("there is a switch called " + title, t);
        View v = t;
        while (!v.isClickable() && v.getParent() instanceof View) {
            v = (View) v.getParent();
        }
        assertTrue("it can be tapped", v.isClickable());
        v.performClick();
        settle();
    }

    private static AlertDialog prompt() {
        AlertDialog d = ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull("a prompt came up", d);
        assertTrue("and it is showing", d.isShowing());
        return d;
    }

    /** Presses a button of the dialog and lets the main thread deliver what Android posts for it (the listener and the dismissal). */
    private static void clickButton(AlertDialog d, int which) {
        d.getButton(which).performClick();
        org.robolectric.shadows.ShadowLooper.idleMainLooper();
    }

    private static void assertNoPrompt(String why) {
        AlertDialog d = ShadowAlertDialog.getLatestAlertDialog();
        assertTrue(why, d == null || !d.isShowing());
    }

    // ------------------------------------------------------------ the one-time switch-off

    @Test
    public void anOldInstallWithTheServiceLeftOnSwitchesItselfOffOnceAndTheUsersSwitchOnAfterThatStays() throws Exception {
        phone();
        list(OTHER + ":" + MINE); // an older version left it on, as on the user's tablet
        assertTrue(FloatAccessToggle.listed(ctx()));
        assertFalse(Cfg.a11yOffDone(ctx()));
        FloatingPhone.lookAtAccess(ctx()); // the app starts: the service IS on, so looking settles nothing
        assertFalse(Cfg.a11yOffDone(ctx()));

        FloatingPhoneController hostBefore = FloatingPhoneController.active();
        ServiceController<FloatingPhoneAccess> sc = connectService(); // the update: Android connects the service it has enabled
        try {
            assertEquals("the service asked Android to switch it off, once", 1, disabled);
            assertTrue("that settles it", Cfg.a11yOffDone(ctx()));
            assertFalse("it is not connected: it draws nothing", FloatingPhone.accessOn());
            assertSame("and made no card host", hostBefore, FloatingPhoneController.active());
            assertEquals("and nothing is asked of the phone", 0, holds());
        } finally {
            unbind(sc);
        }

        // Android took it out of its list. Later the user switches it on in Android's Accessibility settings: Android connects it again
        ServiceController<FloatingPhoneAccess> again = connectService();
        try {
            assertEquals("the user's switch-on is not undone", 1, disabled);
            assertTrue("it is connected", FloatingPhone.accessOn());
            assertNotNull("and carries the card as before", FloatingPhoneController.active());
        } finally {
            unbind(again);
        }
    }

    @Test
    public void aNewInstallIsSettledAtOnceAndWhatTheUserSwitchesOnStaysOn() throws Exception {
        phone();
        assertFalse("a new install: Android never switched the service on", FloatAccessToggle.listed(ctx()));
        FloatingPhone.lookAtAccess(ctx()); // the app starts
        assertTrue("the service is not on: nothing to switch off, settled", Cfg.a11yOffDone(ctx()));

        list(OTHER + ":" + MINE); // the user switches it on in Android's settings
        ServiceController<FloatingPhoneAccess> sc = connectService();
        try {
            assertEquals("not switched off", 0, disabled);
            assertTrue(FloatingPhone.accessOn());
        } finally {
            unbind(sc);
        }
    }

    @Test
    public void theUpdateBroadcastSettlesAServiceThatIsNotOnAndLeavesOneThatIsOnToItsOwnConnect() throws Exception {
        phone();
        new BootReceiver().onReceive(ctx(), new Intent(Intent.ACTION_MY_PACKAGE_REPLACED));
        assertTrue("updated with the service off: settled", Cfg.a11yOffDone(ctx()));

        Cfg.setA11yOffDone(ctx(), false); // the other install: updated while the service was on
        list(OTHER + ":" + MINE);
        new BootReceiver().onReceive(ctx(), new Intent(Intent.ACTION_MY_PACKAGE_REPLACED));
        assertFalse("updated with the service on: left for its own connect", Cfg.a11yOffDone(ctx()));
        ServiceController<FloatingPhoneAccess> sc = connectService();
        try {
            assertEquals("whose connect switches it off", 1, disabled);
            assertTrue(Cfg.a11yOffDone(ctx()));
        } finally {
            unbind(sc);
        }
    }

    @Test
    public void withTheAdvancedSwitchAndItsPermissionTheAppsOwnSwitchOnIsNotUndone() throws Exception {
        phone();
        Cfg.setFloatOnDemand(ctx(), true);
        FloatAccessToggle.canToggleForTest = true;
        assertTrue("the app manages the service", FloatingPhone.onDemandActive(ctx()));
        assertTrue("the app switches its own service on", FloatAccessToggle.enable(ctx()));
        ServiceController<FloatingPhoneAccess> sc = connectService();
        try {
            assertEquals("its first connect is the app's own doing and stays", 0, disabled);
            assertTrue(FloatingPhone.accessOn());
            assertTrue("and that settles the flag, so it is not asked again", Cfg.a11yOffDone(ctx()));
        } finally {
            unbind(sc);
        }
    }

    @Test
    public void theAdvancedSwitchIsOffByDefault() throws Exception {
        assertFalse(Cfg.floatOnDemand(ctx()));
        assertFalse("and with it off the app never manages the service", FloatingPhone.onDemandActive(ctx()));
        assertFalse("the one-time switch-off is not done before it was needed", Cfg.a11yOffDone(ctx()));
    }

    @Test
    public void aSwitchOffThatAndroidRefusesIsTriedAgainAtTheNextConnect() throws Exception {
        phone();
        FloatingPhoneAccess.disableForTest = () -> {
            disabled++;
            throw new IllegalStateException("refused");
        };
        ServiceController<FloatingPhoneAccess> sc = connectService();
        try {
            assertEquals("it tried", 1, disabled);
            assertFalse("nothing was switched off, so nothing is settled", Cfg.a11yOffDone(ctx()));
            assertTrue("the service stays as it is this time", FloatingPhone.accessOn());
        } finally {
            unbind(sc);
        }
        FloatingPhoneAccess.disableForTest = () -> disabled++;
        ServiceController<FloatingPhoneAccess> again = connectService();
        try {
            assertEquals("the next connect tries again and it works", 2, disabled);
            assertTrue(Cfg.a11yOffDone(ctx()));
            assertFalse(FloatingPhone.accessOn());
        } finally {
            unbind(again);
        }
    }

    // ------------------------------------------------------------ the prompt

    @Test
    public void theHandsetButtonOnAGoTabletAsksAndItsButtonOpensAndroidsAccessibilitySettings() throws Exception {
        list(OTHER + ":" + MINE); // the service is on in Android's list but this process has not been given it yet: the flag is not settled
        MainActivity a = tabletScreen(true);
        assertFalse("a service that is on is not settled by looking", Cfg.a11yOffDone(ctx()));
        a.openTab(Tab.CALLS);
        settle();
        View handset = find(a.getWindow().getDecorView(), HANDSET);
        assertNotNull("the handset button is on the Calls tab", handset);

        handset.performClick();
        AlertDialog d = prompt();
        assertEquals(A11yOffRules.PROMPT_TITLE, shadowOf(d).getTitle().toString());
        assertEquals(A11yOffRules.promptText(true), shadowOf(d).getMessage().toString());
        assertEquals(A11yOffRules.PROMPT_OPEN, d.getButton(DialogInterface.BUTTON_POSITIVE).getText().toString());
        assertEquals(A11yOffRules.PROMPT_LATER, d.getButton(DialogInterface.BUTTON_NEGATIVE).getText().toString());
        assertEquals("no third button on a Go tablet", View.GONE, d.getButton(DialogInterface.BUTTON_NEUTRAL).getVisibility());

        clickButton(d, DialogInterface.BUTTON_NEGATIVE); // Not now: nothing happens
        assertFalse(d.isShowing());
        assertNull("Android's settings were not opened", shadowOf(a).getNextStartedActivity());
        assertFalse("nothing is settled by saying not now", Cfg.a11yOffDone(ctx()));
        assertEquals("and nothing was switched on or off", 0, disabled);

        handset.performClick();
        AlertDialog d2 = prompt();
        clickButton(d2, DialogInterface.BUTTON_POSITIVE); // Open Accessibility settings
        Intent opened = shadowOf(a).getNextStartedActivity();
        assertNotNull("Android's settings were opened", opened);
        assertEquals(Settings.ACTION_ACCESSIBILITY_SETTINGS, opened.getAction());
        assertTrue("the user is switching it on themselves: what they do there stays", Cfg.a11yOffDone(ctx()));
        assertEquals("LinkMeter switched nothing itself", 0, disabled);
        assertEquals("and told them what to do there", "Open \"LinkMeter floating phone\", switch it on and allow it, then come back.",
                ShadowToast.getTextOfLatestToast());
    }

    @Test
    public void aTabletThatAllowsDisplayOverOtherAppsOffersThatToo() throws Exception {
        MainActivity a = tabletScreen(false);
        a.openTab(Tab.CALLS);
        settle();
        find(a.getWindow().getDecorView(), HANDSET).performClick();
        AlertDialog d = prompt();
        assertEquals(A11yOffRules.promptText(false), shadowOf(d).getMessage().toString());
        assertEquals(A11yOffRules.PROMPT_OVERLAY, d.getButton(DialogInterface.BUTTON_NEUTRAL).getText().toString());
        assertEquals(View.VISIBLE, d.getButton(DialogInterface.BUTTON_NEUTRAL).getVisibility());
        clickButton(d, DialogInterface.BUTTON_NEUTRAL);
        assertTrue("the third button leads to the Settings card that has the other permission: " + PreviewTest.current(a),
                PreviewTest.current(a) instanceof SettingsTab);
        assertNull("it opened no Accessibility screen", shadowOf(a).getNextStartedActivity());
        assertEquals("Accessibility is not on", 0, disabled);
    }

    @Test
    public void whereTheCardCanBeShownTheHandsetButtonShowsItAndNoPromptComesUp() throws Exception {
        MainActivity a = tabletScreen(true);
        ServiceController<FloatingPhoneAccess> sc = connectService(); // the user switched it on in Android's settings
        try {
            assertEquals("not switched off: the flag was settled when the app started", 0, disabled);
            a.openTab(Tab.CALLS);
            settle();
            find(a.getWindow().getDecorView(), HANDSET).performClick();
            settle();
            assertNoPrompt("the service is on: nothing to ask");
            assertNotNull("the floating phone is up", viewOf(FloatingPhoneController.active()));
        } finally {
            unbind(sc);
        }
    }

    @Test
    public void ifTheCardCanBeDrawnButDidNotStartTheButtonSaysSoInsteadOfAskingAboutAccessibility() throws Exception {
        MainActivity a = tabletScreen(true);
        FloatingPhone.accessForTest = true; // the service says it is on, but no card host is there (yet)
        a.openTab(Tab.CALLS);
        settle();
        find(a.getWindow().getDecorView(), HANDSET).performClick();
        assertNoPrompt("Accessibility is on: it is not what is missing");
        assertEquals("The floating phone is not ready yet. Press the button again in a moment.", ShadowToast.getTextOfLatestToast());
    }

    // ------------------------------------------------------------ the Settings card

    @Test
    public void theSettingsCardSaysAccessibilityIsOffShowsTheAdbCommandAndAsksWhenTheFloatingPhoneIsWanted() throws Exception {
        MainActivity a = tabletScreen(true);
        a.openTab(Tab.SETTINGS);
        settle();
        View root = a.getWindow().getDecorView();
        TextView line = textContaining(root, OFF_LINE);
        assertNotNull("the state line says Accessibility is off", line);
        assertTrue("and why this tablet needs it: " + line.getText(), line.getText().toString().contains("turns \"Display over other apps\" off on this tablet"));
        TextView cmd = textContaining(root, FloatAccessToggle.GRANT_COMMAND);
        assertNotNull("the adb command is on the card while the permission is missing", cmd);
        assertTrue("and can be copied", cmd.isTextSelectable());
        assertNotNull(PreviewTest.findButton(root, "Turn on with Accessibility"));
        assertNull("nothing to switch off while it is off", PreviewTest.findButton(root, "Switch Accessibility off (opens Android's settings)"));
        TextView demand = textContaining(root, "Advanced, off by default.");
        assertNotNull("the advanced switch is still there, and says it is advanced and off", demand);
        assertNotNull("with the switch's own words", textContaining(root, "Switch Accessibility on only while I use the floating phone"));
        assertTrue("it says where the permission comes from", demand.getText().toString().contains("adb command shown below"));
        assertFalse("and it is off", Cfg.floatOnDemand(ctx()));

        // Show the phone now: the prompt, not Android's "Display over other apps" screen
        PreviewTest.findButton(root, "Show the phone now").performClick();
        AlertDialog d = prompt();
        assertEquals(A11yOffRules.PROMPT_TITLE, shadowOf(d).getTitle().toString());
        clickButton(d, DialogInterface.BUTTON_NEGATIVE);
        assertNull("no overlay screen was opened", shadowOf(a).getNextStartedActivity());

        // the pop-up switch: off says nothing, on asks
        tapSwitch(a, POP_UP);
        assertFalse(Cfg.floatOn(ctx()));
        assertNoPrompt("switching the pop-up off asks nothing");
        tapSwitch(a, POP_UP);
        assertTrue(Cfg.floatOn(ctx()));
        AlertDialog d2 = prompt();
        clickButton(d2, DialogInterface.BUTTON_POSITIVE);
        assertEquals(Settings.ACTION_ACCESSIBILITY_SETTINGS, shadowOf(a).getNextStartedActivity().getAction());
        assertEquals("LinkMeter switched nothing itself", 0, disabled);
    }

    @Test
    public void theTurnOnButtonOpensAndroidsAccessibilitySettings() throws Exception {
        list(OTHER + ":" + MINE);
        MainActivity a = tabletScreen(true);
        a.openTab(Tab.SETTINGS);
        settle();
        assertFalse(Cfg.a11yOffDone(ctx()));
        PreviewTest.findButton(a.getWindow().getDecorView(), "Turn on with Accessibility").performClick();
        assertEquals(Settings.ACTION_ACCESSIBILITY_SETTINGS, shadowOf(a).getNextStartedActivity().getAction());
        assertTrue("the user is switching it on themselves", Cfg.a11yOffDone(ctx()));
    }

    @Test
    public void theAdbCommandGoesAwayWhenThePermissionIsThereAndASwitchedOnServiceCanBeSwitchedOff() throws Exception {
        MainActivity a = tabletScreen(true);
        a.openTab(Tab.SETTINGS);
        settle();
        View root = a.getWindow().getDecorView();
        assertNotNull(textContaining(root, FloatAccessToggle.GRANT_COMMAND));

        FloatAccessToggle.canToggleForTest = true; // the adb command was run
        FloatingPhone.accessForTest = true;        // and the user has the service on
        a.openTab(Tab.HOME);
        a.openTab(Tab.SETTINGS);
        settle();
        assertNull("the command is no longer shown", textContaining(root, FloatAccessToggle.GRANT_COMMAND));
        assertNotNull("a service that is on has its way to switch it off",
                PreviewTest.findButton(root, "Switch Accessibility off (opens Android's settings)"));
        assertNull("and no way to switch it on", PreviewTest.findButton(root, "Turn on with Accessibility"));
        TextView line = textContaining(root, "you switched it on");
        assertNotNull("the state line says who switched it on", line);
        PreviewTest.findButton(root, "Switch Accessibility off (opens Android's settings)").performClick();
        assertEquals(Settings.ACTION_ACCESSIBILITY_SETTINGS, shadowOf(a).getNextStartedActivity().getAction());
        assertEquals("it says to switch it OFF there, not on", "Open \"LinkMeter floating phone\" and switch it off.", ShadowToast.getTextOfLatestToast());
    }
}
