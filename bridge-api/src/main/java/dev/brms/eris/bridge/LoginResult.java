// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * The verdict of a login step. The names are the vanilla reasons a login is refused; the Paper
 * binding maps them one to one onto the Bukkit result enums. A binding that meets a constant it
 * does not know (a future one) treats it as {@link #KICK_OTHER}.
 */
public enum LoginResult {
    ALLOWED,
    KICK_FULL,
    KICK_BANNED,
    KICK_WHITELIST,
    KICK_OTHER
}
