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
 * only returns the node that is really in the tree (the survivor of a same-name merge).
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

    @Override
    public ErisRootNode getRoot() {
        return (ErisRootNode) super.getRoot();
    }

    @Override
    public LiteralCommandNode<CommandSourceStack> register(
            LiteralArgumentBuilder<CommandSourceStack> command) {
        LiteralCommandNode<CommandSourceStack> built = command.build();
        getRoot().addChild(built);
        CommandNode<CommandSourceStack> inTree = getRoot().getChild(built.getLiteral());
        return inTree instanceof LiteralCommandNode<CommandSourceStack> literal ? literal : built;
    }
}
