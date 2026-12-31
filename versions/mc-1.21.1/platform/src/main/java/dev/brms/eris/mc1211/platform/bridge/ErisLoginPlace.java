// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.bridge.PlayerSpawnLocation;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.mc1211.platform.LoginPlaceMixinSupport;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.common.util.FakePlayer;

/**
 * The login place (ADR-067): fired from {@code PlayerListLoginMixin} after the saved data was read
 * and before the client is told its world. Server thread only, apart from the subscriptions.
 */
final class ErisLoginPlace implements LoginPlaceMixinSupport.Place {

    private final ErisGameBridge bridge;
    private final System.Logger logger;
    private final SimpleHookPoint<PlayerSpawnLocation> hook;
    private final ActivatingHookPoint<PlayerSpawnLocation> active;
    private final Set<String> warned = new HashSet<>();
    // Guarded by this.
    private boolean closed;

    ErisLoginPlace(ErisGameBridge bridge, System.Logger logger) {
        this.bridge = bridge;
        this.logger = logger;
        this.hook = new SimpleHookPoint<>("player.spawnLocation", logger);
        this.active = new ActivatingHookPoint<>(hook, this::sync);
    }

    HookPoint<PlayerSpawnLocation> spawnLocation() {
        return active;
    }

    private synchronized void sync() {
        if (closed) {
            return;
        }
        if (hook.hasSubscribers()) {
            LoginPlaceMixinSupport.set(this);
        } else {
            LoginPlaceMixinSupport.clear(this);
        }
    }

    synchronized void close() {
        closed = true;
        LoginPlaceMixinSupport.clear(this);
    }

    @Override
    public ServerLevel place(ServerPlayer player, ServerLevel level) {
        if (!hook.hasSubscribers()
                || player instanceof FakePlayer
                || !bridge.server().isSameThread()
                || PromotionGuard.active()) {
            return level;
        }
        try {
            return ask(player, level);
        } catch (Throwable t) {
            logger.log(
                    System.Logger.Level.WARNING,
                    "Eris login place hook failed, the game's place stays: " + t);
            return player.serverLevel();
        }
    }

    private ServerLevel ask(ServerPlayer player, ServerLevel level) {
        LocationRecord original;
        try {
            original =
                    new LocationRecord(
                            level.dimension().location().toString(),
                            player.getX(),
                            player.getY(),
                            player.getZ(),
                            player.getYRot(),
                            player.getXRot());
        } catch (IllegalArgumentException notFinite) {
            return level;
        }
        // A wrapper an earlier login left behind would point at another object.
        PlayerBridge wrapper = bridge.wrap(player);
        bridge.refreshPlayer(player);
        PlayerSpawnLocation payload = new PlayerSpawnLocation(wrapper, original);
        hook.fire(payload);
        LocationRecord chosen = payload.location();
        if (chosen.equals(original)) {
            return level;
        }
        Optional<ServerLevel> target = bridge.levelOf(chosen.worldKey());
        if (target.isEmpty()) {
            if (warned.add(chosen.worldKey())) {
                logger.log(
                        System.Logger.Level.WARNING,
                        "A plugin chose login world {0}, which is not loaded; the game's choice"
                                + " stays",
                        chosen.worldKey());
            }
            return level;
        }
        ServerLevel destination = target.get();
        if (destination != level) {
            player.setServerLevel(destination);
        }
        // The five-argument form: the three-argument one reads the connection, which is not there.
        player.moveTo(chosen.x(), chosen.y(), chosen.z(), chosen.yaw(), chosen.pitch());
        player.setYHeadRot(chosen.yaw());
        bridge.refreshPlayer(player);
        return destination;
    }
}
