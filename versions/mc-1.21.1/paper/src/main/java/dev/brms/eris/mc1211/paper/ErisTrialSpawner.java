// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.mc1211.paper.generated.UnsupportedTrialSpawner;

/**
 * The {@code TrialSpawner} state (ADR-071 W1). Its reads answer, neutrally where the bridge carries
 * nothing; writes without a contract are not implemented.
 */
@SuppressWarnings({"unchecked", "removal", "deprecation"}) // erased stubs inherited
public final class ErisTrialSpawner extends UnsupportedTrialSpawner {

    ErisTrialSpawner(ErisBlock block, ErisBlockData data, boolean placed, StateData pluginData) {
        super(block, data, placed, pluginData);
    }

    // What the bridge does not carry answers a neutral value: a read in a listener never throws.

    @Override
    public int getCooldownLength() {
        return 36000;
    }

    @Override
    public int getRequiredPlayerRange() {
        return 14;
    }

    @Override
    public boolean isOminous() {
        return getBlockData() instanceof org.bukkit.block.data.type.TrialSpawner data
                && data.isOminous();
    }

    @Override
    public java.util.Collection<org.bukkit.entity.Player> getTrackedPlayers() {
        return java.util.List.of();
    }

    @Override
    public java.util.Collection<org.bukkit.entity.Entity> getTrackedEntities() {
        return java.util.List.of();
    }

    @Override
    public boolean isTrackingPlayer(org.bukkit.entity.Player player) {
        return false;
    }

    @Override
    public boolean isTrackingEntity(org.bukkit.entity.Entity entity) {
        return false;
    }
}
