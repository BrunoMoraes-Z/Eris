// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.brms.eris.mc1211.platform.LifeNotes;
import dev.brms.eris.mc1211.platform.PlatformHooks;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/**
 * Target: {@code ServerPlayer#die}. Reason (ADR-067): a plugin may ask to respawn while the death
 * runs, from the death event for example. A respawn then would copy the inventory to the new player
 * while the old one still drops it, so the respawn waits until the method returned. Also holds the
 * notes {@link PlayerListLoginMixin} writes.
 */
@Mixin(value = ServerPlayer.class, priority = ProtectionMixinPriority.VALUE)
abstract class ServerPlayerLifeMixin implements LifeNotes {

    @Unique private int eris$dyingDepth;
    @Unique private int eris$leavingDepth;
    @Unique private Runnable eris$respawnAfterDeath;
    @Unique private boolean eris$saved;

    @WrapMethod(method = "die(Lnet/minecraft/world/damagesource/DamageSource;)V", require = 1)
    private void eris$noteDeath(DamageSource source, Operation<Void> original) {
        if (!PlatformHooks.RESPAWN.active()) {
            original.call(source);
            return;
        }
        eris$dyingDepth++;
        try {
            original.call(source);
        } finally {
            if (--eris$dyingDepth == 0 && eris$respawnAfterDeath != null) {
                Runnable task = eris$respawnAfterDeath;
                eris$respawnAfterDeath = null;
                task.run();
            }
        }
    }

    @Override
    public boolean eris$isDying() {
        return eris$dyingDepth > 0;
    }

    @Override
    public void eris$afterDeath(Runnable task) {
        eris$respawnAfterDeath = task;
    }

    @Override
    public boolean eris$isLeaving() {
        return eris$leavingDepth > 0;
    }

    @Override
    public void eris$leaving(int delta) {
        eris$leavingDepth += delta;
    }

    @Override
    public boolean eris$quitSaved() {
        return eris$saved;
    }

    @Override
    public void eris$noteQuitSave() {
        eris$saved = true;
    }

    @Override
    public void eris$forgetQuitSave() {
        eris$saved = false;
    }
}
