// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.command;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.RedirectModifier;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.tree.ArgumentCommandNode;
import com.mojang.brigadier.tree.CommandNode;
import java.util.function.Predicate;
import net.minecraft.commands.CommandSourceStack;

/** An argument node that lets permission providers decide whether a source may use it. */
public final class ErisArgumentNode<T> extends ArgumentCommandNode<CommandSourceStack, T>
        implements ErisNode {

    private final OriginRegistry origins;
    private final String path;
    private final String permissionNode;

    ErisArgumentNode(
            OriginRegistry origins,
            String path,
            String name,
            ArgumentType<T> type,
            Command<CommandSourceStack> command,
            Predicate<CommandSourceStack> requirement,
            CommandNode<CommandSourceStack> redirect,
            RedirectModifier<CommandSourceStack> modifier,
            boolean forks,
            SuggestionProvider<CommandSourceStack> customSuggestions) {
        super(name, type, command, requirement, redirect, modifier, forks, customSuggestions);
        this.origins = origins;
        this.path = path;
        this.permissionNode = NodeNames.PREFIX + path;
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
