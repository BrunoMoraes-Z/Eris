// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.InputMixinSupport;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerAbilitiesPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.network.protocol.game.ServerboundRecipeBookChangeSettingsPacket;
import net.minecraft.network.protocol.game.ServerboundSwingPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Abilities;
import net.neoforged.neoforge.common.util.FakePlayer;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Sneak, sprint, flight, arm swing, recipe book settings and unknown entities (ADR-071 track A1),
 * each at the place Paper 1.21.1 asks it in the same handler. NeoForge has no event for any of
 * them. All handlers run on the server thread here; none changes anything while no plugin listens.
 */
@Mixin(value = ServerGamePacketListenerImpl.class, priority = ProtectionMixinPriority.VALUE)
abstract class ServerGamePacketListenerImplInputMixin {

    @Shadow public ServerPlayer player;

    /** Before the idle timer is reset: a refused command does nothing at all. */
    @Inject(
            method = "handlePlayerCommand",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerPlayer;resetLastActionTime()V"),
            cancellable = true,
            require = 1)
    private void eris$command(ServerboundPlayerCommandPacket packet, CallbackInfo ci) {
        InputMixinSupport.Toggles handler = InputMixinSupport.toggles();
        if (handler != null
                && !(player instanceof FakePlayer)
                && handler.command(player, packet.getAction())) {
            ci.cancel();
        }
    }

    /**
     * The write of {@code Abilities#flying}. A player who may not fly (NeoForge's {@code mayFly})
     * keeps the game's write and is not asked about; neither is a write that changes nothing.
     */
    @WrapWithCondition(
            method = "handlePlayerAbilities",
            at =
                    @At(
                            value = "FIELD",
                            target = "Lnet/minecraft/world/entity/player/Abilities;flying:Z",
                            opcode = Opcodes.PUTFIELD),
            require = 1)
    private boolean eris$flight(
            Abilities abilities,
            boolean flying,
            @Local(argsOnly = true) ServerboundPlayerAbilitiesPacket packet) {
        InputMixinSupport.Toggles handler = InputMixinSupport.toggles();
        if (handler == null
                || player instanceof FakePlayer
                || abilities.flying == flying
                || !player.mayFly()
                || !handler.flight(player, flying)) {
            return true;
        }
        // The client took off or landed already.
        player.onUpdateAbilities();
        return false;
    }

    @WrapWithCondition(
            method = "handleAnimate",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerPlayer;swing(Lnet/minecraft/world/InteractionHand;)V"),
            require = 1)
    private boolean eris$swing(
            ServerPlayer swinging,
            InteractionHand hand,
            @Local(argsOnly = true) ServerboundSwingPacket packet) {
        InputMixinSupport.Swings handler = InputMixinSupport.swings();
        // Paper drops the packet of a dead or sleeping player before its event.
        return handler == null
                || swinging instanceof FakePlayer
                || swinging.isDeadOrDying()
                || swinging.isSleeping()
                || !handler.swing(swinging, hand);
    }

    @Inject(
            method = "handleRecipeBookChangeSettingsPacket",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/stats/ServerRecipeBook;setBookSetting(Lnet/minecraft/world/inventory/RecipeBookType;ZZ)V"),
            require = 1)
    private void eris$recipeBook(
            ServerboundRecipeBookChangeSettingsPacket packet, CallbackInfo ci) {
        InputMixinSupport.RecipeBooks handler = InputMixinSupport.recipeBooks();
        if (handler != null && !(player instanceof FakePlayer)) {
            handler.changing(player, packet.getBookType(), packet.isOpen(), packet.isFiltering());
        }
    }

    /** After the sneak flag of the packet is applied, as Paper, and only when no entity matches. */
    @Inject(
            method = "handleInteract",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/server/level/ServerPlayer;setShiftKeyDown(Z)V",
                            shift = At.Shift.AFTER),
            require = 1)
    private void eris$unknownEntity(
            ServerboundInteractPacket packet, CallbackInfo ci, @Local Entity entity) {
        InputMixinSupport.UnknownEntities handler = InputMixinSupport.unknownEntities();
        if (handler != null
                && entity == null
                && !(player instanceof FakePlayer)
                && !player.isDeadOrDying()
                && !player.isSleeping()) {
            handler.used(
                    player, ((ServerboundInteractPacketAccess) packet).eris$entityId(), packet);
        }
    }
}
