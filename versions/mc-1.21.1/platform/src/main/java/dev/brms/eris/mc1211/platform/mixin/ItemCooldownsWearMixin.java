// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.logging.LogUtils;
import dev.brms.eris.mc1211.platform.WearMixinSupport;
import java.util.Map;
import net.minecraft.network.protocol.game.ClientboundCooldownPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemCooldowns;
import net.minecraft.world.item.ServerItemCooldowns;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/**
 * ADR-071 track I2: {@code PlayerItemCooldownEvent}. Target: {@code ItemCooldowns#addCooldown},
 * which {@code ServerItemCooldowns} inherits. Reason: every cooldown of a player, whoever starts
 * it, goes through it. A refused one is also taken off the client, which starts some on its own.
 */
@Mixin(value = ItemCooldowns.class, priority = ProtectionMixinPriority.VALUE)
abstract class ItemCooldownsWearMixin {

    @Shadow @Final private Map<Item, ?> cooldowns;
    @Shadow private int tickCount;

    @WrapMethod(method = "addCooldown", require = 1)
    private void eris$cooldown(Item item, int ticks, Operation<Void> original) {
        WearMixinSupport.Cooldown handler = WearMixinSupport.cooldown();
        if (handler == null || !((Object) this instanceof ServerItemCooldowns)) {
            original.call(item, ticks);
            return;
        }
        ServerPlayer player = ((ServerItemCooldownsAccess) this).eris$player();
        int answer = handler.ticks(player, item, ticks);
        if (answer != WearMixinSupport.REFUSED) {
            original.call(item, answer);
        } else if (player.connection != null) {
            // An older cooldown of the item still runs on the server and stays on the client.
            Object running = cooldowns.get(item);
            int left =
                    running == null
                            ? 0
                            : Math.max(
                                    0,
                                    ((CooldownInstanceAccess) running).eris$endTime() - tickCount);
            try {
                player.connection.send(new ClientboundCooldownPacket(item, left));
            } catch (RuntimeException failure) {
                // The refusal stands; only the client's bar is wrong.
                LogUtils.getLogger()
                        .error("Could not take a refused cooldown off a client", failure);
            }
        }
    }
}
