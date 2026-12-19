// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.meta;

import java.util.Objects;

/**
 * Runtime facts shown in the banner. Minecraft and NeoForge versions only exist at runtime, so the
 * caller supplies them.
 *
 * @param minecraft Minecraft version, for example {@code 1.21.1}
 * @param neoForge NeoForge version, for example {@code 21.1.268}
 * @param java Java version of the running JVM
 */
public record BannerInfo(String minecraft, String neoForge, String java) {

    public BannerInfo {
        requirePrintableAscii("minecraft", minecraft);
        requirePrintableAscii("neoForge", neoForge);
        requirePrintableAscii("java", java);
    }

    /** Uses the version of the running JVM ({@link Runtime#version()}) for Java. */
    public static BannerInfo of(String minecraft, String neoForge) {
        Runtime.Version version = Runtime.version();
        return new BannerInfo(
                minecraft,
                neoForge,
                version.feature() + "." + version.interim() + "." + version.update());
    }

    private static void requirePrintableAscii(String name, String value) {
        Objects.requireNonNull(value, name);
        if (value.isBlank() || !value.chars().allMatch(c -> c >= 0x20 && c < 0x7f)) {
            throw new IllegalArgumentException(name + " must be non-blank printable ASCII");
        }
    }
}
