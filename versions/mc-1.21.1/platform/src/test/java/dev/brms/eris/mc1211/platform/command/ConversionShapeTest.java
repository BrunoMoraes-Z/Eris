// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.command;

import static org.assertj.core.api.Assertions.assertThat;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.tree.ArgumentCommandNode;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.LiteralCommandNode;
import com.mojang.brigadier.tree.RootCommandNode;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.commands.CommandSourceStack;
import org.junit.jupiter.api.Test;

/** The conversion keeps the shape of a hand-built tree (ADR-014, Amendment A.8.3 and A.8.7). */
class ConversionShapeTest {

    private static final Command<CommandSourceStack> RUN = context -> 1;
    private static final SuggestionProvider<CommandSourceStack> SUGGEST =
            (context, builder) -> builder.buildFuture();

    private static LiteralArgumentBuilder<CommandSourceStack> literal(String name) {
        return LiteralArgumentBuilder.literal(name);
    }

    private static <T> RequiredArgumentBuilder<CommandSourceStack, Integer> argument(String name) {
        return RequiredArgumentBuilder.argument(name, IntegerArgumentType.integer());
    }

    /** A flat description of a tree that ignores node classes: what must survive conversion. */
    private static List<String> shape(CommandNode<CommandSourceStack> node, String path) {
        List<String> lines = new ArrayList<>();
        for (CommandNode<CommandSourceStack> child : node.getChildren()) {
            String here = path + "/" + child.getName();
            String kind = child instanceof LiteralCommandNode ? "L" : "A";
            String suggestions =
                    child instanceof ArgumentCommandNode<CommandSourceStack, ?> argument
                                    && argument.getCustomSuggestions() != null
                            ? " suggests"
                            : "";
            lines.add(
                    kind
                            + " "
                            + here
                            + (child.getCommand() != null ? " runs" : "")
                            + (child.isFork() ? " fork" : "")
                            + (child.getRedirect() != null
                                    ? " ->" + child.getRedirect().getName()
                                    : "")
                            + suggestions);
            lines.addAll(shape(child, here));
        }
        return lines;
    }

    private static ErisCommandDispatcher dispatcher() {
        return new ErisCommandDispatcher();
    }

    @Test
    void registeredTreeKeepsItsShapeAndNamesTheNodes() {
        ErisCommandDispatcher eris = dispatcher();
        CommandDispatcher<CommandSourceStack> stock = new CommandDispatcher<>();
        for (CommandDispatcher<CommandSourceStack> target : List.of(eris, stock)) {
            target.register(
                    literal("tree")
                            .requires(source -> true)
                            .executes(RUN)
                            .then(
                                    literal("count")
                                            .then(
                                                    argument("amount")
                                                            .suggests(SUGGEST)
                                                            .executes(RUN)))
                            .then(literal("*").executes(RUN)));
        }
        assertThat(shape(eris.getRoot(), "")).isEqualTo(shape(stock.getRoot(), ""));
        CommandNode<CommandSourceStack> amount =
                eris.getRoot().getChild("tree").getChild("count").getChild("amount");
        assertThat(amount).isInstanceOf(ErisArgumentNode.class);
        assertThat(((ErisNode) amount).permissionNode()).isEqualTo("command.tree.count.amount");
        assertThat(((ErisNode) eris.getRoot().getChild("tree").getChild("*")).permissionNode())
                .isEqualTo("command.tree.all");
        assertThat(eris.getRoot().getChild("tree")).isInstanceOf(ErisLiteralNode.class);
    }

    @Test
    void registerReturnsTheNodeInTheTree() {
        ErisCommandDispatcher eris = dispatcher();
        LiteralCommandNode<CommandSourceStack> returned =
                eris.register(literal("one").executes(RUN));
        assertThat(returned).isSameAs(eris.getRoot().getChild("one"));
    }

    /**
     * Occultism registers {@code debug} (which merges into vanilla's), then hangs the node that
     * {@code register} returned under its own root. Stock returns the built node, a detached
     * subtree holding only its own children; the tree below {@code occultism} must stay that small
     * or a mod's command grows children the official server does not have (found on ATM10: FTB
     * Ranks counted four more nodes).
     */
    @Test
    void aMergedRegistrationReturnsTheDetachedNodeLikeStock() {
        ErisCommandDispatcher eris = dispatcher();
        CommandDispatcher<CommandSourceStack> stock = new CommandDispatcher<>();
        List<List<String>> shapes = new ArrayList<>();
        for (CommandDispatcher<CommandSourceStack> target : List.of(stock, eris)) {
            target.register(literal("debug").then(literal("start").executes(RUN)));
            target.register(literal("debug").then(literal("stop").executes(RUN)));
            LiteralCommandNode<CommandSourceStack> returned =
                    target.register(literal("debug").then(literal("ai").executes(RUN)));
            target.register(literal("occultism").then(returned));
            target.register(literal("occ").redirect(returned));
            shapes.add(shape(target.getRoot(), ""));
        }
        assertThat(shapes.get(1)).isEqualTo(shapes.get(0));
        assertThat(eris.getRoot().origins().desyncs()).as("merge records are not desyncs").isZero();
        assertThat(shapes.get(1)).contains("L /occultism/debug/ai runs");
        assertThat(shapes.get(1)).doesNotContain("L /occultism/debug/start runs");
    }

    @Test
    void sameNameMergeKeepsTheExistingInstanceAndConvertsTheGrandchildren() {
        ErisCommandDispatcher eris = dispatcher();
        LiteralCommandNode<CommandSourceStack> first =
                eris.register(literal("foo").requires(source -> true).executes(RUN));
        LiteralCommandNode<CommandSourceStack> stock =
                literal("foo").then(literal("bar").executes(RUN)).build();
        eris.getRoot().addChild(stock);
        assertThat(eris.getRoot().getChild("foo")).isSameAs(first);
        assertThat(first.getCommand()).isSameAs(RUN); // the incoming node had none
        CommandNode<CommandSourceStack> bar = first.getChild("bar");
        assertThat(bar).isInstanceOf(ErisLiteralNode.class);
        assertThat(((ErisNode) bar).permissionNode()).isEqualTo("command.foo.bar");
    }

    @Test
    void sharedSubNodesStayShared() {
        ErisCommandDispatcher eris = dispatcher();
        LiteralCommandNode<CommandSourceStack> shared = literal("shared").executes(RUN).build();
        LiteralCommandNode<CommandSourceStack> top =
                literal("top")
                        .then(literal("a").then(shared))
                        .then(literal("b").then(shared))
                        .build();
        eris.getRoot().addChild(top);
        CommandNode<CommandSourceStack> viaA =
                eris.getRoot().getChild("top").getChild("a").getChild("shared");
        CommandNode<CommandSourceStack> viaB =
                eris.getRoot().getChild("top").getChild("b").getChild("shared");
        assertThat(viaA).isInstanceOf(ErisLiteralNode.class).isSameAs(viaB);
        assertThat(((ErisNode) viaA).permissionNode()).isEqualTo("command.top.a.shared");
    }

    @Test
    void redirectsAreMappedToTheConvertedTarget() {
        ErisCommandDispatcher eris = dispatcher();
        eris.register(literal("target").executes(RUN));
        CommandNode<CommandSourceStack> target = eris.getRoot().getChild("target");
        // A redirect to a node that is already in the tree (an Eris node) is kept as is.
        eris.getRoot().addChild(literal("alias").redirect(target).build());
        assertThat(eris.getRoot().getChild("alias").getRedirect()).isSameAs(target);

        // A redirect to an original inserted earlier maps to its Eris copy.
        LiteralCommandNode<CommandSourceStack> original = literal("orig").executes(RUN).build();
        eris.getRoot().addChild(original);
        eris.getRoot().addChild(literal("alias2").redirect(original).build());
        assertThat(eris.getRoot().getChild("alias2").getRedirect())
                .isSameAs(eris.getRoot().getChild("orig"));

        // A redirect to a node of the same inserted subtree is mapped, whatever the order.
        LiteralCommandNode<CommandSourceStack> late = literal("late").executes(RUN).build();
        LiteralCommandNode<CommandSourceStack> group =
                literal("group").then(literal("first").redirect(late)).then(late).build();
        eris.getRoot().addChild(group);
        assertThat(eris.getRoot().getChild("group").getChild("first").getRedirect())
                .isSameAs(eris.getRoot().getChild("group").getChild("late"));

        // A redirect to a stock node outside the tree is kept and counted.
        LiteralCommandNode<CommandSourceStack> outside = literal("outside").build();
        eris.getRoot().addChild(literal("alias3").redirect(outside).build());
        assertThat(eris.getRoot().getChild("alias3").getRedirect()).isSameAs(outside);
        assertThat(
                        eris.getRoot() instanceof ErisRootNode root
                                ? root.origins().census().keptRedirects()
                                : -1)
                .isEqualTo(1);
    }

    @Test
    void forksAndModifiersSurvive() {
        ErisCommandDispatcher eris = dispatcher();
        LiteralCommandNode<CommandSourceStack> forked =
                literal("fork").fork(eris.getRoot(), context -> List.of()).build();
        eris.getRoot().addChild(forked);
        CommandNode<CommandSourceStack> copy = eris.getRoot().getChild("fork");
        assertThat(copy.isFork()).isTrue();
        assertThat(copy.getRedirectModifier()).isSameAs(forked.getRedirectModifier());
        assertThat(copy.getRedirect()).isSameAs(eris.getRoot());
    }

    @Test
    void syncPicksUpAChildAddedToTheOriginalAfterInsertion() {
        ErisCommandDispatcher eris = dispatcher();
        LiteralCommandNode<CommandSourceStack> original = literal("late").executes(RUN).build();
        eris.getRoot().addChild(original);
        original.addChild(literal("added").executes(RUN).build());
        ErisRootNode root = eris.getRoot();
        assertThat(eris.getRoot().getChild("late").getChild("added")).isNull();
        assertThat(root.origins().desyncs()).isEqualTo(1);
        root.origins().sync();
        CommandNode<CommandSourceStack> added = eris.getRoot().getChild("late").getChild("added");
        assertThat(added).isInstanceOf(ErisLiteralNode.class);
        assertThat(root.origins().desyncs()).isZero();
        assertThat(root.origins().census().foreign()).isZero();
    }

    @Test
    void syncReplaysInInsertionOrderSoTheLastWriterKeepsWinning() {
        ErisCommandDispatcher eris = dispatcher();
        List<Command<CommandSourceStack>> last = new ArrayList<>();
        for (int i = 0; i < 200; i++) {
            String name = "cmd" + i;
            Command<CommandSourceStack> a = context -> 1;
            Command<CommandSourceStack> b = context -> 2;
            Command<CommandSourceStack> c = context -> 3;
            eris.register(literal(name).executes(a).then(literal("sub").executes(a)));
            eris.getRoot()
                    .addChild(literal(name).executes(b).then(literal("sub").executes(b)).build());
            eris.register(literal(name).executes(c).then(literal("sub").executes(c)));
            last.add(c);
        }
        eris.getRoot().origins().sync();
        eris.getRoot().origins().sync(); // idempotent
        for (int i = 0; i < 200; i++) {
            CommandNode<CommandSourceStack> node = eris.getRoot().getChild("cmd" + i);
            assertThat(node.getCommand()).isSameAs(last.get(i));
            assertThat(node.getChild("sub").getCommand()).isSameAs(last.get(i));
        }
    }

    @Test
    void foreignNodeClassesAreKeptAndCounted() {
        ErisCommandDispatcher eris = dispatcher();
        class Custom extends LiteralCommandNode<CommandSourceStack> {
            Custom() {
                super("custom", RUN, source -> true, null, null, false);
            }
        }
        Custom custom = new Custom();
        eris.getRoot().addChild(custom);
        assertThat(eris.getRoot().getChild("custom")).isSameAs(custom);
        OriginRegistry.Census census = (eris.getRoot()).origins().census();
        assertThat(census.foreign()).isEqualTo(1);
        assertThat(census.foreignByClass()).containsKey(Custom.class.getName());
    }

    @Test
    void aRootCannotBeInserted() {
        ErisCommandDispatcher eris = dispatcher();
        RootCommandNode<CommandSourceStack> other = new RootCommandNode<>();
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> eris.getRoot().addChild(other))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
