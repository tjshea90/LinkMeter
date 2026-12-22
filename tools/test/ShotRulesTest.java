package com.tj.linkmeter;

import java.util.Arrays;

/**
 * Tests the Screenshot button's rules (round 62, docs/SCREENSHOT.md): the folder, the kind and the name of a picture, the lines between the
 * phone app and its shell helper, and what is said when an app does not allow screenshots. Not part of the app.
 */
public final class ShotRulesTest {
    private static int checks;
    private static int fails;

    private ShotRulesTest() {}

    private static void eq(Object want, Object got, String what) {
        checks++;
        if (!String.valueOf(want).equals(String.valueOf(got))) {
            fails++;
            System.out.println("FAIL " + what + ": wanted " + want + " but got " + got);
        }
    }

    public static void main(String[] args) {
        places();
        names();
        lines();
        blocked();
        tablet();
        System.out.println(checks + " checks, " + fails + " failed");
        if (fails > 0) {
            System.exit(1);
        }
    }

    private static String place(String folder, String mime, String maker, boolean dcim, boolean pictures) {
        ShotRules.Place p = ShotRules.place(folder, mime, maker, dcim, pictures);
        return p.folder + p.ext + " " + p.mime();
    }

    private static void places() {
        String dj = "DCIM/Screenshots/jpg image/jpeg";
        String dp = "DCIM/Screenshots/png image/png";
        String pj = "Pictures/Screenshots/jpg image/jpeg";
        String pp = "Pictures/Screenshots/png image/png";
        // the phone's newest screenshot decides both, whatever the maker and whatever other folder is there
        eq(dj, place(ShotRules.DCIM, "image/jpeg", "samsung", true, true), "a Samsung as it comes");
        eq(dp, place(ShotRules.DCIM, "image/png", "samsung", true, false), "a Samsung set to PNG");
        eq(pp, place(ShotRules.PICTURES, "image/png", "Google", false, true), "a Pixel");
        eq(pj, place(ShotRules.PICTURES, "image/jpeg", "samsung", true, true), "a Samsung that keeps them under Pictures");
        eq(dj, place(ShotRules.DCIM, "image/heic", "Google", true, true), "another kind: jpg");
        eq(dj, place(ShotRules.DCIM, null, "samsung", true, true), "folder known, kind not");
        // none yet: the folder that is there, else the maker's
        eq(dj, place(null, null, "samsung", false, false), "a new Samsung");
        eq(dj, place(null, null, "Samsung ", true, true), "both folders, a Samsung");
        eq(pj, place(null, null, "samsung", false, true), "only the Pictures folder is there");
        eq(pp, place(null, null, "Google", false, false), "a new Pixel");
        eq(pp, place(null, null, "Google", true, true), "both folders, a Pixel");
        eq(dp, place(null, null, "Google", true, false), "only the DCIM folder is there");
        eq(pp, place(null, null, null, false, false), "no maker");
        // a folder that is not one of the two is never used
        eq(dj, place("Download/", "image/png", "samsung", false, false), "a stray folder says nothing");
    }

    private static void names() {
        String s = "20261222_091530";
        eq("Screenshot_20261222_091530.jpg", ShotRules.fileName(s, "", "jpg"), "no app");
        eq("Screenshot_20261222_091530.png", ShotRules.fileName(s, null, "png"), "null app");
        eq("Screenshot_20261222_091530_Claude Duet.jpg", ShotRules.fileName(s, "Claude Duet", "jpg"), "an app");
        eq("Screenshot_20261222_091530_a_b_c_d_e_f_g_h_i_j.jpg", ShotRules.fileName(s, "a/b\\c:d*e?f\"g<h>i|j", "jpg"), "signs a file cannot have");
        eq("Screenshot_20261222_091530_a_b.jpg", ShotRules.fileName(s, " a\nb. . ", "jpg"), "line break, spaces and dots at the end");
        eq("Screenshot_20261222_091530.jpg", ShotRules.fileName(s, " .. ", "jpg"), "nothing left of it");
        eq("Screenshot_20261222_091530_Música 中文 😀.jpg", ShotRules.fileName(s, "Música 中文 😀", "jpg"), "other alphabets stay");
        char[] many = new char[200];
        Arrays.fill(many, 'x');
        eq("Screenshot_".length() + 15 + 1 + 40 + 4, ShotRules.fileName(s, new String(many), "jpg").length(), "a long name is cut");
        StringBuilder smiles = new StringBuilder();
        for (int i = 0; i < 100; i++) {
            smiles.append("😀");
        }
        String cut = ShotRules.fileName(s, smiles.toString(), "jpg");
        eq(40, cut.codePointCount(cut.indexOf("_091530_") + 8, cut.length() - 4), "cut between characters, never inside one");
        eq("Screenshot_20261222_091530_a_b.jpg", ShotRules.fileName(s, "a\ud83db", "jpg"), "half a character");
    }

    private static String show(ShotRules.Answer a) {
        return a == null ? "null" : a.id + " ok=" + a.ok + " blocked=" + a.blocked + " " + a.w + "x" + a.h + " " + a.bytes + " " + a.black + " " + a.secure
                + " [" + a.how + "] [" + a.why + "]";
    }

    private static void lines() {
        eq("s 7 23 jpg", ShotRules.askLine(7, 23, "jpg"), "the request");
        eq("/data/local/tmp/linkmeter-shot-7.png", ShotRules.path(7, "png"), "the helper's file");
        eq("7 ok=true blocked=false 1080x2340 345678 12 false [window] []", show(ShotRules.parse(ShotRules.okLine(7, 1080, 2340, 345678, 12, false, "window"))), "taken");
        eq("8 ok=true blocked=false 600x912 9 100 true [mirror] []", show(ShotRules.parse(ShotRules.okLine(8, 600, 912, 9, 100, true, "mirror"))), "secure");
        eq("9 ok=false blocked=true 0x0 0 0 false [] []", show(ShotRules.parse(ShotRules.blockedLine(9))), "blocked");
        eq("10 ok=false blocked=false 0x0 0 0 false [] [No such: thing here]", show(ShotRules.parse(ShotRules.errLine(10, "No such:\nthing here\n"))), "failed, on one line");
        eq("11 ok=false blocked=false 0x0 0 0 false [] [no reason given]", show(ShotRules.parse(ShotRules.errLine(11, ""))), "failed without a reason");
        eq("12 ok=false blocked=false 0x0 0 0 false [] [null]", show(ShotRules.parse(ShotRules.errLine(12, null))), "failed with null");
        char[] many = new char[1000];
        Arrays.fill(many, 'x');
        eq(300, ShotRules.parse(ShotRules.errLine(13, new String(many))).why.length(), "a long reason is cut");
        for (String bad : new String[] {null, "", "SHOT", "SHOT ", "SHOT 1", "SHOT x OK 1 2 3 4 0 window", "SHOT 1 OK", "SHOT 1 OK 1 2 3 4 0",
            "SHOT 1 OK 1 2 3 4 0 window more", "SHOT 1 OK 0 2 3 4 0 window", "SHOT 1 OK 1 2 0 4 0 window", "SHOT 1 OK 1 b 3 4 0 window",
            "SHOT 1 BLOCKED x", "SHOT 1 WHAT", "SHOTS 1 BLOCKED", "ERR refused: d on display 0", "OK ready", "CLIP t abc"}) {
            eq("null", show(ShotRules.parse(bad)), "refused: " + bad);
        }
    }

    private static void blocked() {
        eq(true, ShotRules.blocked(true, true, 92), "a bank app fills the screen");
        eq(true, ShotRules.blocked(true, true, 50), "half of it");
        eq(false, ShotRules.blocked(true, true, 49), "a protected keyboard: the rest is worth saving");
        eq(false, ShotRules.blocked(true, false, 100), "a black screen of an app that allows it is saved");
        eq(false, ShotRules.blocked(false, false, 95), "mostly black, not known why: saved, with a word");
        eq(true, ShotRules.blocked(false, false, 96), "nothing but black, not known why");
        eq("", ShotRules.note(true, false, 100), "allowed: nothing to add, however dark");
        eq("", ShotRules.note(false, false, 84), "an ordinary dark app");
        eq(" It is mostly black: the app may not allow screenshots.", ShotRules.note(false, false, 85), "a word of doubt");
        eq(" The black part is an app that doesn't allow screenshots.", ShotRules.note(true, true, 20), "a protected part");
        eq(0, ShotRules.blackPercent(null), "no pixels");
        eq(0, ShotRules.blackPercent(new int[0]), "no pixels at all");
        eq(100, ShotRules.blackPercent(new int[] {0xff000000, 0, 0xff020202}), "black, clear black, nearly black");
        eq(0, ShotRules.blackPercent(new int[] {0xff030000, 0xff000300, 0xff000003, 0xffffffff}), "dark is not black, one colour at a time");
        eq(33, ShotRules.blackPercent(new int[] {0xff000000, 0xff101010, 0xffffffff}), "a third");
    }

    private static void tablet() {
        eq("Screenshot saved in the phone's gallery.", ShotRules.tabletText(true, "Screenshot saved in the phone's gallery."), "saved");
        eq("No screenshot: " + ShotRules.BLOCKED_TEXT, ShotRules.tabletText(false, ShotRules.BLOCKED_TEXT), "blocked");
        eq("The phone's LinkMeter is older and can't take screenshots yet. Update it on the phone first.", ShotRules.tabletText(false, "unknown request"), "an older phone app");
        eq("No screenshot: null", ShotRules.tabletText(false, null), "no text at all");
    }
}
