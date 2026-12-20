// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.command;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.RedirectModifier;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.LiteralCommandNode;
import java.util.function.Predicate;
import net.minecraft.commands.CommandSourceStack;

/** A literal node that lets permission providers decide whether a source may use it. */
public final class ErisLiteralNode extends LiteralCommandNode<CommandSourceStack>
        implements ErisNode {

    private final OriginRegistry origins;
    private final String path;
    private final String permissionNode;

    ErisLiteralNode(
            OriginRegistry origins,
            String path,
            String literal,
            Command<CommandSourceStack> command,
            Predicate<CommandSourceStack> requirement,
            CommandNode<CommandSourceStack> redirect,
            RedirectModifier<CommandSourceStack> modifier,
            boolean forks) {
        this(origins, path, literal, command, requirement, redirect, modifier, forks, null);
    }

    /**
     * With an explicit permission node, for the overlay nodes of {@link ErisRootNode} whose
     * identity differs from their path (a {@code minecraft:gamemode} alias asks the node of the
     * vanilla command it leads to).
     */
    ErisLiteralNode(
            OriginRegistry origins,
            String path,
            String literal,
            Command<CommandSourceStack> command,
            Predicate<CommandSourceStack> requirement,
            CommandNode<CommandSourceStack> redirect,
            RedirectModifier<CommandSourceStack> modifier,
            boolean forks,
            String permissionNode) {
        super(literal, command, requirement, redirect, modifier, forks);
        this.origins = origins;
        this.path = path;
        this.permissionNode = permissionNode != null ? permissionNode : NodeNames.PREFIX + path;
    }

    @Override
    public String path() {
        return path;
    }

    @Override
    public String permissionNode() {
        return permissionNode;
    }

    @Override
    public OriginRegistry origins() {
        return origins;
    }

    @Override
    public boolean canUse(CommandSourceStack source) {
        if (!CommandPermissions.active()) {
            return super.canUse(source);
        }
        int decision = CommandPermissions.decide(permissionNode, source);
        return decision < 0 ? super.canUse(source) : decision == 1;
    }

    @Override
    public void addChild(CommandNode<CommandSourceStack> node) {
        origins.insert(this, node, super::addChild);
    }
}
