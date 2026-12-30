package com.tj.linkmeter;

public class VideoRetryTest {
    static int fails, checks;

    static void check(boolean ok, String what) {
        checks++;
        if (!ok) {
            fails++;
            System.out.println("FAIL: " + what);
        }
    }

    public static void main(String[] a) {
        VideoRetry r = new VideoRetry();
        // never worked: two tries, then pictures
        check(r.ended(false, 0, 0) == 600, "first no-picture end: 0.6 s");
        check(r.ended(false, 1000, 0) == 1200, "second: 1.2 s");
        check(r.ended(false, 3000, 0) == -1, "third start with no picture: give up");
        check(r.nextReturn() == 20000 && r.nextReturn() == 40000 && r.nextReturn() == 80000, "back to video after 20, 40, 80 s");
        check(r.nextReturn() == 120000 && r.nextReturn() == 120000, "then every 2 minutes");
        r.nextReturn();
        r.nextReturn();
        check(r.nextReturn() == 120000, "five times at 2 minutes");
        check(r.nextReturn() == 300000 && r.nextReturn() == 300000, "then every 5 minutes");
        r.returning();
        check(r.ended(false, 0, 0) >= 0, "a try back gets a second start");
        check(r.ended(false, 1000, 0) == -1, "two starts back that show nothing go back to pictures");
        r.reset();
        r.picture(0);
        check(r.nextReturn() == 20000, "reset: returns start again");
        // worked: drops get a growing wait, never give up while pictures come
        r.reset();
        r.picture(0);
        check(r.ended(true, 5000, 0) == 600, "a drop after 5 s: 0.6 s");
        r.picture(6000);
        check(r.ended(true, 8000, 0) == 1200, "again soon: 1.2 s");
        r.picture(9000);
        check(r.ended(true, 10000, 0) == 2400, "2.4 s");
        r.picture(11000);
        check(r.ended(true, 12000, 0) == 5000, "5 s");
        r.picture(13000);
        check(r.ended(true, 14000, 0) == 5000, "never more than 5 s");
        r.picture(20000);
        check(r.ended(true, 60000, 0) == 600, "after 30 s of video the wait starts again");
        // worked, then the phone stops answering: six starts with no picture, then pictures
        long t = 70000;
        int tries = 0;
        long w;
        while ((w = r.ended(false, t, 0)) >= 0) {
            tries++;
            t += w;
            check(tries < 10, "gives up in the end");
            if (tries >= 10) {
                break;
            }
        }
        check(tries == VideoRetry.GIVE_UP_AFTER_WORKING - 1, "worked before: five more tries, then pictures (" + tries + ")");
        r.reset();
        check(r.ended(true, 0, 999) == 659, "jitter adds at most a tenth");
        check(r.ended(true, 0, -5) == 1200 && r.ended(true, 0, 99999) == 2639, "jitter kept in its range");
        // pre-release R5: a phone that never gave a picture is gone back to only three times; once video worked, always
        VideoRetry n = new VideoRetry();
        check(n.mayReturn(), "never worked: may go back at first");
        n.nextReturn();
        n.nextReturn();
        check(n.mayReturn(), "never worked: a third time");
        n.nextReturn();
        check(!n.mayReturn(), "never worked: not a fourth time");
        n.picture(0);
        check(n.mayReturn(), "a picture came: may go back again");
        for (int i = 0; i < 10; i++) {
            n.nextReturn();
        }
        check(n.mayReturn(), "worked once: back to video every time");
        // round 44: one picture and a break does not start the returns over; 30 s of video does
        VideoRetry q = new VideoRetry();
        q.picture(0);
        q.nextReturn();
        q.nextReturn();
        q.picture(1000);
        check(q.nextReturn() == 80000, "a first picture keeps the returns' count");
        q.picture(2000);
        q.ended(true, 40000, 0);
        check(q.nextReturn() == 20000, "after 30 s of video the returns start again");
        n.reset();
        check(n.mayReturn(), "reset: starts over");
        // round 76 (F12): a damaged picture starts the video again without counting its end (AppStream.ended returns before it asks for a
        // wait): the next picture and the next real drop see nothing of it
        VideoRetry d = new VideoRetry();
        d.picture(0);
        for (int i = 1; i <= 6; i++) {
            d.picture(i * 1000); // the start after a damaged picture
        }
        check(d.tries() == 0 && d.worked(), "six damaged pictures are no drops");
        check(d.ended(true, 7000, 0) == 600, "and the first real drop waits as the first one");
        System.out.println(checks + " checks, " + fails + " failed");
        if (fails > 0) {
            System.exit(1);
        }
    }
}
