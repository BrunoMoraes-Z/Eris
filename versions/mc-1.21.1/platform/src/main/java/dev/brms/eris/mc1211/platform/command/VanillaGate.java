// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.command;

import dev.brms.eris.mc1211.platform.bridge.PermissionService;
import java.util.function.Predicate;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.common.util.FakePlayer;

/**
 * Paper's default for a vanilla command on one node (ADR-014, Amendment F.5), used when no provider
 * has an opinion and plugins are present. A node creates it on the first such question, so a server
 * without plugins never does.
 */
final class VanillaGate {

    private static final String PAPER_PREFIX = "minecraft.command.";

    private final String gate;
    private final String label;
    private final boolean root;
    // Computed on first use; a race only computes the same value twice.
    private String paperNode;
    private String target;

    private VanillaGate(String gate, String label, boolean root) {
        this.gate = gate;
        this.label = label;
        this.root = root;
    }

    /** From the permission name, so that an alias such as {@code minecraft:random} is covered. */
    static VanillaGate of(String permissionNode) {
        int start = NodeNames.PREFIX.length();
        int end = permissionNode.indexOf('.', start);
        String label =
                end < 0 ? permissionNode.substring(start) : permissionNode.substring(start, end);
        return new VanillaGate(permissionNode, label, end < 0);
    }

    /**
     * Whether {@code source} may use a node with this {@code requirement}. Only a player typing for
     * itself is affected, on a command Minecraft registered and no mod extended; everything else
     * gets the requirement's own answer. A requirement that is not about the level, such as one a
     * permission mod installed, is still evaluated.
     */
    boolean canUse(
            OriginRegistry origins,
            Predicate<CommandSourceStack> requirement,
            CommandSourceStack source) {
        boolean stock = requirement.test(source);
        // source.source, not getPlayer(): a sign click has the player as its entity only.
        if (stock && source.hasPermission(1)
                || !(source.source instanceof ServerPlayer player)
                || player instanceof FakePlayer
                || !vanilla(origins.root())) {
            return stock;
        }
        boolean granted =
                root
                        ? PermissionService.paperDefault(player.getUUID(), paperNode)
                        : PermissionService.isOp(player.getUUID());
        if (granted) {
            return stock || requirement.test(source.withMaximumPermission(4));
        }
        // A root node closes for a source of level 0; one that passed above returned already.
        return !root && stock;
    }

    private boolean vanilla(ErisRootNode tree) {
        if (tree.ownerOf(label) != ErisRootNode.Owner.VANILLA) {
            return false;
        }
        String end = target;
        if (end == null) {
            end = tree.redirectTarget(label);
            paperNode = PAPER_PREFIX + end;
            target = end;
        }
        // An alias of a command a mod extended is the mod's too.
        return end.equals(label) || tree.ownerOf(end) == ErisRootNode.Owner.VANILLA;
    }

    @Override
    public String toString() {
        return gate;
    }
}
