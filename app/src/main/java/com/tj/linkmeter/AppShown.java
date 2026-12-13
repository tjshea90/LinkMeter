package com.tj.linkmeter;

/**
 * Phone, round 44 (Mica K2): what the shown display holds after a switch that succeeded, as the "before" of the next switch. The one
 * app resumed on the display at the switch's last look is the truth; the app asked for only stands in when the look confirmed it and
 * saw no single app. "" (unknown) is the careful answer: DisplayTop.where then takes nothing for a hand-off, so the next switch is only
 * confirmed by its own app.
 */
final class AppShown {
    private AppShown() {
    }

    /**
     * @param pkg the app the switch asked for
     * @param sole the one app resumed on the display at the last look ("" when none or several)
     * @param soleListed whether that app has a launcher icon (an app of the tablet's list)
     * @param confirmed the look saw pkg there (or its hand-off)
     * @param superseded a newer switch came before the look could decide
     */
    static String after(String pkg, String sole, boolean soleListed, boolean confirmed, boolean superseded) {
        if (sole != null && !sole.isEmpty()) {
            if (sole.equals(pkg)) {
                return pkg;
            }
            if (superseded) {
                return ""; // the look came before pkg was up: what it saw is not what the display shows next
            }
            return confirmed && soleListed ? sole : ""; // a hand-off to an app of the list; a dialog or system screen is not known
        }
        return confirmed ? pkg : "";
    }
}
