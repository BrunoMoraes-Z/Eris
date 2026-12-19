// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.PlayerBridge;
import java.util.UUID;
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

    private ServerPlayer current() {
        return server.getPlayerList().getPlayer(uuid);
    }
}
