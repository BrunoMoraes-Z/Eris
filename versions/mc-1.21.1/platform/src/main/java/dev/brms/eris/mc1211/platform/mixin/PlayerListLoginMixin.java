// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.LifeNotes;
import dev.brms.eris.mc1211.platform.LoginPlaceMixinSupport;
import dev.brms.eris.mc1211.platform.PlatformHooks;
import dev.brms.eris.mc1211.platform.bridge.KickDelivery;
import net.minecraft.network.Connection;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** ADR-067: the place of a login, and the note that a player is leaving. */
@Mixin(value = PlayerList.class, priority = ProtectionMixinPriority.VALUE)
abstract class PlayerListLoginMixin {

    /**
     * Target: {@code saveAll}. Reason (ADR-072): a removal writes the quit save and then dismounts
     * the player while it is still listed, so a handler or a mod listener that saves everyone there
     * ({@code Server#savePlayers}, {@code /save-all}) would write the file again without the
     * vehicle, which leaves the world with the player. Only while plugins run.
     */
    @WrapWithCondition(
            method = "saveAll()V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/players/PlayerList;save("
                                            + "Lnet/minecraft/server/level/ServerPlayer;)V"),
            require = 1)
    private boolean eris$keepTheQuitSave(PlayerList list, ServerPlayer player) {
        return !PlatformHooks.KICK.active() || !((LifeNotes) player).eris$quitSaved();
    }

    /**
     * Target: the start of {@code placeNewPlayer}. Reason (ADR-072): a player object that a mod
     * puts back has not quit any more, and its writes count again.
     */
    @Inject(method = "placeNewPlayer", at = @At("HEAD"), require = 1)
    private void eris$forgetQuitSave(
            Connection connection,
            ServerPlayer player,
            CommonListenerCookie cookie,
            CallbackInfo callback) {
        ((LifeNotes) player).eris$forgetQuitSave();
    }

    /**
     * Target: the second {@code ServerLevel} local of {@code placeNewPlayer}, the world the player
     * joins, right after {@code setServerLevel}. Reason (ADR-067, {@code
     * PlayerSpawnLocationEvent}): the login packet, the game rules, the scoreboard, {@code
     * addNewPlayer} and the saved vehicle all read this local, so another world has to replace it.
     * Nothing else of the method is touched: the saved vehicle is loaded into the chosen world, as
     * on Paper.
     */
    @ModifyVariable(
            method = "placeNewPlayer",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerPlayer;setServerLevel(Lnet/minecraft/server/level/ServerLevel;)V",
                            shift = At.Shift.AFTER),
            ordinal = 1,
            require = 1)
    private ServerLevel eris$loginPlace(
            ServerLevel level, @Local(argsOnly = true) ServerPlayer player) {
        LoginPlaceMixinSupport.Place hook = LoginPlaceMixinSupport.place();
        // A local that is not the player's world is not the one this hook knows: leave it alone.
        if (hook == null || player.serverLevel() != level) {
            return level;
        }
        return hook.place(player, level);
    }

    /**
     * Target: the {@code save} call of {@code remove}. Reason (ADR-072): what changes the player or
     * its items after it is not in the file, so a plugin's write is refused from here on.
     */
    @Inject(
            method = "remove(Lnet/minecraft/server/level/ServerPlayer;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/players/PlayerList;save("
                                            + "Lnet/minecraft/server/level/ServerPlayer;)V",
                            shift = At.Shift.AFTER),
            require = 1)
    private void eris$noteQuitSave(ServerPlayer player, CallbackInfo callback) {
        ((LifeNotes) player).eris$noteQuitSave();
        KickDelivery.forget(player);
    }

    /**
     * Target: {@code remove}, the logout. Reason (ADR-067): the player is still listed while its
     * quit events run; a respawn then would leave a second player behind that no client owns.
     */
    @WrapMethod(method = "remove(Lnet/minecraft/server/level/ServerPlayer;)V", require = 1)
    private void eris$noteLeaving(ServerPlayer player, Operation<Void> original) {
        if (!PlatformHooks.RESPAWN.active()) {
            original.call(player);
            return;
        }
        LifeNotes notes = (LifeNotes) player;
        notes.eris$leaving(1);
        try {
            original.call(player);
        } finally {
            notes.eris$leaving(-1);
        }
    }
}
