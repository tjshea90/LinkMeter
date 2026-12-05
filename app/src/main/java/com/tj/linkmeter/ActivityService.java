package com.tj.linkmeter;

import android.content.Context;
import java.io.IOException;
import java.io.OutputStream;

/** Both devices: the entry point for /activity/* requests, this device's own rows (see ActivityApi). Symmetric,
 * unlike Calls/Texts: this runs on the phone and the tablet alike, whichever one is asked. */
final class ActivityService {
    private ActivityService() {}

    private static ActivityApi api;

    private static synchronized ActivityApi api(Context c) {
        if (api == null) {
            Context app = c.getApplicationContext();
            api = new ActivityApi(new ActivityApi.Backend() {
                @Override
                public boolean wanted() {
                    return Cfg.activityLogOn(app);
                }

                @Override
                public ActivityLog log() {
                    return ActivityVpn.runningLog;
                }

                @Override
                public void setChangeListener(Runnable r) {
                    ActivityVpn.onRowAppended = r;
                }
            });
        }
        return api;
    }

    /** Answers every /activity/* request. The caller has already checked that the other device is paired. */
    static void serve(Context c, Http.Req r, OutputStream out) throws IOException {
        FsHttp.write(api(c).handle(r.path, r.query), out);
    }
}
