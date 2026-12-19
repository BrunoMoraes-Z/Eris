// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.GameModeKind;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.bridge.TeleportRequest;
import dev.brms.eris.bridge.Vec3d;
import dev.brms.eris.bridge.WorldBridge;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * A connected player, by UUID. It holds no {@code ServerPlayer}: the game replaces that object on
 * respawn and dimension change, so every call resolves the current one from the player list (one
 * hash lookup). A player that has left makes every call a no-op.
 */
final class McPlayer implements PlayerBridge {

    /** The vanilla operator level that stands in for "holds every permission". */
    static final int OP_LEVEL = 2;

    private final MinecraftServer server;
    private final UUID uuid;
    private final String name;
    private final McPermissions permissions;

    McPlayer(MinecraftServer server, ServerPlayer player, McPermissions permissions) {
        this.server = server;
        this.permissions = permissions;
        this.uuid = player.getUUID();
        this.name = player.getGameProfile().getName();
    }

    @Override
    public UUID uuid() {
        return uuid;
    }

    @Override
    public Object nativeHandle() {
        return current();
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public void sendMessage(String legacyText) {
        ServerPlayer player = current();
        if (player != null) {
            player.sendSystemMessage(Texts.legacy(legacyText));
        }
    }

    @Override
    public void sendComponent(String componentJson) {
        ServerPlayer player = current();
        if (player != null) {
            player.sendSystemMessage(Texts.json(componentJson, server.registryAccess()));
        }
    }

    @Override
    public boolean hasPermission(String permission) {
        // The whole bridge chain: plugin and mod providers, then node defaults and op status.
        return permissions.check(uuid, permission).orElse(false);
    }

    // M2 platform track: the contract exists in bridge-api, the implementation is pending.

    @Override
    public int entityId() {
        throw M2Pending.of("McPlayer.entityId");
    }

    @Override
    public String typeKey() {
        throw M2Pending.of("McPlayer.typeKey");
    }

    @Override
    public LocationRecord location() {
        throw M2Pending.of("McPlayer.location");
    }

    @Override
    public Vec3d velocity() {
        throw M2Pending.of("McPlayer.velocity");
    }

    @Override
    public void setVelocity(Vec3d velocity) {
        throw M2Pending.of("McPlayer.setVelocity");
    }

    @Override
    public String worldKey() {
        throw M2Pending.of("McPlayer.worldKey");
    }

    @Override
    public Optional<WorldBridge> world() {
        throw M2Pending.of("McPlayer.world");
    }

    @Override
    public boolean isAlive() {
        throw M2Pending.of("McPlayer.isAlive");
    }

    @Override
    public Optional<String> customName() {
        throw M2Pending.of("McPlayer.customName");
    }

    @Override
    public void setCustomName(String legacyText) {
        throw M2Pending.of("McPlayer.setCustomName");
    }

    @Override
    public void remove() {
        throw M2Pending.of("McPlayer.remove");
    }

    @Override
    public List<EntityBridge> passengers() {
        throw M2Pending.of("McPlayer.passengers");
    }

    @Override
    public Optional<EntityBridge> vehicle() {
        throw M2Pending.of("McPlayer.vehicle");
    }

    @Override
    public boolean teleport(TeleportRequest request) {
        throw M2Pending.of("McPlayer.teleport");
    }

    @Override
    public CompletableFuture<Boolean> teleportAsync(TeleportRequest request) {
        throw M2Pending.of("McPlayer.teleportAsync");
    }

    @Override
    public double health() {
        throw M2Pending.of("McPlayer.health");
    }

    @Override
    public double maxHealth() {
        throw M2Pending.of("McPlayer.maxHealth");
    }

    @Override
    public void setHealth(double health) {
        throw M2Pending.of("McPlayer.setHealth");
    }

    @Override
    public GameModeKind gameMode() {
        throw M2Pending.of("McPlayer.gameMode");
    }

    @Override
    public void setGameMode(GameModeKind mode) {
        throw M2Pending.of("McPlayer.setGameMode");
    }

    @Override
    public int foodLevel() {
        throw M2Pending.of("McPlayer.foodLevel");
    }

    @Override
    public void setFoodLevel(int level) {
        throw M2Pending.of("McPlayer.setFoodLevel");
    }

    @Override
    public float saturation() {
        throw M2Pending.of("McPlayer.saturation");
    }

    @Override
    public void setSaturation(float saturation) {
        throw M2Pending.of("McPlayer.setSaturation");
    }

    @Override
    public boolean allowFlight() {
        throw M2Pending.of("McPlayer.allowFlight");
    }

    @Override
    public void setAllowFlight(boolean allow) {
        throw M2Pending.of("McPlayer.setAllowFlight");
    }

    @Override
    public boolean isFlying() {
        throw M2Pending.of("McPlayer.isFlying");
    }

    @Override
    public void setFlying(boolean flying) {
        throw M2Pending.of("McPlayer.setFlying");
    }

    @Override
    public void kick(String legacyReason) {
        throw M2Pending.of("McPlayer.kick");
    }

    @Override
    public Optional<LocationRecord> respawnPoint() {
        throw M2Pending.of("McPlayer.respawnPoint");
    }

    private ServerPlayer current() {
        return server.getPlayerList().getPlayer(uuid);
    }
}
