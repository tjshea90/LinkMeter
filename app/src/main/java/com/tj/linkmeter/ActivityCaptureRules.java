package com.tj.linkmeter;

/**
 * No Android in here (tested in tools/test/ActivityCaptureRulesTest.java). The capture engine's ({@code ActivityVpn}/
 * {@code ActivityFlow}, not yet written) per-flow DECISIONS, kept pure and tested on their own the same way {@link FastRules}
 * holds {@link FastVpn}'s decisions — so the logic a bug could silently get wrong is covered before anything touches a real
 * socket, which this sandbox cannot exercise at all.
 *
 * <p>Scope is deliberately narrow for this first round (see docs/plan/progress/network-activity-log.md, "Next" point 1):
 * only TCP to ports 80 and 443. Everything else must be excluded from the VPN's own routes (never relayed-and-ignored), so a
 * bug here can never put it at risk.
 */
final class ActivityCaptureRules {
    private ActivityCaptureRules() {}

    /** Whether a destination port is captured at all. Anything else must not even be routed through the VPN. */
    static boolean capturedPort(int port) {
        return port == 80 || port == 443;
    }

    /** A captured port's sniffer: the TLS ClientHello's SNI for 443, the plain HTTP {@code Host:} header for 80. */
    static boolean usesTls(int port) {
        return port == 443;
    }

    /** How many bytes of a new connection to buffer, at most, looking for a hostname before giving up and splicing the rest
     * through untouched. A real ClientHello or an HTTP request's headers are typically well under 1 KiB; this is comfortably
     * past that without ever buffering one connection's data without bound. */
    static final int MAX_SNIFF_BYTES = 16 * 1024;

    /** A flow that gets no byte from either side for this long is torn down: not a sniffing decision, but the same kind of
     * bound (never let one idle connection's bookkeeping live forever). Short enough that a VPN restart does not pile up
     * stale flows, long enough not to cut a slow but live connection. */
    static final long FLOW_IDLE_TIMEOUT_MS = 2 * 60_000L;

    /** What a new flow's sniffing should do next. WAIT_FOR_MORE: keep buffering, nothing to log yet. SNIFFED: a hostname was
     * found — log it, then splice the rest of the connection through untouched. GIVE_UP: no hostname was found within
     * {@link #MAX_SNIFF_BYTES}; flush what was buffered and splice the rest through untouched, logging nothing for this
     * connection. */
    enum Outcome { WAIT_FOR_MORE, SNIFFED, GIVE_UP }

    /** {@code bufferedLen}: bytes buffered so far for this flow. {@code host}: what the sniffer returned on those bytes
     * (null if no hostname found yet). */
    static Outcome decide(int bufferedLen, String host) {
        if (host != null) {
            return Outcome.SNIFFED;
        }
        if (bufferedLen >= MAX_SNIFF_BYTES) {
            return Outcome.GIVE_UP;
        }
        return Outcome.WAIT_FOR_MORE;
    }

    /** Whether a flow idle since {@code lastActivityMs} should be torn down, as of {@code nowMs}. */
    static boolean flowTimedOut(long lastActivityMs, long nowMs) {
        return nowMs - lastActivityMs >= FLOW_IDLE_TIMEOUT_MS;
    }
}
