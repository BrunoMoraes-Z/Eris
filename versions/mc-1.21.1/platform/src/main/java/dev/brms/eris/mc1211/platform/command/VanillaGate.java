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
 * without plugins never does. Immutable, every field final, so a node may publish it to other
 * threads through a plain reference; two threads racing only build equal objects twice.
 */
final class VanillaGate {

    private static final String PAPER_PREFIX = "minecraft.command.";

    private final String label;
    private final boolean root;
    private final boolean bare;
    private final String target;
    private final String paperNode;

    private VanillaGate(String label, boolean root, boolean bare, String target) {
        this.label = label;
        this.root = root;
        this.bare = bare;
        this.target = target;
        this.paperNode = PAPER_PREFIX + target;
    }

    /**
     * @param label the exact literal of the root child the node belongs to
     * @param root whether the node is that child
     * @param bare whether it was registered without a requirement
     */
    static VanillaGate of(ErisRootNode tree, String label, boolean root, boolean bare) {
        String target = tree.redirectTarget(label);
        return new VanillaGate(label, root, bare, target == null ? label : target);
    }

    /**
     * Whether {@code source} may use a node with this {@code requirement}. Only a player typing for
     * itself is affected, on a command Minecraft registered and no mod extended; everything else
     * gets the requirement's own answer. A requirement that is not about the level, such as one a
     * permission mod installed, is still evaluated, and one a mod gave a command to open it is
     * respected: only a command registered without a requirement closes.
     */
    boolean canUse(
            ErisRootNode tree,
            Predicate<CommandSourceStack> requirement,
            CommandSourceStack source) {
        boolean stock = requirement.test(source);
        // source.source, not getPlayer(): a sign click has the player as its entity only.
        if (stock && source.hasPermission(1)
                || !(source.source instanceof ServerPlayer player)
                || player instanceof FakePlayer
                || !vanilla(tree)) {
            return stock;
        }
        boolean granted =
                root
                        ? PermissionService.paperDefault(player.getUUID(), paperNode)
                        : PermissionService.isOp(player.getUUID());
        if (granted) {
            return stock || requirement.test(source.withMaximumPermission(4));
        }
        // A bare root command closes for a source of level 0; one above returned already.
        return stock && !(root && bare);
    }

    private boolean vanilla(ErisRootNode tree) {
        if (tree.ownerOf(label) != ErisRootNode.Owner.VANILLA) {
            return false;
        }
        // An alias of a command a mod extended is the mod's too.
        return target.equals(label) || tree.ownerOf(target) == ErisRootNode.Owner.VANILLA;
    }
}
