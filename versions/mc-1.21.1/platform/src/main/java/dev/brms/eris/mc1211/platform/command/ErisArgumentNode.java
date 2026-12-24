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
    private final String rootLabel;
    // Created on first use. Read without a lock: every field of a VanillaGate is final.
    private VanillaGate vanillaGate;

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
            SuggestionProvider<CommandSourceStack> customSuggestions,
            String rootLabel) {
        super(name, type, command, requirement, redirect, modifier, forks, customSuggestions);
        this.origins = origins;
        this.path = path;
        this.permissionNode = NodeNames.PREFIX + path;
        this.rootLabel = rootLabel;
    }

    @Override
    public String rootLabel() {
        return rootLabel;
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
        boolean active = CommandPermissions.active();
        boolean paper = CommandPermissions.paperDefaults();
        if (!active && !paper) {
            return super.canUse(source);
        }
        int decision = active ? CommandPermissions.decide(permissionNode, source) : -1;
        if (decision >= 0) {
            return decision == 1;
        }
        if (!paper || rootLabel == null) {
            return super.canUse(source);
        }
        VanillaGate gate = vanillaGate;
        if (gate == null) {
            gate = VanillaGate.of(origins.root(), rootLabel, false, false);
            vanillaGate = gate;
        }
        return gate.canUse(origins.root(), getRequirement(), source);
    }

    @Override
    public void addChild(CommandNode<CommandSourceStack> node) {
        origins.insert(this, node, super::addChild);
    }
}
