package com.tj.linkmeter;

public final class EdgeSwipeTest {
    private static int checks;
    private static int failed;

    private static void check(boolean ok, String what) {
        checks++;
        if (!ok) {
            failed++;
            System.out.println("FAIL: " + what);
        }
    }

    public static void main(String[] a) {
        int w = 600;
        int edge = 22;
        check(EdgeSwipe.atEdge(599, w, edge) && EdgeSwipe.atEdge(578, w, edge), "inside the strip");
        check(!EdgeSwipe.atEdge(577, w, edge) && !EdgeSwipe.atEdge(300, w, edge), "outside the strip: straight to the app");
        check(!EdgeSwipe.atEdge(599, 0, edge), "no width yet: never held");
        int open = 28;
        int slop = 10;
        check(EdgeSwipe.moved(0, 0, open, slop) == EdgeSwipe.WAIT, "not moved: wait");
        check(EdgeSwipe.moved(5, 3, open, slop) == EdgeSwipe.WAIT, "a tap's wobble: wait");
        check(EdgeSwipe.moved(30, 4, open, slop) == EdgeSwipe.SWIPE, "left and level: panel");
        check(EdgeSwipe.moved(60, 25, open, slop) == EdgeSwipe.SWIPE, "left, a little slanted: panel");
        check(EdgeSwipe.moved(30, 20, open, slop) == EdgeSwipe.PASS, "as much down as left: the app's");
        check(EdgeSwipe.moved(2, 40, open, slop) == EdgeSwipe.PASS, "down the edge: the app's scroll");
        check(EdgeSwipe.moved(3, -40, open, slop) == EdgeSwipe.PASS, "up the edge: the app's scroll");
        check(EdgeSwipe.moved(-15, 0, open, slop) == EdgeSwipe.PASS, "to the right: the app's");
        check(EdgeSwipe.moved(20, 2, open, slop) == EdgeSwipe.WAIT, "left but not far yet: wait");
        check(EdgeSwipe.ended() == EdgeSwipe.PASS, "a tap at the edge reaches the app");
        check(EdgeSwipe.HOLD_MS > 100 && EdgeSwipe.HOLD_MS < 400, "held only briefly (a long press stays a long press)");
        // no movement can both open the panel and reach the app
        for (int dx = -80; dx <= 80; dx += 2) {
            for (int dy = -80; dy <= 80; dy += 2) {
                int r = EdgeSwipe.moved(dx, dy, open, slop);
                check(r == EdgeSwipe.WAIT || r == EdgeSwipe.SWIPE || r == EdgeSwipe.PASS, "one answer " + dx + "," + dy);
                if (r == EdgeSwipe.SWIPE) {
                    check(dx >= open && dx > 2 * Math.abs(dy), "a panel swipe is always left and mostly level " + dx + "," + dy);
                }
                if (Math.abs(dx) <= slop && Math.abs(dy) <= slop) {
                    check(r == EdgeSwipe.WAIT, "small wobble never decides " + dx + "," + dy);
                }
            }
        }
        System.out.println(checks + " checks, " + failed + " failed");
        if (failed > 0) {
            System.exit(1);
        }
    }
}
