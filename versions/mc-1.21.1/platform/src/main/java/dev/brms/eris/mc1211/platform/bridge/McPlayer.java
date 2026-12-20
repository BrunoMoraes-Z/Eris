// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.GameModeKind;
import dev.brms.eris.bridge.InventoryBridge;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.OpenView;
import dev.brms.eris.bridge.PlayerBridge;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameType;

/**
 * A connected player, by UUID. The entity members come from {@link McLivingEntity}: the wrapper
 * holds a weak reference to the current {@code ServerPlayer}, refreshed by the bridge on respawn
 * (the game builds a new object then), and resolves it again from the player list on the server
 * thread when the cached one is gone. A player that has left makes every call a no-op.
 */
final class McPlayer extends McLivingEntity implements PlayerBridge {

    /** The vanilla operator level that stands in for "holds every permission". */
    static final int OP_LEVEL = 2;

    private final MinecraftServer server;
    private final String name;
    private final McPermissions permissions;

    McPlayer(ErisGameBridge bridge, ServerPlayer player, McPermissions permissions) {
        super(bridge, player);
        this.server = bridge.server();
        this.permissions = permissions;
        this.name = player.getGameProfile().getName();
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
        return permissions.check(uuid(), permission).orElse(false);
    }

    @Override
    public GameModeKind gameMode() {
        ServerPlayer player = current();
        if (player == null) {
            return GameModeKind.SURVIVAL;
        }
        return switch (player.gameMode.getGameModeForPlayer()) {
            case CREATIVE -> GameModeKind.CREATIVE;
            case ADVENTURE -> GameModeKind.ADVENTURE;
            case SPECTATOR -> GameModeKind.SPECTATOR;
            default -> GameModeKind.SURVIVAL;
        };
    }

    @Override
    public void setGameMode(GameModeKind mode) {
        bridge.requireMainThread("player game mode");
        ServerPlayer player = current();
        if (player != null) {
            player.setGameMode(
                    switch (mode) {
                        case CREATIVE -> GameType.CREATIVE;
                        case ADVENTURE -> GameType.ADVENTURE;
                        case SPECTATOR -> GameType.SPECTATOR;
                        case SURVIVAL -> GameType.SURVIVAL;
                    });
        }
    }

    @Override
    public int foodLevel() {
        ServerPlayer player = current();
        return player == null ? 0 : player.getFoodData().getFoodLevel();
    }

    @Override
    public void setFoodLevel(int level) {
        bridge.requireMainThread("player food level");
        ServerPlayer player = current();
        if (player != null) {
            player.getFoodData().setFoodLevel(Math.max(0, Math.min(20, level)));
        }
    }

    @Override
    public float saturation() {
        ServerPlayer player = current();
        return player == null ? 0 : player.getFoodData().getSaturationLevel();
    }

    @Override
    public void setSaturation(float saturation) {
        bridge.requireMainThread("player saturation");
        ServerPlayer player = current();
        if (player != null) {
            float clamped = Math.max(0, Math.min(saturation, player.getFoodData().getFoodLevel()));
            player.getFoodData().setSaturation(clamped);
        }
    }

    @Override
    public boolean allowFlight() {
        ServerPlayer player = current();
        // mayFly() also counts the CREATIVE_FLIGHT attribute mods use.
        return player != null && player.mayFly();
    }

    @Override
    @SuppressWarnings(
            "deprecation") // NeoForge: the field is still what the abilities packet carries
    public void setAllowFlight(boolean allow) {
        bridge.requireMainThread("player allow flight");
        ServerPlayer player = current();
        if (player != null) {
            player.getAbilities().mayfly = allow;
            if (!allow) {
                player.getAbilities().flying = false;
            }
            sendAbilities(player);
        }
    }

    @Override
    public boolean isFlying() {
        ServerPlayer player = current();
        return player != null && player.getAbilities().flying;
    }

    @Override
    public void setFlying(boolean flying) {
        bridge.requireMainThread("player flying");
        ServerPlayer player = current();
        if (player != null && player.mayFly()) {
            player.getAbilities().flying = flying;
            sendAbilities(player);
        }
    }

    private static void sendAbilities(ServerPlayer player) {
        // A player without a connection (an in-game test double) has no client to tell.
        if (player.connection != null) {
            player.onUpdateAbilities();
        }
    }

    @Override
    public void kick(String legacyReason) {
        bridge.requireMainThread("player kick");
        ServerPlayer player = current();
        if (player != null && player.connection != null) {
            net.minecraft.network.chat.Component reason = Texts.legacy(legacyReason);
            // The kick hook reports a plugin kick as PLUGIN; the game cannot tell from the message.
            LoginFlow.asPluginKick(() -> player.connection.disconnect(reason));
        }
    }

    @Override
    public Optional<LocationRecord> respawnPoint() {
        bridge.requireMainThread("player respawn point");
        ServerPlayer player = current();
        BlockPos pos = player == null ? null : player.getRespawnPosition();
        if (pos == null) {
            return Optional.empty();
        }
        Optional<ServerLevel> level =
                bridge.levelOf(player.getRespawnDimension().location().toString());
        if (level.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(
                new LocationRecord(
                        player.getRespawnDimension().location().toString(),
                        pos.getX() + 0.5,
                        pos.getY(),
                        pos.getZ() + 0.5,
                        player.getRespawnAngle(),
                        0));
    }

    private ServerPlayer current() {
        Entity entity = live();
        return entity instanceof ServerPlayer player ? player : null;
    }

    @Override
    public InventoryBridge inventory() {
        throw new UnsupportedOperationException("M3 platform implementation pending: inventory");
    }

    @Override
    public InventoryBridge enderChest() {
        throw new UnsupportedOperationException("M3 platform implementation pending: enderChest");
    }

    @Override
    public int heldSlot() {
        throw new UnsupportedOperationException("M3 platform implementation pending: heldSlot");
    }

    @Override
    public void setHeldSlot(int slot) {
        throw new UnsupportedOperationException("M3 platform implementation pending: setHeldSlot");
    }

    @Override
    public ItemSnapshot cursorItem() {
        throw new UnsupportedOperationException("M3 platform implementation pending: cursorItem");
    }

    @Override
    public void setCursorItem(ItemSnapshot stack) {
        throw new UnsupportedOperationException(
                "M3 platform implementation pending: setCursorItem");
    }

    @Override
    public OpenView openView() {
        throw new UnsupportedOperationException("M3 platform implementation pending: openView");
    }

    @Override
    public boolean open(InventoryBridge container, String legacyTitle) {
        throw new UnsupportedOperationException("M3 platform implementation pending: open");
    }

    @Override
    public void closeInventory() {
        throw new UnsupportedOperationException(
                "M3 platform implementation pending: closeInventory");
    }

    @Override
    public void updateInventory() {
        throw new UnsupportedOperationException(
                "M3 platform implementation pending: updateInventory");
    }
}
