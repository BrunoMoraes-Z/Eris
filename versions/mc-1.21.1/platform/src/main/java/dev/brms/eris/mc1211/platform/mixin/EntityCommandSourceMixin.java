// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.brms.eris.mc1211.platform.PluginService;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.common.util.FakePlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: the {@code getPermissionLevel} call of {@code Entity#createCommandSourceStack}. Reason: a
 * fake player that carries an operator's UUID gets the operator's level in its own command source,
 * so a machine could run operator commands (ADR-040 section 6). While plugins run that source has
 * level 0. A command sign builds its own source with its fixed level, and without plugins the value
 * is the game's.
 */
@Mixin(value = Entity.class, priority = 1000)
abstract class EntityCommandSourceMixin {

    @ModifyExpressionValue(
            method = "createCommandSourceStack",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/entity/Entity;getPermissionLevel()I"),
            require = 1)
    private int eris$machineLevel(int original) {
        if (!PluginService.active()) {
            return original;
        }
        return (Object) this instanceof FakePlayer ? 0 : original;
    }
}
