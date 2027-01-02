// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.brms.eris.bridge.InventoryClose;
import dev.brms.eris.mc1211.platform.InventoryMixinSupport;
import net.minecraft.network.protocol.game.ClientboundContainerClosePacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.inventory.AbstractContainerMenu;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Target: {@code ServerPlayer#doCloseContainer}. Reason (ADR-069): Paper fires {@code
 * InventoryCloseEvent} before the menu is removed, so that a handler can empty a crafting grid
 * before the game gives it back. NeoForge's close event comes after, and stays where it is.
 *
 * <p>Target: the end of {@code ServerPlayer#die}. Reason (ADR-071): the menu a player dies with is
 * closed while a plugin listens, after the drops, as on Paper.
 */
@Mixin(value = ServerPlayer.class, priority = ProtectionMixinPriority.VALUE)
abstract class ServerPlayerCloseMixin {

    /** The menu whose close handlers are running, so that a close from inside fires nothing. */
    @Unique private AbstractContainerMenu eris$closing;

    @WrapMethod(method = "doCloseContainer()V", require = 1)
    private void eris$beforeClose(Operation<Void> original) {
        InventoryMixinSupport.Closing handler = InventoryMixinSupport.closing();
        ServerPlayer player = (ServerPlayer) (Object) this;
        AbstractContainerMenu menu = player.containerMenu;
        if (handler == null) {
            original.call();
            return;
        }
        // Taken first: a close that a handler of this one makes has its own note or none.
        InventoryClose.Reason reason = InventoryMixinSupport.takeReason(player);
        if (eris$closing == menu) {
            handler.removing(player, () -> original.call());
            return;
        }
        AbstractContainerMenu outer = eris$closing;
        eris$closing = menu;
        try {
            handler.closing(player, menu, reason);
            AbstractContainerMenu now = player.containerMenu;
            if (now != menu) {
                if (now == player.inventoryMenu) {
                    return; // the handler closed it
                }
                // The handler opened another menu. It is closed too, as on Paper, which closes
                // whatever is open after the event; left open, a caller that is about to open its
                // own menu would drop it without removing it, with what is in it.
                player.connection.send(new ClientboundContainerClosePacket(now.containerId));
            }
            handler.removing(player, () -> original.call());
        } finally {
            eris$closing = outer;
        }
    }

    /** The last return only: a cancelled death leaves earlier, and keeps its menu. */
    @Inject(
            method = "die(Lnet/minecraft/world/damagesource/DamageSource;)V",
            at = @At("TAIL"),
            require = 1)
    private void eris$closeAtDeath(DamageSource source, CallbackInfo callback) {
        InventoryMixinSupport.Closing handler = InventoryMixinSupport.closing();
        if (handler != null) {
            handler.atDeath((ServerPlayer) (Object) this);
        }
    }
}
