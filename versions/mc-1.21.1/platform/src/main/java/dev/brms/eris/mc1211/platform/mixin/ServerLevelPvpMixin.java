// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import dev.brms.eris.mc1211.platform.LevelPvpOverride;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/**
 * Target: {@code ServerLevel} (one field, no injector). Reason: ADR-058 {@code World#setPVP} is per
 * dimension, and the game only has the server's rule.
 */
@Mixin(value = ServerLevel.class, priority = PvpMixinPriority.VALUE)
abstract class ServerLevelPvpMixin implements LevelPvpOverride {

    // Volatile: WorldBridge#pvpAllowed is read off the server thread.
    @Unique private volatile Boolean eris$pvp;

    @Override
    public Boolean eris$pvpOverride() {
        return eris$pvp;
    }

    @Override
    public void eris$pvpOverride(Boolean allowed) {
        eris$pvp = allowed;
    }
}
