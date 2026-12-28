// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.List;
import java.util.Optional;

/** A raid spawned a wave (ADR-070). */
public record RaidWave(RaidBridge raid, Optional<EntityBridge> leader, List<EntityBridge> raiders) {
    public RaidWave {
        raiders = List.copyOf(raiders);
    }
}
