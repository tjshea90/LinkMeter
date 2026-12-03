package com.tj.linkmeter;

import static com.tj.linkmeter.PreviewTest.settle;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.provider.Settings;
import android.view.View;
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

/**
 * The floating phone's accessibility service on demand (docs/FLOATING_PHONE.md, "Accessibility on demand"): with the pop-up switched off the
 * service listens to the phone for nothing, and with "switch Accessibility on only while I use the floating phone" the app takes its own
 * service out of Android's list of enabled services a moment after the last reason, and puts it back when a call shows while LinkMeter is
 * open or "Show the phone now" is pressed. Android's list of enabled services is the pretend one of Robolectric; "Android unbinds the service"
 * is played by the test. Run with tools/preview.sh --tests "com.tj.linkmeter.FloatingOnDemandPreviewTest".
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 29, qualifiers = "w565dp-h916dp-port-170dpi")
public class FloatingOnDemandPreviewTest {
    private static final String OTHER = "com.tj.launcher/com.tj.launcher.TjAccessibilityService";

    @Before
    public void setUp() throws Exception {
        CallWatch.dropForTest();
        RuntimeEnvironment.setFontScale(1.2f);
        FloatingPhone.canDrawForTest = false; // Android 10 Go: "Display over other apps" is off, the accessibility service draws the card
        FloatingPhone.accessForTest = null;
        FloatingPhone.setAppInFront(false);
        FloatAccessToggle.canToggleForTest = null;
        Cfg.setA11yOffDone(ctx(), true); // an install that has settled (A11yOffRules): a service that connects is the user's own or the app's, and stays
        resetStatic("demandAt");
        resetStatic("pendingShowAt");
        Settings.Secure.putString(ctx().getContentResolver(), "enabled_accessibility_services", OTHER);
        Settings.Secure.putInt(ctx().getContentResolver(), "accessibility_enabled", 1);
    }

    @After
    public void tearDown() {
        CallWatch.testLink = null;
        TextsTab.testLink = null;
        FloatingPhone.canDrawForTest = null;
        FloatingPhone.accessForTest = null;
        FloatingPhone.setAppInFront(false);
        FloatAccessToggle.canToggleForTest = null;
        CallWatch.dropForTest();
    }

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

    private static MiniPhoneView viewOf(FloatingPhoneController s) throws Exception {
        return (MiniPhoneView) field(s, "view");
    }

    /** How many listenings the floating phone holds on the shared watch of the phone (0 = nothing is asked of the phone at all). */
    private static int holds() throws Exception {
        return (Integer) field(CallWatch.shared(ctx()), "holds");
    }

    private static View find(View v, String d) {
        if (d.contentEquals(String.valueOf(v.getContentDescription()))) {
            return v;
        }
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View f = find(g.getChildAt(i), d);
                if (f != null) {
                    return f;
                }
            }
        }
        return null;
    }

    private static void press(View root, String description) throws Exception {
        View b = find(root, description);
        assertNotNull("there is a button called " + description, b);
        assertTrue(description + " is enabled", b.isEnabled());
        b.performClick();
        settle();
    }

    /** The settings writes run on a worker of their own: waits (real time, at most five seconds) until the list names the service as wanted. */
    private static boolean waitListed(boolean want) throws Exception {
        long end = System.currentTimeMillis() + 5000;
        while (FloatAccessToggle.listed(ctx()) != want && System.currentTimeMillis() < end) {
            Thread.sleep(20);
            org.robolectric.shadows.ShadowLooper.idleMainLooper();
        }
        return FloatAccessToggle.listed(ctx()) == want;
    }

    private static String list() {
        return String.valueOf(Settings.Secure.getString(ctx().getContentResolver(), "enabled_accessibility_services"));
    }

    private PretendCalls phone(boolean floatOn, boolean onDemand) throws Exception {
        PretendCalls pc = CallsPreviewTest.phone();
        Cfg.setMode(ctx(), Cfg.TABLET);
        Cfg.setCallsWatch(ctx(), true);
        Cfg.setFloatOn(ctx(), floatOn);
        Cfg.setFloatOnDemand(ctx(), onDemand);
        Cfg.clearFloatPos(ctx());
        return pc;
    }

    /** Android connects the accessibility service it has in its list. */
    private ServiceController<FloatingPhoneAccess> connect() throws Exception {
        ServiceController<FloatingPhoneAccess> sc = Robolectric.buildService(FloatingPhoneAccess.class).create();
        sc.get().onServiceConnected();
        settle();
        assertTrue("the accessibility service is connected", FloatingPhone.accessOn());
        assertNotNull(FloatingPhoneController.active());
        return sc;
    }

    /** Android unbinds a service that is no longer in its list. */
    private static void unbind(ServiceController<FloatingPhoneAccess> sc) throws Exception {
        sc.destroy();
        settle();
        assertFalse(FloatingPhone.accessOn());
    }

    // ------------------------------------------------------------ the pop-up switched off: nothing is asked of the phone

    @Test
    public void withThePopUpOffTheServiceAsksNothingOfThePhoneUntilTheCardIsWanted() throws Exception {
        PretendCalls pc = phone(false, false);
        ServiceController<FloatingPhoneAccess> sc = connect();
        try {
            FloatingPhoneController s = FloatingPhoneController.active();
            assertEquals("the service is on but the pop-up is off: no listening is held at the phone", 0, holds());
            pc.ring("+15551234567", "Mom");
            settle();
            assertNull("a ring shows nothing (the pop-up is off)", viewOf(s));
            assertEquals(0, holds());
            pc.hangUp();
            settle();

            assertTrue("Show the phone now is accepted", FloatingPhone.showNow(ctx()));
            settle();
            assertNotNull("the card is up", viewOf(s));
            assertEquals("and the phone is listened to while it is", 1, holds());
            press(viewOf(s), "Close the floating phone");
            assertNull("closed", viewOf(s));
            assertEquals("nothing is held any more", 0, holds());
        } finally {
            unbind(sc);
        }
    }

    @Test
    public void withThePopUpOnTheServiceListensAsBefore() throws Exception {
        PretendCalls pc = phone(true, false);
        ServiceController<FloatingPhoneAccess> sc = connect();
        try {
            FloatingPhoneController s = FloatingPhoneController.active();
            assertEquals("pop-up on: one listening", 1, holds());
            pc.ring("+15551234567", "Mom");
            settle();
            assertNotNull("a ring pops the card up", viewOf(s));
        } finally {
            unbind(sc);
        }
        assertEquals("the service going away lets the listening go", 0, holds());
    }

    // ------------------------------------------------------------ on demand

    @Test
    public void onDemandTheServiceGoesOffAfterTheLastCallAndNotBeforeTheEndedLineIsGone() throws Exception {
        PretendCalls pc = phone(true, true);
        FloatAccessToggle.canToggleForTest = true;
        assertTrue("the service is in Android's list", FloatAccessToggle.enable(ctx()));
        assertTrue(list().contains(OTHER));
        assertTrue(FloatingPhone.onDemandActive(ctx()));
        ServiceController<FloatingPhoneAccess> sc = connect();
        boolean unbound = false;
        try {
            FloatingPhoneController s = FloatingPhoneController.active();
            pc.onCall("+15551234567", "Mom", true, 5000);
            settle();
            assertNotNull("the call shows the card", viewOf(s));

            PreviewTest.later(3 * 60_000); // three minutes of call go by
            assertTrue("a long call keeps the service", FloatAccessToggle.listed(ctx()));
            assertNotNull(viewOf(s));

            pc.hangUp();
            settle();
            assertNotNull("the card says the call ended", viewOf(s));
            Thread.sleep(300);
            assertTrue("the service is not taken away at the moment the call ends", FloatAccessToggle.listed(ctx()));

            PreviewTest.later(FloatRules.LINGER_MS + 1000);
            assertNull("the card is gone", viewOf(s));
            Thread.sleep(300);
            assertTrue("a moment after the card, the service is still there (a quick second call)", FloatAccessToggle.listed(ctx()));

            PreviewTest.later(FloatServiceRules.LINGER_MS - 15_000);
            Thread.sleep(300);
            assertTrue("still inside the linger", FloatAccessToggle.listed(ctx()));

            PreviewTest.later(20_000);
            assertTrue("after the linger the app took its own service out of the list", waitListed(false));
            assertTrue("and left every other service where and as it was: " + list(), list().equals(OTHER));
            assertEquals("Android was told accessibility is on (another service needs it)", 1,
                    Settings.Secure.getInt(ctx().getContentResolver(), "accessibility_enabled", 0));

            unbind(sc); // Android unbinds a service that is no longer in its list
            unbound = true;
            assertEquals("and nothing is held at the phone", 0, holds());

            // LinkMeter is open and hears a call: the service is asked for again
            FloatingPhone.demand(ctx(), true);
            assertTrue("a call that shows while LinkMeter is open puts the service back in the list", waitListed(true));
            assertTrue(list().contains(OTHER));
        } finally {
            if (!unbound) {
                unbind(sc);
            }
        }
    }

    @Test
    public void onDemandAndThePopUpOffTheServiceIsOnlyThereForTheCardTheUserAskedFor() throws Exception {
        PretendCalls pc = phone(false, true);
        FloatAccessToggle.canToggleForTest = true;
        assertFalse("resting: the list does not name it", FloatAccessToggle.listed(ctx()));
        assertFalse(FloatingPhone.accessOn());

        assertTrue("Show the phone now switches the service on", FloatingPhone.showNow(ctx()));
        assertTrue(waitListed(true));
        assertTrue("the other services are kept: " + list(), list().contains(OTHER));

        ServiceController<FloatingPhoneAccess> sc = connect(); // Android connects it
        boolean unbound = false;
        try {
            FloatingPhoneController s = FloatingPhoneController.active();
            assertNotNull("the card shows as soon as the service has connected", viewOf(s));
            assertEquals(1, holds());
            press(viewOf(s), "Close the floating phone");
            assertNull(viewOf(s));
            assertTrue("pop-up off and the card closed: nothing wants the service", waitListed(false));
            assertEquals(OTHER, list());
            unbind(sc);
            unbound = true;
            assertEquals(0, holds());
        } finally {
            if (!unbound) {
                unbind(sc);
            }
        }
    }

    @Test
    public void withoutTheOneTimePermissionNothingIsChanged() throws Exception {
        PretendCalls pc = phone(true, true);
        FloatAccessToggle.canToggleForTest = false;
        assertFalse("no permission: the choice does nothing", FloatingPhone.onDemandActive(ctx()));
        String before = list();
        assertFalse(FloatAccessToggle.enable(ctx()));
        assertFalse(FloatAccessToggle.disable(ctx()));
        assertEquals("the list is as the user left it", before, list());
        assertFalse(FloatingPhone.showNow(ctx())); // no service and no overlay permission: the caller sends the user to the settings
        FloatingPhone.demand(ctx(), true);
        Thread.sleep(300);
        assertEquals(before, list());

        // with the service already on (the user switched it on in Android's settings) it stays on and the card works as before
        FloatingPhone.accessForTest = null;
        ServiceController<FloatingPhoneAccess> sc = connect();
        try {
            FloatingPhoneController s = FloatingPhoneController.active();
            pc.onCall("+15551234567", "Mom", true, 1000);
            settle();
            assertNotNull(viewOf(s));
            pc.hangUp();
            settle();
            PreviewTest.later(FloatRules.LINGER_MS + FloatServiceRules.LINGER_MS + 5000);
            Thread.sleep(300);
            assertEquals("never switched off without the permission", before, list());
        } finally {
            unbind(sc);
        }
    }
}
