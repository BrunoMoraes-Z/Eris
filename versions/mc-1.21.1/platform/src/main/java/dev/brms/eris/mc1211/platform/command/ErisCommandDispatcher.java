// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.LiteralCommandNode;
import net.minecraft.commands.CommandSourceStack;

/**
 * The dispatcher {@code Commands} uses once the Eris Mixin substitutes it (ADR-014, Amendment A.8).
 * Its root converts every inserted node, so {@code register} needs no conversion of its own; it
 * only returns the node the mod can use as stock would: the node in the tree, or, after a same-name
 * merge, the built node itself (stock returns it detached and mods reuse it).
 */
public final class ErisCommandDispatcher extends CommandDispatcher<CommandSourceStack> {

    /** System property that turns the substitution off (kill switch, default on). */
    public static final String KILL_SWITCH = "eris.command-nodes";

    public ErisCommandDispatcher() {
        super(new ErisRootNode());
    }

    /** Whether the operator left command nodes enabled. */
    public static boolean enabled() {
        return !"false".equalsIgnoreCase(System.getProperty(KILL_SWITCH));
    }

    /**
     * Records the labels registered so far as Minecraft's own. Called by {@code CommandsMixin}
     * right before {@code RegisterCommandsEvent}, so no mod label can be in the set. A stock
     * dispatcher (kill switch) is ignored.
     */
    public static void sealVanilla(CommandDispatcher<CommandSourceStack> dispatcher) {
        if (dispatcher.getRoot() instanceof ErisRootNode root) {
            root.seal();
        }
    }

    @Override
    public ErisRootNode getRoot() {
        return (ErisRootNode) super.getRoot();
    }

    @Override
    public LiteralCommandNode<CommandSourceStack> register(
            LiteralArgumentBuilder<CommandSourceStack> command) {
        LiteralCommandNode<CommandSourceStack> built = command.build();
        getRoot().addChild(built);
        // Stock returns the node it built, whether or not it ended up in the tree: after a
        // same-name merge that node is a detached subtree, and a mod may hang it elsewhere. So
        // the Eris copy is returned only when this registration converted the node into the tree.
        CommandNode<CommandSourceStack> copy = getRoot().origins().copyOf(built);
        return copy instanceof LiteralCommandNode<CommandSourceStack> literal ? literal : built;
    }
}
