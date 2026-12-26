// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.MachineIdentity;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedPlayer;
import java.util.List;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import org.bukkit.Server;
import org.bukkit.entity.Player;
import org.bukkit.metadata.MetadataValue;
import org.bukkit.permissions.Permission;
import org.bukkit.plugin.Plugin;

/**
 * The {@code Player} plugins see for a mod machine (ADR-040 section 3): the identity of the machine
 * and nothing else. It is never in the player cache and never attached to permissions, so nothing
 * that is keyed by UUID can make it its owner. It is equal only to itself.
 */
@SuppressWarnings({"unchecked", "deprecation", "removal", "rawtypes"}) // erased stubs
public final class ErisMachinePlayer extends UnsupportedPlayer {

    private final ErisServer server;
    private final MachineIdentity identity;

    ErisMachinePlayer(ErisServer server, PlayerBridge bridge, MachineIdentity identity) {
        super(server, bridge);
        this.server = server;
        this.identity = identity;
    }

    @Override
    public UUID getUniqueId() {
        return identity.uuid();
    }

    @Override
    public String getName() {
        return identity.name();
    }

    @Override
    public Component name() {
        return Component.text(identity.name());
    }

    @Override
    public Server getServer() {
        return server;
    }

    @Override
    public Player getPlayer() {
        return this;
    }

    @Override
    public boolean isOnline() {
        return false;
    }

    // --- no permissions -------------------------------------------------------------------

    @Override
    public boolean isOp() {
        return false;
    }

    @Override
    public boolean hasPermission(String name) {
        return false;
    }

    @Override
    public boolean hasPermission(Permission perm) {
        return false;
    }

    @Override
    public boolean isPermissionSet(String name) {
        return false;
    }

    @Override
    public boolean isPermissionSet(Permission perm) {
        return false;
    }

    // --- no messages ------------------------------------------------------------------------

    @Override
    public void sendMessage(String message) {}

    @Override
    public void sendMessage(String... messages) {}

    @Override
    public void sendMessage(UUID sender, String message) {}

    @Override
    public void sendMessage(UUID sender, String... messages) {}

    @Override
    public void sendMessage(Component message) {}

    // --- no metadata: the UUID store would hand it the owner's -------------------------------

    @Override
    public void setMetadata(String key, MetadataValue value) {}

    @Override
    public List<MetadataValue> getMetadata(String key) {
        return List.of();
    }

    @Override
    public boolean hasMetadata(String key) {
        return false;
    }

    @Override
    public void removeMetadata(String key, Plugin plugin) {}

    // --- identity ----------------------------------------------------------------------------

    @Override
    public boolean equals(Object other) {
        return this == other;
    }

    @Override
    public int hashCode() {
        return System.identityHashCode(this);
    }

    @Override
    public String toString() {
        return "ErisMachinePlayer{" + identity.name() + "}";
    }
}
