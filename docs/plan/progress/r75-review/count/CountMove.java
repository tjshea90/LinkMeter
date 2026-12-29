package com.tj.linkmeter;
import java.io.*; import java.nio.file.Files; import java.util.*; import java.util.concurrent.atomic.*;
/** How many requests a move of N files in D folders from the phone costs (throwaway). */
public final class CountMove {
    public static void main(String[] a) throws Exception {
        File phone = Files.createTempDirectory("ph").toFile(), tab = Files.createTempDirectory("tb").toFile();
        int folders = Integer.parseInt(a[0]), per = Integer.parseInt(a[1]);
        for (int d = 0; d < folders; d++) { File x = new File(phone, "album/d" + d); x.mkdirs(); for (int f = 0; f < per; f++) Files.write(new File(x, "p" + f + ".jpg").toPath(), new byte[20000]); }
        FsProtocolTest.Server s = new FsProtocolTest.Server(phone); Client.portOverride = s.ss.getLocalPort();
        final RemoteStore.Link in = new PeerLink("127.0.0.1", FsProtocolTest.TOKEN); final TreeMap<String, Integer> n = new TreeMap<>();
        RemoteStore.Link l = new RemoteStore.Link() {
            void c(String t) { String k = t.replaceAll("\\?.*", ""); n.merge(k, 1, Integer::sum); }
            public Client.Resp call(String m, String t, int ms) throws IOException { c(t); return in.call(m, t, ms); }
            public Client.Stream get(String t, long o) throws IOException { c(t); return in.get(t, o); }
            public Client.Resp put(String t, InputStream x, long len, Client.Progress p) throws IOException { c(t); return in.put(t, x, len, p); }
        };
        RemoteStore ph = new RemoteStore(l, "phone"); DiskStore tb = new DiskStore(tab, "tab"); long t0 = System.nanoTime();
        TransferEngine.Plan p = TransferEngine.plan(ph, Collections.singletonList("/album")); TransferEngine.Result r = TransferEngine.run(p, ph, tb, "/", true, TransferEngine.Policy.BOTH, null, null, () -> false);
        int all = 0; for (int v : n.values()) all += v;
        System.out.println(folders + " folders x " + per + " files: " + r.summary(true) + " errors=" + r.errors + "; requests " + all + " " + n + "; " + (System.nanoTime() - t0) / 1_000_000 + " ms");
        System.exit(0);
    }
}
