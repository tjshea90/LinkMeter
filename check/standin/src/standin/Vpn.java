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
        String what = i == null || i.getAction() == null ? "" : i.getAction();
        boolean on = what.startsWith("on");
        try {
            if (on && up == null) {
                Thread.sleep(700); // a real one takes a moment
                if (VpnService.prepare(this) != null) { // (also makes this app the owner of the phone's VPN place)
                    Log.w("standin", "Android has not allowed the VPN");
                }
                Builder b = new Builder().setSession("stand-in").addAddress("172.16.0.2", 32).setMtu(1280);
                if (getPackageName().endsWith("dns")) {
                    b.addRoute("1.1.1.1", 32).addDnsServer("1.1.1.1");
                } else {
                    b.addRoute("0.0.0.0", 0);
                    if (!new java.io.File("/data/local/tmp/everything").exists() && android.os.Build.VERSION.SDK_INT >= 33) { // as Cloudflare documents WARP: private networks stay out of it
                        for (String net : new String[] {"10.0.0.0/8", "172.16.0.0/12", "192.168.0.0/16"}) {
                            b.excludeRoute(new android.net.IpPrefix(java.net.InetAddress.getByName(net.split("/")[0]), Integer.parseInt(net.split("/")[1])));
                        }
                    }
                }
                up = b.establish();
            } else if (!on && up != null) {
                up.close();
                up = null;
            }
        } catch (Exception e) {
            Log.e("standin", "vpn", e);
        }
        Log.i("standin", getPackageName() + " asked " + what + ", vpn up: " + (up != null));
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
