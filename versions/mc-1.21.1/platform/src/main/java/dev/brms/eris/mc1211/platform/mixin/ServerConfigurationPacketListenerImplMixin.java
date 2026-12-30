// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.authlib.GameProfile;
import dev.brms.eris.mc1211.platform.InputMixinSupport;
import dev.brms.eris.mc1211.platform.PlatformHooks;
import dev.brms.eris.mc1211.platform.bridge.LoginFlow;
import java.net.SocketAddress;
import java.util.UUID;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerConfigurationPacketListenerImpl;
import net.minecraft.server.players.PlayerList;
import net.neoforged.neoforge.common.util.FakePlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: {@code ServerConfigurationPacketListenerImpl#handleConfigurationFinished}, the last step
 * before the game places the player. Reason: {@code PlayerLoginEvent} needs the player object
 * (created from the client information that only arrives during configuration) and the game's own
 * ban, whitelist and limit verdict, and its outcome decides whether the player is placed.
 *
 * <ul>
 *   <li>{@code canPlayerLogin} (wrapped call): expired bans are removed first, because the game
 *       fails the first login after a ban ends (ADR-054). The verdict then goes through {@code
 *       LoginFlow#login}, which creates the {@code ServerPlayer}, fires the hook and returns the
 *       final refusal (the game then disconnects with it, exactly as for a ban);
 *   <li>{@code getPlayerForLogin} (wrapped call): reuses that player, so the object plugins saw is
 *       the one that joins and no second player is built;
 *   <li>{@code placeNewPlayer} (wrapped call): lets the platform forget the wrapper when placing
 *       fails, so a stale permissible never survives into the next login.
 *   <li>{@code getPlayerForLogin} (the same wrap): the client settings events of a login, which
 *       Paper raises there (ADR-071 track A1);
 * </ul>
 *
 * With no plugins {@link PlatformHooks#LOGIN} is off and every handler calls the original.
 */
@Mixin(value = ServerConfigurationPacketListenerImpl.class, priority = 1000)
abstract class ServerConfigurationPacketListenerImplMixin {

    @Shadow private ClientInformation clientInformation;

    @Unique private ServerPlayer eris$player;

    @WrapOperation(
            method = "handleConfigurationFinished",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/players/PlayerList;canPlayerLogin(Ljava/net/SocketAddress;Lcom/mojang/authlib/GameProfile;)Lnet/minecraft/network/chat/Component;"),
            require = 1)
    private Component eris$login(
            PlayerList list,
            SocketAddress address,
            GameProfile profile,
            Operation<Component> original) {
        if (!PlatformHooks.LOGIN.active()) {
            return original.call(list, address, profile);
        }
        LoginFlow.dropExpiredBans(list, address, profile);
        LoginFlow.Verdict verdict = LoginFlow.check(() -> original.call(list, address, profile));
        LoginFlow.LoginDecision decision =
                LoginFlow.loginChecked(list, address, profile, clientInformation, verdict);
        Component refusal = decision == null ? verdict.refusal() : decision.refusal();
        if (decision != null) {
            eris$player = decision.player();
        }
        if (refusal == null) {
            // A connection the game refused in the login phase and a plugin let in: its postponed
            // duplicate-session step runs now, as the game would have run it.
            refusal =
                    LoginFlow.resolveDuplicate(
                            list,
                            profile,
                            ((ServerConfigurationPacketListenerImpl) (Object) this)
                                    .getConnection());
        }
        return refusal;
    }

    @WrapOperation(
            method = "handleConfigurationFinished",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/players/PlayerList;getPlayer(Ljava/util/UUID;)Lnet/minecraft/server/level/ServerPlayer;"),
            require = 1)
    private ServerPlayer eris$duplicateCheck(
            PlayerList list, UUID id, Operation<ServerPlayer> original) {
        if (PlatformHooks.LOGIN.active()
                && LoginFlow.duplicatePostponed(
                        ((ServerConfigurationPacketListenerImpl) (Object) this).getConnection())) {
            return null; // the login hook decides first; see eris$login
        }
        return original.call(list, id);
    }

    @WrapOperation(
            method = "handleConfigurationFinished",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/players/PlayerList;getPlayerForLogin(Lcom/mojang/authlib/GameProfile;Lnet/minecraft/server/level/ClientInformation;)Lnet/minecraft/server/level/ServerPlayer;"),
            require = 1)
    private ServerPlayer eris$samePlayer(
            PlayerList list,
            GameProfile profile,
            ClientInformation information,
            Operation<ServerPlayer> original) {
        ServerPlayer made = eris$player;
        if (made != null) {
            eris$player = null;
        } else {
            made = original.call(list, profile, information);
        }
        // Paper raises the client settings events here, before the player is placed (ADR-071).
        InputMixinSupport.Options options = InputMixinSupport.options();
        if (options != null && !(made instanceof FakePlayer)) {
            options.login(made, information);
        }
        return made;
    }

    @WrapOperation(
            method = "handleConfigurationFinished",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/players/PlayerList;placeNewPlayer(Lnet/minecraft/network/Connection;Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/server/network/CommonListenerCookie;)V"),
            require = 1)
    private void eris$placed(
            PlayerList list,
            Connection connection,
            ServerPlayer player,
            CommonListenerCookie cookie,
            Operation<Void> original) {
        try {
            original.call(list, connection, player, cookie);
        } catch (Throwable t) {
            if (PlatformHooks.LOGIN.active()) {
                LoginFlow.placementFailed(player);
            }
            throw t;
        }
    }
}
