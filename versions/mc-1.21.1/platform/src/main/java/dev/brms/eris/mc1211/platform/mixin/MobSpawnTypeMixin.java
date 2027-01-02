// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import dev.brms.eris.mc1211.platform.SpawnTypeCarrier;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.SpawnGroupData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * ADR-071 track A3, the reason of a spawn. Target: the tail of {@code Mob#finalizeSpawn}. Reason:
 * see {@link SpawnTypeCarrier}. Stores one reference.
 */
@Mixin(value = Mob.class, priority = ProtectionMixinPriority.VALUE)
abstract class MobSpawnTypeMixin implements SpawnTypeCarrier {

    @Unique private MobSpawnType eris$spawnedNow;

    @Inject(method = "finalizeSpawn", at = @At("TAIL"), require = 1)
    private void eris$spawnType(CallbackInfoReturnable<SpawnGroupData> ci) {
        eris$spawnedNow = ((Mob) (Object) this).getSpawnType();
    }

    @Override
    public MobSpawnType eris$spawnedNow() {
        return eris$spawnedNow;
    }

    @Override
    public void eris$spawnedAs(MobSpawnType type) {
        eris$spawnedNow = type;
    }
}
