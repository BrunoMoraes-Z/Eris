// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import org.bukkit.command.Command;
import org.bukkit.command.CommandMap;
import org.bukkit.command.CommandSender;

/**
 * A command the game owns (vanilla, {@code minecraft:*} or a mod's), seen from the Bukkit command
 * map, as Paper's {@code VanillaCommandWrapper} shows every Brigadier root (ADR-034 decision 6).
 *
 * <p>Read from {@code javap} on paper-1.21.1.jar build 133: the description is "A Mojang provided
 * command.", the permission is {@code minecraft.command.} plus the node name without a {@code
 * minecraft:} prefix, {@code canBeOverriden()} is true and {@code isRegistered()} is true. Paper
 * follows the node's redirect for the permission name ({@code tell} reads {@code
 * minecraft.command.msg}); Eris asks {@code CommandBridge#permissionTarget} (ADR-034 Amendment A).
 *
 * <p>The wrapper is a view: registering or unregistering it is refused with one INFO line and the
 * game's command tree is never touched. {@link #execute} hands the line to the game, whose own
 * permission check (ADR-014) prints the refusal; Paper tests the {@code minecraft.command.*} node
 * first.
 */
final class ErisBrigadierCommand extends Command {

    static final String DESCRIPTION = "A Mojang provided command.";
    private static final String NAMESPACE = "minecraft:";

    private final ErisServer server;
    private final String enforced;

    ErisBrigadierCommand(ErisServer server, String label) {
        super(label, DESCRIPTION, "/" + label, java.util.List.of());
        this.server = server;
        String bare = label.startsWith(NAMESPACE) ? label.substring(NAMESPACE.length()) : label;
        this.enforced = "command." + bare;
        // Paper names the root after the redirect chain (tell gives msg); the bridge answers that.
        setPermission("minecraft.command." + server.bridge().commands().permissionTarget(label));
    }

    @Override
    public boolean execute(CommandSender sender, String commandLabel, String[] args) {
        String line = args.length == 0 ? getName() : getName() + " " + String.join(" ", args);
        server.dispatchToGame(sender, line);
        return true;
    }

    /**
     * The game completes its own commands, so there is nothing to answer here; without this the
     * default would offer player names for {@code /gamemode} (ADR-041 section 3).
     */
    @Override
    public java.util.List<String> tabComplete(CommandSender sender, String alias, String[] args) {
        return new java.util.ArrayList<>();
    }

    /**
     * Whether the sender may run it. The game enforces {@code command.<label>} (ADR-014 A.8) and
     * the platform has no alias to Paper's {@code minecraft.command.*} nodes, so an explicit
     * decision on either node counts, and a denial of either wins.
     */
    @Override
    public boolean testPermissionSilent(CommandSender target) {
        String node = getPermission();
        if (target.isPermissionSet(enforced) && !target.hasPermission(enforced)) {
            return false;
        }
        if (target.isPermissionSet(node)) {
            return target.hasPermission(node);
        }
        return target.isPermissionSet(enforced) || target.hasPermission(node);
    }

    @Override
    public boolean canBeOverriden() {
        return true;
    }

    @Override
    public boolean isRegistered() {
        return true;
    }

    @Override
    public boolean register(CommandMap commandMap) {
        refuse("register");
        return false;
    }

    @Override
    public boolean unregister(CommandMap commandMap) {
        refuse("unregister");
        return false;
    }

    /** The ADR-023 section 2.6 style INFO line: the game's command keeps the label. */
    void refuse(String what) {
        server.getLogger()
                .info(
                        "Ignoring an attempt to "
                                + what
                                + " /"
                                + getName()
                                + ": it is a command of the game or a mod, which a plugin cannot"
                                + " change; register a command of your own instead");
    }
}
