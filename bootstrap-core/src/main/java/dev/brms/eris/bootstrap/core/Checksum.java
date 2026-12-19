// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap.core;

import java.util.Locale;
import java.util.Objects;

/**
 * A hash value with its algorithm. The hex digits are always lower case.
 *
 * @param algorithm how the value was computed
 * @param hex the digest as lower-case hexadecimal
 */
public record Checksum(Algorithm algorithm, String hex) {

    /** Hash algorithms Eris uses: SHA-1 because Mojang and Maven publish it, SHA-256 for locks. */
    public enum Algorithm {
        SHA1("SHA-1", 40),
        SHA256("SHA-256", 64);

        private final String jcaName;
        private final int hexLength;

        Algorithm(String jcaName, int hexLength) {
            this.jcaName = jcaName;
            this.hexLength = hexLength;
        }

        /** The name to pass to {@link java.security.MessageDigest#getInstance(String)}. */
        public String jcaName() {
            return jcaName;
        }

        /** Number of hexadecimal digits in a digest of this algorithm. */
        public int hexLength() {
            return hexLength;
        }
    }

    public Checksum {
        Objects.requireNonNull(algorithm, "algorithm");
        Objects.requireNonNull(hex, "hex");
        hex = hex.toLowerCase(Locale.ROOT);
        if (hex.length() != algorithm.hexLength() || !hex.chars().allMatch(Checksum::isHexDigit)) {
            throw new IllegalArgumentException(
                    "Invalid " + algorithm.jcaName() + " digest: '" + hex + "'");
        }
    }

    public static Checksum sha1(String hex) {
        return new Checksum(Algorithm.SHA1, hex);
    }

    public static Checksum sha256(String hex) {
        return new Checksum(Algorithm.SHA256, hex);
    }

    private static boolean isHexDigit(int c) {
        return (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f');
    }

    @Override
    public String toString() {
        return algorithm.jcaName() + ":" + hex;
    }
}
