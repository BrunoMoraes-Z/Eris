// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * The verdict of a login step. The names are the vanilla reasons a login is refused; the Paper
 * binding maps them one to one onto the Bukkit result enums.
 */
public enum LoginResult {
    ALLOWED,
    KICK_FULL,
    KICK_BANNED,
    KICK_WHITELIST,
    KICK_OTHER
}
