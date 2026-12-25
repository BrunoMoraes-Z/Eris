// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.mc1211.paper.ErisPlayer;
import dev.brms.eris.mc1211.paper.ErisServer;
import java.util.Set;
import net.minecraft.world.entity.player.Player;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.permissions.PermissibleBase;
import org.bukkit.permissions.Permission;
import org.bukkit.permissions.PermissionAttachment;
import org.bukkit.permissions.PermissionAttachmentInfo;
import org.bukkit.plugin.Plugin;

/**
 * Humans of the facade. It declares the {@code perm} field that CraftBukkit declares in the same
 * class: LuckPerms injects its permissible by reflection on {@code
 * org.bukkit.craftbukkit.entity.CraftHumanEntity#perm}, a {@code PermissibleBase} (LuckPerms {@code
 * PermissibleInjector}: {@code getDeclaredField("perm")}, then {@code Field#set}; Paper 1.21.1
 * declares {@code protected final PermissibleBase perm} here, verified with {@code javap}).
 *
 * <p>While {@code perm} is the permissible Eris created, permission calls take the Eris path, which
 * asks the permission bridge (mods, plugin providers, defaults). When a plugin replaces the field,
 * attachments and recalculation go to the replacement, as in CraftBukkit, and the replacement is
 * also what the bridge's plugin provider asks, so checks that come from mods see it too. {@code
 * hasPermission} and {@code isPermissionSet} go to the replacement unless a mod has an opinion the
 * replacement does not explicitly override (ADR-014, Amendment D.5).
 */
@SuppressWarnings({"unchecked", "deprecation"}) // erased stubs inherited from the binding
public abstract class CraftHumanEntity extends CraftPlayerBase {

    /** The Eris player the facade forwards to (see {@link CraftLivingEntity}). */
    @org.bukkit.configuration.serialization.SerializableAs("Player")
    public static final class Delegate extends ErisPlayer {
        public Delegate(ErisServer server, PlayerBridge bridge) {
            super(server, bridge);
        }
    }

    /** Replaceable by plugins through reflection; volatile because the bridge reads it anywhere. */
    protected volatile PermissibleBase perm;

    @SuppressWarnings("this-escape") // the source is read only after construction
    protected CraftHumanEntity(CraftServer server, PlayerBridge bridge) {
        super(server, bridge, new Delegate(server, bridge));
        this.perm = defaultPermissible();
        playerDelegate().permissibleSource(() -> this.perm);
    }

    @Override
    protected final ErisPlayer playerDelegate() {
        return (ErisPlayer) livingDelegate();
    }

    @Override
    public Player getHandle() {
        return (Player) super.getHandle();
    }

    private PermissibleBase defaultPermissible() {
        return playerDelegate().defaultPermissible();
    }

    private void invalidatePermissions() {
        playerDelegate().invalidatePermissions();
    }

    private PermissibleBase replaced() {
        PermissibleBase current = perm;
        return current == defaultPermissible() ? null : current;
    }

    @Override
    public boolean hasPermission(String name) {
        PermissibleBase other = replaced();
        return other == null
                ? super.hasPermission(name)
                : playerDelegate().replacedHasPermission(other, name);
    }

    @Override
    public boolean hasPermission(Permission permission) {
        PermissibleBase other = replaced();
        return other == null
                ? super.hasPermission(permission)
                : playerDelegate().replacedHasPermission(other, permission);
    }

    @Override
    public boolean isPermissionSet(String name) {
        PermissibleBase other = replaced();
        return other == null
                ? super.isPermissionSet(name)
                : playerDelegate().replacedIsPermissionSet(other, name);
    }

    @Override
    public boolean isPermissionSet(Permission permission) {
        PermissibleBase other = replaced();
        return other == null
                ? super.isPermissionSet(permission)
                : playerDelegate().replacedIsPermissionSet(other, permission);
    }

    @Override
    public PermissionAttachment addAttachment(Plugin plugin, String name, boolean value) {
        PermissibleBase other = replaced();
        return other == null
                ? super.addAttachment(plugin, name, value)
                : other.addAttachment(plugin, name, value);
    }

    @Override
    public PermissionAttachment addAttachment(Plugin plugin) {
        PermissibleBase other = replaced();
        return other == null ? super.addAttachment(plugin) : other.addAttachment(plugin);
    }

    @Override
    public PermissionAttachment addAttachment(
            Plugin plugin, String name, boolean value, int ticks) {
        PermissibleBase other = replaced();
        return other == null
                ? super.addAttachment(plugin, name, value, ticks)
                : other.addAttachment(plugin, name, value, ticks);
    }

    @Override
    public PermissionAttachment addAttachment(Plugin plugin, int ticks) {
        PermissibleBase other = replaced();
        return other == null
                ? super.addAttachment(plugin, ticks)
                : other.addAttachment(plugin, ticks);
    }

    @Override
    public void removeAttachment(PermissionAttachment attachment) {
        PermissibleBase other = replaced();
        if (other == null) {
            super.removeAttachment(attachment);
        } else {
            other.removeAttachment(attachment);
        }
    }

    @Override
    public void recalculatePermissions() {
        PermissibleBase other = replaced();
        if (other == null) {
            super.recalculatePermissions();
        } else {
            other.recalculatePermissions();
            invalidatePermissions();
        }
    }

    @Override
    public Set<PermissionAttachmentInfo> getEffectivePermissions() {
        PermissibleBase other = replaced();
        return other == null ? super.getEffectivePermissions() : other.getEffectivePermissions();
    }
}
