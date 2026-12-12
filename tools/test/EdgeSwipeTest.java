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
        // round 42: only the middle band of the edge is held; the corners (menu at the top right, Send at the bottom right) go straight on
        int h = 973;
        check(EdgeSwipe.atEdge(590, 486, w, h, edge), "middle of the edge: held");
        check(EdgeSwipe.atEdge(590, 146, w, h, edge) && EdgeSwipe.atEdge(590, 827, w, h, edge), "the band's own ends are held");
        check(!EdgeSwipe.atEdge(590, 60, w, h, edge), "top right corner (an app's menu button): straight to the app");
        check(!EdgeSwipe.atEdge(590, 940, w, h, edge), "bottom right corner (a Send button): straight to the app");
        check(!EdgeSwipe.atEdge(300, 486, w, h, edge), "middle of the screen: straight to the app");
        check(!EdgeSwipe.atEdge(590, 486, w, 0, edge), "no height yet: never held");
        check(EdgeSwipe.BAND_BOTTOM - EdgeSwipe.BAND_TOP >= 0.6f, "the band stays tall enough to find (60% or more of the edge)");
        int sideways = 600;
        check((EdgeSwipe.BAND_BOTTOM - EdgeSwipe.BAND_TOP) * sideways > 56 * 4, "sideways the band is still several handles tall");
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
        check(EdgeSwipe.HOLD_MS > 100 && EdgeSwipe.HOLD_MS <= 250, "held only briefly (a long press stays a long press), long enough for a slow swipe");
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
