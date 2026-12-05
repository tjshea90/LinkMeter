package com.tj.linkmeter;

import java.io.IOException;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * No Android in here (tested in tools/test/ActivityCryptoTest.java). The Activity Log's own password, separate from the device's
 * screen lock (the user's own words: "a password I make"; see docs/plan/progress/network-activity-log.md): a random AES-256 key
 * (the "log key") seals every row written to disk ({@link AesGcmSealer}); the log key itself is sealed ("wrapped") under a key
 * derived from the password by PBKDF2. Checking a password, or changing it, only ever touches the small wrapped copy of the log
 * key, never the log itself. A wrong password simply fails to unwrap (the AES-GCM tag does not verify, {@link #unwrap} throws);
 * nothing about the real password is ever stored, so there is nothing to recover it from, and no password means no log.
 */
final class ActivityCrypto {
    /** PBKDF2 rounds for a password made by this version. Stored per-password ({@link Cfg#activityIterations}) so a later
     * version can raise this without breaking a password made by an older one. */
    static final int ITERATIONS = 200_000;
    private static final int SALT_BYTES = 16;
    private static final int KEY_BITS = 256;
    private static final byte[] AAD = "linkmeter.activitylog.v1".getBytes();

    private ActivityCrypto() {}

    static byte[] randomSalt() {
        byte[] b = new byte[SALT_BYTES];
        new SecureRandom().nextBytes(b);
        return b;
    }

    /** A fresh, random log key: what every row on disk is sealed with. Independent of any password. */
    static SecretKey randomLogKey() {
        try {
            KeyGenerator g = KeyGenerator.getInstance("AES");
            g.init(KEY_BITS);
            return g.generateKey();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("AES is always available", e); // JCE guarantees this
        }
    }

    /** The key derived from a password and salt: used only to wrap/unwrap the log key, never to seal rows itself. */
    static SecretKey deriveKey(char[] password, byte[] salt, int iterations) throws IOException {
        try {
            PBEKeySpec spec = new PBEKeySpec(password, salt, iterations, KEY_BITS);
            try {
                SecretKeyFactory f = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
                byte[] bytes = f.generateSecret(spec).getEncoded();
                return new SecretKeySpec(bytes, "AES");
            } finally {
                spec.clearPassword();
            }
        } catch (GeneralSecurityException e) {
            throw new IOException("cannot derive a key from the password: " + e.getMessage(), e);
        }
    }

    /** Wraps (seals) the log key under the password-derived key, ready to store with {@link Cfg#setActivityPassword}. */
    static String wrap(SecretKey logKey, SecretKey passwordKey) throws IOException {
        byte[] sealed = new AesGcmSealer(passwordKey).seal(logKey.getEncoded(), AAD);
        return toBase64(sealed);
    }

    /** Recovers the log key, or throws IOException if the password was wrong (or the stored value is damaged). */
    static SecretKey unwrap(String wrappedBase64, SecretKey passwordKey) throws IOException {
        byte[] sealed = Base64.getDecoder().decode(wrappedBase64);
        byte[] raw = new AesGcmSealer(passwordKey).open(sealed, AAD);
        return new SecretKeySpec(raw, "AES");
    }

    static String toBase64(byte[] b) {
        return Base64.getEncoder().encodeToString(b);
    }
}
