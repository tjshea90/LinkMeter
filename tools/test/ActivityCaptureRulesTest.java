package com.tj.linkmeter;

/**
 * Tests ActivityCaptureRules (docs/plan/progress/network-activity-log.md): which ports are captured at all, which sniffer a
 * captured port uses, when sniffing should keep waiting vs. declare success vs. give up, and when an idle flow has timed out.
 * Not part of the app.
 */
public final class ActivityCaptureRulesTest {
    private static int checks;
    private static int fails;

    private ActivityCaptureRulesTest() {}

    private static void yes(boolean ok, String what) {
        checks++;
        if (!ok) {
            fails++;
            System.out.println("FAIL " + what);
        }
    }

    public static void main(String[] args) {
        yes(ActivityCaptureRules.capturedPort(80), "port 80 is captured");
        yes(ActivityCaptureRules.capturedPort(443), "port 443 is captured");
        yes(!ActivityCaptureRules.capturedPort(22), "port 22 (ssh) is not captured");
        yes(!ActivityCaptureRules.capturedPort(53), "port 53 (dns) is not captured");
        yes(!ActivityCaptureRules.capturedPort(8443), "an unusual HTTPS port is not captured: only 80/443 for this first round");
        yes(!ActivityCaptureRules.capturedPort(0), "port 0 is not captured");
        yes(!ActivityCaptureRules.capturedPort(-1), "a negative port is not captured, not a crash");

        yes(ActivityCaptureRules.usesTls(443), "443 is sniffed as TLS");
        yes(!ActivityCaptureRules.usesTls(80), "80 is sniffed as plain HTTP, not TLS");

        yes(ActivityCaptureRules.decide(0, null) == ActivityCaptureRules.Outcome.WAIT_FOR_MORE, "no bytes yet, no host yet: keep waiting");
        yes(ActivityCaptureRules.decide(200, null) == ActivityCaptureRules.Outcome.WAIT_FOR_MORE,
                "well under the cap, no host yet: keep waiting");
        yes(ActivityCaptureRules.decide(1, "example.com") == ActivityCaptureRules.Outcome.SNIFFED,
                "a host found with hardly any bytes buffered is still a success: it does not wait for the cap");
        yes(ActivityCaptureRules.decide(ActivityCaptureRules.MAX_SNIFF_BYTES - 1, null) == ActivityCaptureRules.Outcome.WAIT_FOR_MORE,
                "one byte under the cap, no host yet: still waiting");
        yes(ActivityCaptureRules.decide(ActivityCaptureRules.MAX_SNIFF_BYTES, null) == ActivityCaptureRules.Outcome.GIVE_UP,
                "at the cap exactly, no host yet: give up");
        yes(ActivityCaptureRules.decide(ActivityCaptureRules.MAX_SNIFF_BYTES + 500, null) == ActivityCaptureRules.Outcome.GIVE_UP,
                "past the cap, no host yet: give up");
        yes(ActivityCaptureRules.decide(ActivityCaptureRules.MAX_SNIFF_BYTES, "example.com") == ActivityCaptureRules.Outcome.SNIFFED,
                "a host found exactly at the cap is still a success, not a give-up: the host check comes first");

        yes(!ActivityCaptureRules.flowTimedOut(0, 0), "no time has passed: not timed out");
        yes(!ActivityCaptureRules.flowTimedOut(0, ActivityCaptureRules.FLOW_IDLE_TIMEOUT_MS - 1), "one ms under the timeout: not yet");
        yes(ActivityCaptureRules.flowTimedOut(0, ActivityCaptureRules.FLOW_IDLE_TIMEOUT_MS), "exactly at the timeout: timed out");
        yes(ActivityCaptureRules.flowTimedOut(0, ActivityCaptureRules.FLOW_IDLE_TIMEOUT_MS + 1), "past the timeout: timed out");
        yes(!ActivityCaptureRules.flowTimedOut(1000, 999), "activity that looks like it is after 'now' (clock moved back) is not treated as timed out");

        System.out.println(checks + " checks, " + fails + " failed");
        if (fails > 0) {
            System.exit(1);
        }
    }
}
