// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/** A player has respawned. Main thread; a handler must not retain the instance. */
public record PlayerRespawned(PlayerBridge player, LocationRecord location, boolean bed) {

    public PlayerRespawned {
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(location, "location");
    }
}
