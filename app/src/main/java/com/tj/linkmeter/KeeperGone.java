package com.tj.linkmeter;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

/**
 * Phone only, ONE-TIME clean-up. Versions 0.2.23x to 0.2.24x started a "keeper": a small process of the shell user that stayed on the phone after
 * LinkMeter was closed, so the tablet could start LinkMeter again over the hotspot. That helper is gone from the app (it cost battery for nothing:
 * Bluetooth already carries the tablet's requests). An older version may have left one running; it survives an update of the app, so this asks
 * it to quit through its own door (the phone's loopback address, port 8766, the line its code understands). When nothing listens there, which is
 * every phone after the first start of this version, it costs one refused connection to the phone itself and nothing else.
 */
final class KeeperGone {
    private static final int OLD_PORT = 8766;

    private KeeperGone() {}

    static void stopOld() {
        Thread t = new Thread(() -> {
            try (Socket s = new Socket()) {
                s.connect(new InetSocketAddress("127.0.0.1", OLD_PORT), 500);
                s.setSoTimeout(1500);
                OutputStream out = s.getOutputStream();
                out.write("LMK local quit\n".getBytes(StandardCharsets.US_ASCII));
                out.flush();
                s.getInputStream().read(new byte[16]);
            } catch (IOException ignored) {
                // nothing is listening: there is no old keeper
            }
        }, "linkmeter-keeper-gone");
        t.setDaemon(true);
        t.start();
    }
}
