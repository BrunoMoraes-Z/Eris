// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;
import java.util.UUID;

/**
 * A ban of a player profile (ADR-054). The UUID is the identity: the game keys its list by it and
 * checks it at login. The name is only what the list shows.
 *
 * @param uuid the banned player
 * @param entry the ban; its {@code target} is the player's name, empty when nobody knows it
 */
public record ProfileBan(UUID uuid, BanEntry entry) {

    public ProfileBan {
        Objects.requireNonNull(uuid, "uuid");
        Objects.requireNonNull(entry, "entry");
    }
}
