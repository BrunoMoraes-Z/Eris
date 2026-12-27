// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.CommandBridge;
import dev.brms.eris.bridge.SenderKind;
import dev.brms.eris.bridge.ServerCommand;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.CommandMixinSupport;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.MixinAudit;
import dev.brms.eris.mc1211.platform.PluginService;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.dedicated.DedicatedServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.vehicle.MinecartCommandBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.CommandBlockEntity;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.CommandEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * In-game tests of the command block site of ADR-067. The console and RCON sites belong to the
 * dedicated server, which a GameTest server is not: here only their application is checked, and the
 * system test runs them. The hook is global, so these run in their own batch.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings("try") // a subscription is held open, not called
public final class ServerCommandGameTests {

    private static final String BATCH = "eris_server_commands";

    private ServerCommandGameTests() {}

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    private static CommandBridge commands(GameTestHelper helper) {
        ErisGameBridge bridge = PluginService.bridge();
        if (bridge == null) {
            helper.fail("The plugin service has no live bridge");
        }
        return bridge.commands();
    }

    private static Subscription listen(GameTestHelper helper, Consumer<ServerCommand> handler) {
        return commands(helper).serverCommand().subscribe(handler);
    }

    private static String setStone(BlockPos pos) {
        return "setblock " + pos.getX() + " " + pos.getY() + " " + pos.getZ() + " stone";
    }

    /** A new command block, so that the once-per-game-time guard of the game does not count. */
    private static CommandBlockEntity block(GameTestHelper helper, BlockPos pos, String command) {
        ServerLevel level = helper.getLevel();
        level.setBlock(pos, Blocks.AIR.defaultBlockState(), 2 | 16);
        level.setBlock(pos, Blocks.COMMAND_BLOCK.defaultBlockState(), 2 | 16);
        CommandBlockEntity entity = (CommandBlockEntity) level.getBlockEntity(pos);
        entity.getCommandBlock().setCommand(command);
        return entity;
    }

    /** Runs a block's command; returns its comparator output. */
    private static int run(GameTestHelper helper, CommandBlockEntity entity) {
        ServerLevel level = helper.getLevel();
        require(helper, entity.getCommandBlock().performCommand(level), "the block ran");
        BlockPos pos = entity.getBlockPos();
        return level.getBlockState(pos).getAnalogOutputSignal(level, pos);
    }

    private static boolean stone(GameTestHelper helper, BlockPos pos) {
        boolean found = helper.getLevel().getBlockState(pos).is(Blocks.STONE);
        helper.getLevel().setBlock(pos, Blocks.AIR.defaultBlockState(), 2 | 16);
        return found;
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void commandBlockIsAskedAndCanBeCancelledOrEdited(GameTestHelper helper) {
        BlockPos at = helper.absolutePos(new BlockPos(1, 2, 1));
        BlockPos target = helper.absolutePos(new BlockPos(3, 2, 1));
        BlockPos other = helper.absolutePos(new BlockPos(3, 2, 3));
        List<String> seen = new ArrayList<>();
        List<String> ran = new ArrayList<>();
        Consumer<CommandEvent> parsed =
                event -> ran.add(event.getParseResults().getReader().getString());
        NeoForge.EVENT_BUS.addListener(CommandEvent.class, parsed);
        try {
            Consumer<ServerCommand> note =
                    command ->
                            seen.add(
                                    command.sender().kind()
                                            + " "
                                            + command.sender().name()
                                            + " "
                                            + command.command());
            try (Subscription subscription = listen(helper, note)) {
                require(helper, run(helper, block(helper, at, "/" + setStone(target))) == 1, "ran");
                require(helper, stone(helper, target), "allowed");
                require(
                        helper,
                        seen.equals(List.of(SenderKind.COMMAND_BLOCK + " @ " + setStone(target))),
                        "one leading slash is gone: " + seen);
                require(helper, ran.equals(List.of(setStone(target))), "ran once: " + ran);
            }
            seen.clear();
            ran.clear();
            try (Subscription subscription = listen(helper, c -> c.cancelled(true))) {
                CommandBlockEntity cancelled = block(helper, at, setStone(target));
                require(helper, run(helper, cancelled) == 0, "comparator output of a cancel");
                require(helper, !stone(helper, target), "cancelled runs nothing");
                require(helper, ran.isEmpty(), "a cancel reaches no CommandEvent: " + ran);
                require(
                        helper,
                        !cancelled.getCommandBlock().performCommand(helper.getLevel()),
                        "it still counts as its run of this tick");
            }
            try (Subscription subscription = listen(helper, c -> c.command(setStone(other)))) {
                require(helper, run(helper, block(helper, at, setStone(target))) == 1, "edited");
                require(helper, !stone(helper, target), "the typed command did not run");
                require(helper, stone(helper, other), "the replacement ran");
                require(helper, ran.equals(List.of(setStone(other))), "once, edited: " + ran);
            }
            seen.clear();
            try (Subscription subscription = listen(helper, note)) {
                // NeoForge strips one slash; an untouched command keeps the game's behaviour.
                run(helper, block(helper, at, "//" + setStone(target)));
                require(helper, !stone(helper, target), "two slashes do not run");
                require(
                        helper,
                        seen.size() == 1 && seen.get(0).endsWith(" /" + setStone(target)),
                        "seen with one slash: " + seen);
            }
            try (Subscription subscription =
                    listen(
                            helper,
                            c -> {
                                throw new IllegalStateException("boom");
                            })) {
                require(helper, run(helper, block(helper, at, setStone(target))) == 1, "isolated");
                require(helper, stone(helper, target), "a failing listener changes nothing");
            }
            require(helper, CommandMixinSupport.server() == null, "off without listeners");
        } finally {
            NeoForge.EVENT_BUS.unregister(parsed);
            helper.getLevel().setBlock(at, Blocks.AIR.defaultBlockState(), 2 | 16);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void commandMinecartIsAsked(GameTestHelper helper) {
        BlockPos at = helper.absolutePos(new BlockPos(1, 2, 1));
        BlockPos target = helper.absolutePos(new BlockPos(3, 2, 1));
        MinecartCommandBlock cart =
                new MinecartCommandBlock(
                        helper.getLevel(), at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        cart.getCommandBlock().setCommand("/" + setStone(target));
        helper.getLevel().addFreshEntity(cart);
        List<ServerCommand> seen = new ArrayList<>();
        try (Subscription subscription =
                listen(
                        helper,
                        c -> {
                            seen.add(c);
                            require(helper, c.sender().entity() != null, "the cart is the sender");
                            c.cancelled(true);
                        })) {
            cart.getCommandBlock().performCommand(helper.getLevel());
            require(helper, seen.size() == 1, "asked once: " + seen.size());
            require(
                    helper,
                    seen.get(0).sender().kind() == SenderKind.COMMAND_BLOCK_MINECART,
                    "kind " + seen.get(0).sender().kind());
            require(helper, cart.getCommandBlock().getSuccessCount() == 0, "no success");
            require(helper, !stone(helper, target), "cancelled");
        } finally {
            cart.discard();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void dispatchedAndDirectCommandsDoNotFire(GameTestHelper helper) {
        var server = helper.getLevel().getServer();
        List<ServerCommand> seen = new ArrayList<>();
        ErisGameBridge bridge = PluginService.bridge();
        try (Subscription subscription = listen(helper, seen::add)) {
            server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "list");
            bridge.commands().dispatch(bridge.console(), "list");
            require(helper, seen.isEmpty(), "not asked: " + seen.size());
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void consoleAndRconSitesAreApplied(GameTestHelper helper) {
        List<String> merged =
                Arrays.stream(DedicatedServer.class.getDeclaredMethods())
                        .map(method -> method.getName())
                        .filter(name -> name.contains("eris$"))
                        .toList();
        for (String handler : List.of("eris$consoleCommand", "eris$remoteCommand")) {
            require(
                    helper,
                    merged.stream().anyMatch(name -> name.endsWith(handler)),
                    handler + " is missing: " + merged);
        }
        require(helper, MixinAudit.isApplied("DedicatedServerCommandMixin"), "audit: console");
        require(helper, MixinAudit.isApplied("BaseCommandBlockMixin"), "audit: command block");
        helper.succeed();
    }
}
