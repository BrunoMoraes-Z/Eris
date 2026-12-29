// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * A player is launched by a riptide trident. Main thread; a handler must not retain the instance.
 */
public record Riptide(PlayerBridge player, ItemSnapshot item, Vec3d velocity) {

    public Riptide {
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(item, "item");
        Objects.requireNonNull(velocity, "velocity");
    }
}
