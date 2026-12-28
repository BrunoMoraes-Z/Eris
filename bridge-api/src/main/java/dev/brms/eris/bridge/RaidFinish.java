// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.List;

/** A raid ended (ADR-070). */
public record RaidFinish(RaidBridge raid, List<PlayerBridge> winners) {
    public RaidFinish {
        winners = List.copyOf(winners);
    }
}
