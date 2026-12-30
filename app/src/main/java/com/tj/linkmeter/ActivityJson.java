package com.tj.linkmeter;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** The wire shape of /activity/log (see ActivityApi). No Android in here. */
final class ActivityJson {
    private ActivityJson() {}

    static Map<String, Object> answer(boolean wanted, List<ActivityEntry> rows) {
        if (rows == null) {
            return Json.obj("wanted", wanted, "locked", true, "rows", new ArrayList<>());
        }
        List<Map<String, Object>> out = new ArrayList<>();
        for (ActivityEntry e : rows) {
            out.add(entry(e));
        }
        return Json.obj("wanted", wanted, "locked", false, "rows", out);
    }

    static Map<String, Object> entry(ActivityEntry e) {
        Map<String, Object> m = Json.obj("t", e.whenMs, "port", e.port, "app", e.app, "host", e.host);
        if (!e.title.isEmpty()) { // round 76 (F9): a browser row's title and full address, as docs/ACTIVITY_LOG.md promises; most rows have none
            m.put("title", e.title);
        }
        if (!e.path.isEmpty()) {
            m.put("path", e.path);
        }
        return m;
    }

    static ActivityEntry entryFrom(Map<String, Object> m) {
        return new ActivityEntry(Json.num(m, "t", 0), (int) Json.num(m, "port", 0), Json.str(m, "app", ""), Json.str(m, "host", ""),
                Json.str(m, "title", ""), Json.str(m, "path", ""));
    }
}
