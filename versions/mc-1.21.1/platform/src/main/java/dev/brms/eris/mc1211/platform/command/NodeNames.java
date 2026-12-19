// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.command;

import java.util.Locale;

/** The {@code command.<path>} naming scheme, identical to FTB Ranks except for lower-casing. */
public final class NodeNames {

    /** Prefix of every command permission node. */
    public static final String PREFIX = "command.";

    private NodeNames() {}

    /** One path segment: lower case, {@code *} spelled {@code all}. */
    static String segment(String name) {
        return name.toLowerCase(Locale.ROOT).replace("*", "all");
    }

    /** The path of a child below {@code parentPath} (empty for the root). */
    static String child(String parentPath, String name) {
        String segment = segment(name);
        return parentPath.isEmpty() ? segment : parentPath + "." + segment;
    }
}
