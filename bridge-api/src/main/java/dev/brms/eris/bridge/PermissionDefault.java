// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/** The default of a registered node when no provider answers (Bukkit semantics). */
public enum PermissionDefault {
    /** Granted to everybody. */
    TRUE,
    /** Granted to nobody. */
    FALSE,
    /** Granted to operators only. */
    OP,
    /** Granted to everybody except operators. */
    NOT_OP
}
