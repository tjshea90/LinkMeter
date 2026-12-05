package com.tj.linkmeter;

import java.io.IOException;
import javax.crypto.SecretKey;

/**
 * Tests ActivityCrypto (docs/plan/progress/network-activity-log.md): the right password recovers the log key, a wrong one
 * never does, changing the password re-wraps the same log key without touching it, and nothing about the real password or
 * the derived key leaks into the wrapped bytes that get stored. Not part of the app.
 */
public final class ActivityCryptoTest {
    private static int checks;
    private static int fails;

    private ActivityCryptoTest() {}

    private static void yes(boolean ok, String what) {
        checks++;
        if (!ok) {
            fails++;
            System.out.println("FAIL " + what);
        }
    }

    public static void main(String[] args) throws Exception {
        byte[] salt = ActivityCrypto.randomSalt();
        yes(salt.length == 16, "the salt is 16 bytes");
        byte[] salt2 = ActivityCrypto.randomSalt();
        yes(!java.util.Arrays.equals(salt, salt2), "two salts in a row are not the same");

        SecretKey logKey = ActivityCrypto.randomLogKey();
        yes(logKey.getEncoded().length == 32, "the log key is 256 bits");
        SecretKey logKey2 = ActivityCrypto.randomLogKey();
        yes(!java.util.Arrays.equals(logKey.getEncoded(), logKey2.getEncoded()), "two log keys in a row are not the same");

        char[] password = "correct horse battery staple".toCharArray();
        SecretKey passwordKey = ActivityCrypto.deriveKey(password, salt, 2000); // low rounds: the test, not the real app
        String wrapped = ActivityCrypto.wrap(logKey, passwordKey);
        yes(wrapped != null && !wrapped.isEmpty(), "wrapping produces something");
        yes(!containsKeyBytes(wrapped, logKey), "the wrapped text does not contain the plain log key");
        yes(!containsKeyBytes(wrapped, passwordKey), "the wrapped text does not contain the plain password-derived key either");

        SecretKey recovered = ActivityCrypto.unwrap(wrapped, passwordKey);
        yes(java.util.Arrays.equals(logKey.getEncoded(), recovered.getEncoded()), "the right password recovers exactly the same log key");

        // deriving the SAME password+salt+rounds again must give the same key (PBKDF2 is deterministic)
        SecretKey againSamePassword = ActivityCrypto.deriveKey("correct horse battery staple".toCharArray(), salt, 2000);
        SecretKey recoveredAgain = ActivityCrypto.unwrap(wrapped, againSamePassword);
        yes(java.util.Arrays.equals(logKey.getEncoded(), recoveredAgain.getEncoded()), "deriving the same password again still opens it");

        // a wrong password never opens it
        SecretKey wrongPassword = ActivityCrypto.deriveKey("Correct horse battery staple".toCharArray(), salt, 2000); // one letter differs
        yes(failsToOpen(wrapped, wrongPassword), "one wrong letter in the password never recovers the log key");

        SecretKey wrongSalt = ActivityCrypto.deriveKey(password, ActivityCrypto.randomSalt(), 2000);
        yes(failsToOpen(wrapped, wrongSalt), "the right password with the wrong salt never recovers the log key");

        SecretKey wrongRounds = ActivityCrypto.deriveKey(password, salt, 2001);
        yes(failsToOpen(wrapped, wrongRounds), "the right password with the wrong iteration count never recovers the log key");

        // damaged storage never recovers it either (a flipped byte, a truncated string)
        byte[] raw = java.util.Base64.getDecoder().decode(wrapped);
        raw[raw.length - 1] ^= 1;
        String damaged = java.util.Base64.getEncoder().encodeToString(raw);
        yes(failsToOpen(damaged, passwordKey), "a single flipped bit in the stored wrapped key is never accepted");
        yes(failsToOpen(wrapped.substring(0, wrapped.length() - 4), passwordKey), "a truncated stored wrapped key is never accepted");

        // changing the password re-wraps the SAME log key under a new password, old password no longer works
        byte[] newSalt = ActivityCrypto.randomSalt();
        char[] newPassword = "a different password entirely".toCharArray();
        SecretKey newPasswordKey = ActivityCrypto.deriveKey(newPassword, newSalt, 2000);
        String rewrapped = ActivityCrypto.wrap(logKey, newPasswordKey);
        SecretKey recoveredAfterChange = ActivityCrypto.unwrap(rewrapped, newPasswordKey);
        yes(java.util.Arrays.equals(logKey.getEncoded(), recoveredAfterChange.getEncoded()),
                "after changing the password, the new password recovers the SAME log key (the log itself is never re-sealed)");
        yes(failsToOpen(rewrapped, passwordKey), "after changing the password, the old password no longer opens the new wrapped copy");

        // two different log keys wrapped under the same password-derived key cannot be swapped and opened as each other
        SecretKey otherLogKey = ActivityCrypto.randomLogKey();
        String otherWrapped = ActivityCrypto.wrap(otherLogKey, passwordKey);
        SecretKey otherRecovered = ActivityCrypto.unwrap(otherWrapped, passwordKey);
        yes(!java.util.Arrays.equals(logKey.getEncoded(), otherRecovered.getEncoded()), "two different log keys stay different after wrap/unwrap");
        yes(java.util.Arrays.equals(otherLogKey.getEncoded(), otherRecovered.getEncoded()), "but each one still recovers correctly on its own");

        System.out.println(checks + " checks, " + fails + " failed");
        if (fails > 0) {
            System.exit(1);
        }
    }

    private static boolean failsToOpen(String wrapped, SecretKey key) {
        try {
            ActivityCrypto.unwrap(wrapped, key);
            return false;
        } catch (IOException expected) {
            return true;
        }
    }

    /** A crude leak check: the wrapped text (Base64) must not literally contain the raw key bytes (also Base64'd) anywhere. */
    private static boolean containsKeyBytes(String wrapped, SecretKey key) {
        String needle = ActivityCrypto.toBase64(key.getEncoded());
        return wrapped.contains(needle) || needle.contains(wrapped);
    }
}
