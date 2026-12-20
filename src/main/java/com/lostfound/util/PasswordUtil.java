package com.lostfound.util;

import org.mindrot.jbcrypt.BCrypt;

/**
 * BCrypt password hashing and verification utility.
 * Never logs or stores plaintext passwords.
 */
public final class PasswordUtil {

    // Work factor 12 provides strong brute-force resistance while staying responsive
    private static final int BCRYPT_WORK_FACTOR = 12;

    // Pre-computed BCrypt hash used for dummy verification to reduce user-enumeration timing leaks
    private static final String DUMMY_HASH =
            BCrypt.hashpw("dummy-timing-equalization-password", BCrypt.gensalt(BCRYPT_WORK_FACTOR));

    private PasswordUtil() {
        // Utility class: prevent instantiation
    }

    public static String hashPassword(String plainPassword) {
        return BCrypt.hashpw(plainPassword, BCrypt.gensalt(BCRYPT_WORK_FACTOR));
    }

    public static boolean verifyPassword(String plainPassword, String storedHash) {
        if (plainPassword == null || storedHash == null) {
            return false;
        }
        if (!storedHash.startsWith("$2a$") && !storedHash.startsWith("$2b$") && !storedHash.startsWith("$2y$")) {
            return false;
        }
        try {
            return BCrypt.checkpw(plainPassword, storedHash);
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /**
     * Runs a constant-cost BCrypt check when a user record is not found so
     * response timing resembles a wrong-password check.
     */
    public static void verifyDummy(String plainPassword) {
        try {
            BCrypt.checkpw(plainPassword == null ? "" : plainPassword, DUMMY_HASH);
        } catch (IllegalArgumentException ignored) {
            // Intentionally ignored
        }
    }
}
