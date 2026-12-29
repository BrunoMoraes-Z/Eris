// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;
import java.util.Optional;

/**
 * A client acted on an entity the server does not have. Main thread; a handler must not retain the
 * instance.
 */
public record UnknownEntityUse(
        PlayerBridge player, int entityId, boolean attack, boolean offHand, Optional<Vec3d> point) {

    public UnknownEntityUse {
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(point, "point");
    }
}
