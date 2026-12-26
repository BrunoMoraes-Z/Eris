// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.command;

import static org.assertj.core.api.Assertions.assertThat;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.ParseResults;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.tree.CommandNode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.commands.CommandSourceStack;
import org.junit.jupiter.api.Test;

/** Origin tracking and the overlay of the root node (ADR-023). */
class SameNameOverlayTest {

    private static final Command<CommandSourceStack> RUN = context -> 1;

    private static LiteralArgumentBuilder<CommandSourceStack> literal(String name) {
        return LiteralArgumentBuilder.literal(name);
    }

    private static List<String> names(CommandNode<CommandSourceStack> node) {
        List<String> names = new ArrayList<>();
        for (CommandNode<CommandSourceStack> child : node.getChildren()) {
            names.add(child.getName());
        }
        return names;
    }

    private static boolean parses(CommandDispatcher<CommandSourceStack> dispatcher, String input) {
        ParseResults<CommandSourceStack> parsed = dispatcher.parse(input, null);
        return parsed.getExceptions().isEmpty() && !parsed.getReader().canRead();
    }

    /** A dispatcher with a "vanilla" gamemode and xp (a redirect), sealed. */
    private static ErisCommandDispatcher vanilla() {
        ErisCommandDispatcher dispatcher = new ErisCommandDispatcher();
        dispatcher.register(
                literal("gamemode")
                        .requires(source -> true)
                        .then(literal("survival").executes(RUN)));
        var experience =
                dispatcher.register(literal("experience").then(literal("add").executes(RUN)));
        dispatcher.register(literal("xp").redirect(experience));
        dispatcher.register(literal("list").executes(RUN));
        ErisCommandDispatcher.sealVanilla(dispatcher);
        return dispatcher;
    }

    private static CommandNode<CommandSourceStack> pluginNode(
            ErisRootNode root, String label, String namespace) {
        return root.pluginNode(
                literal(label)
                        .executes(RUN)
                        .then(
                                com.mojang.brigadier.builder.RequiredArgumentBuilder
                                        .<CommandSourceStack, String>argument(
                                                "args", StringArgumentType.greedyString())
                                        .executes(RUN))
                        .build(),
                namespace);
    }

    @Test
    void originIsFixedAtTheSeal() {
        ErisCommandDispatcher dispatcher = vanilla();
        ErisRootNode root = dispatcher.getRoot();
        dispatcher.register(literal("modcommand").executes(RUN));

        assertThat(root.ownerOf("gamemode")).isEqualTo(ErisRootNode.Owner.VANILLA);
        assertThat(root.ownerOf("modcommand")).isEqualTo(ErisRootNode.Owner.MOD);
        assertThat(root.ownerOf("absent")).isEqualTo(ErisRootNode.Owner.NONE);
        assertThat(root.vanillaLabels())
                .containsExactlyInAnyOrder("gamemode", "experience", "xp", "list");
    }

    @Test
    void aModThatExtendsAVanillaLabelTakesItOver() {
        ErisCommandDispatcher dispatcher = vanilla();
        ErisRootNode root = dispatcher.getRoot();

        // Occultism registers "debug" and thereby merges into vanilla's /debug.
        dispatcher.register(literal("list").then(literal("modsub").executes(RUN)));
        // A mod that reaches into the vanilla subtree directly.
        root.getChild("gamemode").addChild(literal("creative").executes(RUN).build());

        assertThat(root.ownerOf("list")).isEqualTo(ErisRootNode.Owner.MOD);
        assertThat(root.ownerOf("gamemode")).isEqualTo(ErisRootNode.Owner.MOD);
        assertThat(root.ownerOf("experience")).isEqualTo(ErisRootNode.Owner.VANILLA);
    }

    @Test
    void resyncAndConversionAreNotModChanges() {
        ErisCommandDispatcher dispatcher = vanilla();
        ErisRootNode root = dispatcher.getRoot();
        root.origins().sync();
        root.origins().sync();
        assertThat(root.vanillaLabels()).hasSize(4);
        for (String label : root.vanillaLabels()) {
            assertThat(root.ownerOf(label)).isEqualTo(ErisRootNode.Owner.VANILLA);
        }
    }

    @Test
    void anUnsealedTreeNeverClaimsVanilla() {
        ErisCommandDispatcher dispatcher = new ErisCommandDispatcher();
        dispatcher.register(literal("gamemode").executes(RUN));
        assertThat(dispatcher.getRoot().ownerOf("gamemode")).isEqualTo(ErisRootNode.Owner.MOD);
    }

    @Test
    void overlayShadowsWithoutTouchingTheOriginalAndRestoresIt() {
        ErisCommandDispatcher dispatcher = vanilla();
        ErisRootNode root = dispatcher.getRoot();
        CommandNode<CommandSourceStack> original = root.rawChild("gamemode");
        List<String> before = names(root);
        CommandNode<CommandSourceStack> plugin = pluginNode(root, "gamemode", "essentials");
        CommandNode<CommandSourceStack> alias = root.alias("minecraft:gamemode", original);

        root.publishOverlay(Map.of("gamemode", plugin, "minecraft:gamemode", alias));

        assertThat(root.getChild("gamemode")).isSameAs(plugin);
        assertThat(root.rawChild("gamemode")).isSameAs(original);
        assertThat(names(root)).contains("gamemode", "minecraft:gamemode");
        assertThat(root.getChildren()).contains(plugin, alias).doesNotContain(original);
        // The plugin node takes the whole line; vanilla's subcommand only exists behind the alias.
        assertThat(parses(dispatcher, "gamemode creative")).isTrue();
        assertThat(parses(dispatcher, "gamemode survival")).isTrue();
        assertThat(
                        dispatcher
                                .parse("gamemode survival", null)
                                .getContext()
                                .getNodes()
                                .get(0)
                                .getNode())
                .isSameAs(plugin);
        assertThat(parses(dispatcher, "minecraft:gamemode survival")).isTrue();
        assertThat(parses(dispatcher, "minecraft:gamemode creative")).isFalse();
        // Other labels are untouched.
        assertThat(root.getChild("list")).isSameAs(root.rawChild("list"));

        root.publishOverlay(Map.of());

        assertThat(root.getChild("gamemode")).isSameAs(original);
        assertThat(names(root)).isEqualTo(before);
        assertThat(parses(dispatcher, "gamemode creative")).isFalse();
        assertThat(parses(dispatcher, "gamemode survival")).isTrue();
        assertThat(parses(dispatcher, "minecraft:gamemode survival")).isFalse();
    }

    @Test
    void theAliasFollowsARedirectLikePaper() {
        ErisCommandDispatcher dispatcher = vanilla();
        ErisRootNode root = dispatcher.getRoot();
        CommandNode<CommandSourceStack> xp = root.rawChild("xp");
        CommandNode<CommandSourceStack> alias = root.alias("minecraft:xp", xp);

        assertThat(alias.getRedirect()).isSameAs(root.rawChild("experience"));
        assertThat(((ErisNode) alias).permissionNode()).isEqualTo("command.experience");
        root.publishOverlay(Map.of("minecraft:xp", alias));
        assertThat(parses(dispatcher, "minecraft:xp add")).isTrue();
    }

    @Test
    void theAliasFollowsTheCommandOfItsTargetAsItIsNow() {
        ErisCommandDispatcher dispatcher = vanilla();
        ErisRootNode root = dispatcher.getRoot();
        CommandNode<CommandSourceStack> alias =
                root.alias("minecraft:list", root.rawChild("list"));
        Command<CommandSourceStack> later = context -> 2;

        dispatcher.register(literal("list").executes(later));

        assertThat(alias.getCommand()).isSameAs(later);
    }

    @Test
    void permissionIdentities() {
        ErisCommandDispatcher dispatcher = vanilla();
        ErisRootNode root = dispatcher.getRoot();
        CommandNode<CommandSourceStack> plugin = pluginNode(root, "gamemode", "EssentialsX");
        CommandNode<CommandSourceStack> alias =
                root.alias("minecraft:gamemode", root.rawChild("gamemode"));

        assertThat(((ErisNode) plugin).permissionNode()).isEqualTo("command.essentialsx:gamemode");
        assertThat(((ErisNode) plugin.getChild("args")).permissionNode())
                .isEqualTo("command.essentialsx:gamemode.args");
        // The vanilla command keeps the node it had; the alias asks that node.
        assertThat(((ErisNode) root.rawChild("gamemode")).permissionNode())
                .isEqualTo("command.gamemode");
        assertThat(((ErisNode) alias).permissionNode()).isEqualTo("command.gamemode");
    }

    @Test
    void aModRegisteringWhileAnOverlayIsActiveMergesIntoTheRealNode() {
        ErisCommandDispatcher dispatcher = vanilla();
        ErisRootNode root = dispatcher.getRoot();
        CommandNode<CommandSourceStack> plugin = pluginNode(root, "gamemode", "essentials");
        root.publishOverlay(Map.of("gamemode", plugin));

        dispatcher.register(literal("gamemode").then(literal("modsub").executes(RUN)));

        assertThat(root.rawChild("gamemode").getChild("modsub")).isNotNull();
        assertThat(plugin.getChild("modsub")).isNull();
        assertThat(root.getChild("gamemode")).isSameAs(plugin);
    }

    @Test
    void emptyOverlayIsTheStockTree() throws CommandSyntaxException {
        ErisCommandDispatcher eris = vanilla();
        CommandDispatcher<CommandSourceStack> stock = new CommandDispatcher<>();
        stock.register(literal("gamemode").then(literal("survival").executes(RUN)));
        assertThat(eris.getRoot().getChildren()).isSameAs(eris.getRoot().getChildren());
        assertThat(eris.getRoot().overlay()).isEmpty();
        assertThat(eris.getRoot().getChild("gamemode")).isNotNull();
        assertThat(stock.getRoot().getChild("nothing")).isNull();
        assertThat(eris.getRoot().getChild("nothing")).isNull();
    }
}
