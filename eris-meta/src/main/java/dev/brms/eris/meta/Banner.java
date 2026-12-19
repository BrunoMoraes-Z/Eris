// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.meta;

/** Renders the startup banner (ASCII only). */
public final class Banner {

    private static final String ART =
            """
             _____ ____  ___ ____
            | ____|  _ \\|_ _/ ___|
            |  _| | |_) || |\\___ \\
            | |___|  _ < | | ___) |
            |_____|_| \\_\\___|____/
            """;

    private Banner() {}

    /** The banner for the running build, without a trailing newline. */
    public static String render(ErisVersion version, BannerInfo info) {
        return ART
                + "\n Eris "
                + version.value()
                + " | Minecraft "
                + info.minecraft()
                + " | NeoForge "
                + info.neoForge()
                + " | Java "
                + info.java();
    }
}
