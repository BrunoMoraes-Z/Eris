// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.authlib.GameProfile;
import dev.brms.eris.mc1211.platform.PlatformHooks;
import dev.brms.eris.mc1211.platform.bridge.LoginFlow;
import java.net.SocketAddress;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.server.network.ServerLoginPacketListenerImpl;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: {@code ServerLoginPacketListenerImpl} (the login phase). Reason: NeoForge has no event
 * between "the player authenticated" and "the player is placed", and the Paper events {@code
 * AsyncPlayerPreLoginEvent} and {@code PlayerLoginEvent} live exactly there.
 *
 * <ul>
 *   <li>{@code startClientVerification} (wrapped): the single funnel every successful
 *       authentication goes through, from the network thread (offline mode) or from the game's
 *       authenticator thread (online mode). With plugins it hands the continuation to the pre-login
 *       thread pool so neither the network thread nor the server thread ever waits for a plugin;
 *       the game's own 600 tick login timer keeps running meanwhile.
 *   <li>{@code verifyLoginAndFinishConnectionSetup} (wrapped call): vanilla checks bans, the
 *       whitelist and the player limit here and again when the configuration phase ends. While a
 *       login subscriber exists the first check is skipped so that {@code PlayerLoginEvent} can
 *       override the verdict; the second one stays and carries the verdict to the event. The game's
 *       next step, disconnecting an online session of the same profile, is skipped for a connection
 *       the game would have refused (vanilla's order: verdict first). Before the check, expired
 *       bans are removed: the game fails the first login after a ban ends (ADR-054).
 * </ul>
 *
 * With no plugins {@link PlatformHooks#LOGIN} is off and both handlers call the original.
 */
@Mixin(value = ServerLoginPacketListenerImpl.class, priority = 1000)
abstract class ServerLoginPacketListenerImplMixin {

    @Shadow @Final Connection connection;

    @Shadow @Final private boolean transferred;

    @Shadow
    public abstract void disconnect(Component reason);

    @Unique private volatile boolean eris$preLoginPending;

    /** The game would have refused this connection; the verdict is postponed, the kick is not. */
    // A plain field on purpose: it is written and read only by verifyLoginAndFinishConnectionSetup,
    // which runs on the server thread (the listener's tick).
    @Unique private boolean eris$deferredRefusal;

    @WrapMethod(method = "startClientVerification", require = 1)
    private void eris$preLogin(GameProfile profile, Operation<Void> original) {
        if (!PlatformHooks.LOGIN.active()) {
            original.call(profile);
            return;
        }
        if (eris$preLoginPending) {
            return; // a repeated hello while the plugins still decide
        }
        eris$preLoginPending = true;
        boolean async =
                LoginFlow.preLogin(
                        connection,
                        profile,
                        transferred,
                        use -> original.call(use),
                        refusal -> disconnect(refusal));
        if (!async) {
            eris$preLoginPending = false;
            original.call(profile);
        }
    }

    @WrapOperation(
            method = "verifyLoginAndFinishConnectionSetup",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/players/PlayerList;canPlayerLogin(Ljava/net/SocketAddress;Lcom/mojang/authlib/GameProfile;)Lnet/minecraft/network/chat/Component;"),
            require = 1)
    private Component eris$deferVerdict(
            PlayerList list,
            SocketAddress address,
            GameProfile profile,
            Operation<Component> original) {
        if (PlatformHooks.LOGIN.active()) {
            LoginFlow.dropExpiredBans(list, address, profile);
            if (LoginFlow.defersVerdict()) {
                // Decided in the configuration phase, after PlayerLoginEvent. What the game would
                // have said is remembered only to keep vanilla's order below.
                eris$deferredRefusal = original.call(list, address, profile) != null;
                if (eris$deferredRefusal) {
                    LoginFlow.markRefusedAtLogin(connection);
                }
                return null;
            }
        }
        return original.call(list, address, profile);
    }

    @WrapOperation(
            method = "verifyLoginAndFinishConnectionSetup",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/players/PlayerList;disconnectAllPlayersWithProfile(Lcom/mojang/authlib/GameProfile;)Z"),
            require = 1)
    private boolean eris$noKickForARefusedConnection(
            PlayerList list, GameProfile profile, Operation<Boolean> original) {
        if (eris$deferredRefusal) {
            // Vanilla refuses before it disconnects an online session of the same profile; a
            // connection it would have refused must never kick one. If a plugin lets the player in
            // later, the configuration phase's duplicate check still protects the online session.
            return false;
        }
        return original.call(list, profile);
    }
}
