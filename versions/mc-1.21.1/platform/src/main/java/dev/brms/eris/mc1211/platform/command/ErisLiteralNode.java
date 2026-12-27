// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.command;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.RedirectModifier;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.LiteralCommandNode;
import java.util.concurrent.CompletableFuture;
import java.util.function.Predicate;
import net.minecraft.commands.CommandSourceStack;

/** A literal node that lets permission providers decide whether a source may use it. */
public final class ErisLiteralNode extends LiteralCommandNode<CommandSourceStack>
        implements ErisNode {

    private final OriginRegistry origins;
    private final String path;
    private final String permissionNode;
    private final String rootLabel;
    private final boolean rootChild;
    private final boolean bare;
    // The command an alias stands for, else null.
    private final CommandNode<CommandSourceStack> follows;
    // Created on first use. Read without a lock: every field of a VanillaGate is final.
    private VanillaGate vanillaGate;

    /**
     * Brigadier's requirement of a literal registered without one, the same instance for every such
     * builder (a non-capturing lambda; a GameTest guards it).
     */
    private static final Predicate<CommandSourceStack> NO_REQUIREMENT =
            LiteralArgumentBuilder.<CommandSourceStack>literal("eris").getRequirement();

    ErisLiteralNode(
            OriginRegistry origins,
            String path,
            String literal,
            Command<CommandSourceStack> command,
            Predicate<CommandSourceStack> requirement,
            CommandNode<CommandSourceStack> redirect,
            RedirectModifier<CommandSourceStack> modifier,
            boolean forks,
            String rootLabel,
            boolean rootChild) {
        this(
                origins,
                path,
                literal,
                command,
                requirement,
                redirect,
                modifier,
                forks,
                NodeNames.PREFIX + path,
                rootLabel,
                rootChild,
                // Read now: a permission mod may replace the requirement later.
                requirement == NO_REQUIREMENT,
                null);
    }

    /**
     * With an explicit permission node, for the overlay nodes of {@link ErisRootNode} whose
     * identity differs from their path (a {@code minecraft:gamemode} alias asks the node of the
     * vanilla command it leads to, and takes its facts). With {@code follows} set the node answers
     * {@link #canUse}, {@link #getCommand} and {@link #getRequirement} from that node as it is now,
     * so an alias is never more permissive than its command.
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
            String permissionNode,
            String rootLabel,
            boolean rootChild,
            boolean bare,
            CommandNode<CommandSourceStack> follows) {
        super(literal, command, requirement, redirect, modifier, forks);
        this.origins = origins;
        this.path = path;
        this.permissionNode = permissionNode;
        this.rootLabel = rootLabel;
        this.rootChild = rootChild;
        this.bare = bare;
        this.follows = follows;
    }

    @Override
    public Command<CommandSourceStack> getCommand() {
        return follows == null ? super.getCommand() : follows.getCommand();
    }

    @Override
    public Predicate<CommandSourceStack> getRequirement() {
        return follows == null ? super.getRequirement() : follows.getRequirement();
    }

    @Override
    public String rootLabel() {
        return rootLabel;
    }

    /** Whether this node is a child of the root (or an alias of one). */
    boolean rootChild() {
        return rootChild;
    }

    /** Whether this literal was registered without a requirement of its own. */
    public boolean bare() {
        return bare;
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
        if (follows != null) {
            return follows.canUse(source);
        }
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
            gate = VanillaGate.of(origins.root(), rootLabel, rootChild, bare);
            vanillaGate = gate;
        }
        return gate.canUse(origins.root(), getRequirement(), source);
    }

    /**
     * A plugin command is not suggested to a source that may not use it, as on Paper, whose bundled
     * Brigadier skips such children when it lists suggestions (the client filters its own tree, but
     * a request for {@code /label} reaches the server). Other nodes keep the stock answer.
     */
    @Override
    public CompletableFuture<Suggestions> listSuggestions(
            CommandContext<CommandSourceStack> context, SuggestionsBuilder builder) {
        if (getRequirement() instanceof PluginRequirement && !canUse(context.getSource())) {
            return Suggestions.empty();
        }
        return super.listSuggestions(context, builder);
    }

    @Override
    public void addChild(CommandNode<CommandSourceStack> node) {
        origins.insert(this, node, super::addChild);
    }
}
