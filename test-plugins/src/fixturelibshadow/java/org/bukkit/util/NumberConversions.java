// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.util;

/**
 * A class the server already has (it is in the Paper API): the server's copy must win over this one
 * when a plugin asks for it, because the library loader's parent is the server loader.
 */
public final class NumberConversions {

    public static final String WHO = "library";

    private NumberConversions() {}
}
