import java.io.InputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** Runs on the simulated phone (app_process): "echo ADDR" answers on TCP and UDP 7007; "ask RELAY SECRET ADDR" uses LinkMeter's Fast Wi-Fi relay as the tablet does. */
public final class Probe {
    static byte[] key(String secret) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return Arrays.copyOf(mac.doFinal("linkmeter fast v1".getBytes(StandardCharsets.US_ASCII)), 16);
    }

    public static void main(String[] a) throws Exception {
        if (a[0].equals("echo")) {
            InetAddress me = InetAddress.getByName(a[1]);
            DatagramSocket u = new DatagramSocket(new InetSocketAddress(me, 7007));
            new Thread(() -> {
                byte[] b = new byte[2000];
                while (true) {
                    try {
                        DatagramPacket p = new DatagramPacket(b, b.length);
                        u.receive(p);
                        System.out.println("udp from " + p.getSocketAddress());
                        u.send(p);
                    } catch (Exception e) {
                        System.out.println("udp " + e);
                    }
                }
            }).start();
            ServerSocket ss = new ServerSocket(7007, 20, me);
            while (true) {
                try (Socket s = ss.accept()) {
                    byte[] b = new byte[100];
                    int n = s.getInputStream().read(b);
                    s.getOutputStream().write(b, 0, n);
                } catch (Exception e) {
                    System.out.println("tcp " + e);
                }
            }
        }
        byte[] key = key(a[2]);
        StringBuilder said = new StringBuilder();
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(a[1], 8767), 4000);
            s.setSoTimeout(6000);
            ByteBuffer h = ByteBuffer.allocate(27);
            h.put((byte) 'L').put((byte) 'M').put((byte) 'F').put((byte) 1).put(key).put((byte) 1).put(InetAddress.getByName(a[3]).getAddress()).putShort((short) 7007);
            s.getOutputStream().write(h.array());
            InputStream in = s.getInputStream();
            int first = in.read();
            s.getOutputStream().write("hello".getBytes());
            byte[] b = new byte[5];
            int n = first == 0 ? in.read(b) : -1;
            said.append(first == 0 && n == 5 ? "TCP ok" : "TCP NO (answer " + first + ", " + n + ")");
        } catch (Exception e) {
            said.append("TCP NO (").append(e.getMessage()).append(")");
        }
        try (DatagramSocket u = new DatagramSocket()) {
            u.setSoTimeout(1500);
            int got = 0;
            for (int i = 0; i < 4; i++) {
                ByteBuffer h = ByteBuffer.allocate(21);
                h.put(key, 0, 8).putShort((short) (100 + i)).put(InetAddress.getByName(a[3]).getAddress()).putShort((short) 7007).put("hello".getBytes());
                u.send(new DatagramPacket(h.array(), 21, InetAddress.getByName(a[1]), 8767));
                try {
                    DatagramPacket p = new DatagramPacket(new byte[2000], 2000);
                    u.receive(p);
                    got++;
                } catch (java.net.SocketTimeoutException e) {
                    // lost
                }
            }
            said.append(", UDP ").append(got).append(" of 4");
        }
        System.out.println(said);
        System.exit(0);
    }
}
