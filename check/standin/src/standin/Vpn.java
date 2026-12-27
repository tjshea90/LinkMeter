package standin;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Intent;
import android.net.VpnService;
import android.os.ParcelFileDescriptor;
import android.util.Log;

/** Stands in for a VPN app on a simulated phone: takes all of the internet and carries nothing. */
public class Vpn extends VpnService {
    static ParcelFileDescriptor up;

    @Override
    public int onStartCommand(Intent i, int flags, int id) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("v", "VPN", NotificationManager.IMPORTANCE_LOW));
        startForeground(1, new Notification.Builder(this, "v").setSmallIcon(android.R.drawable.ic_lock_lock).setContentTitle("stand-in").build());
        boolean on = i != null && "on".equals(i.getAction());
        try {
            if (on && up == null) {
                Thread.sleep(700); // a real one takes a moment
                Builder b = new Builder().setSession("stand-in").addAddress("172.16.0.2", 32).setMtu(1280);
                if (getPackageName().endsWith("dns")) {
                    b.addRoute("1.1.1.1", 32).addDnsServer("1.1.1.1");
                } else {
                    b.addRoute("0.0.0.0", 0);
                }
                up = b.establish();
            } else if (!on && up != null) {
                up.close();
                up = null;
            }
        } catch (Exception e) {
            Log.e("standin", "vpn", e);
        }
        Log.i("standin", getPackageName() + " asked " + (on ? "on" : "off") + ", vpn up: " + (up != null));
        Tile.show(this);
        if (up == null) {
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    @Override
    public void onRevoke() {
        Log.i("standin", getPackageName() + " lost the VPN place");
        try {
            if (up != null) {
                up.close();
            }
        } catch (java.io.IOException ignored) {
            // gone anyway
        }
        up = null;
        Tile.show(this);
        stopSelf();
    }
}
