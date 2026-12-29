package com.tj.linkmeter;
import java.io.File;
/** The phone's side of one version, for real (throwaway, review of round 75). */
public final class MixedServer {
    public static void main(String[] a) throws Exception {
        FsProtocolTest.Server s = new FsProtocolTest.Server(new File(a[0]));
        System.out.println("PORT " + s.ss.getLocalPort());
        while (System.in.read() >= 0) { }
        System.exit(0);
    }
}
