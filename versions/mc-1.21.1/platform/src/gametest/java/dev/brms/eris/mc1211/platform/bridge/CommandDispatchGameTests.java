// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.CommandOwner;
import dev.brms.eris.bridge.CommandSenderBridge;
import dev.brms.eris.bridge.SenderKind;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.TestModCommands;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.rcon.RconConsoleSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Sheep;
import net.minecraft.world.entity.vehicle.MinecartCommandBlock;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.BaseCommandBlock;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.CommandEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.Filter;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;

/**
 * {@code CommandBridge#dispatch} on the live server (ADR-034 part A): vanilla and mod commands run
 * as a bridge sender, ADR-023 ownership decides who a label reaches, an unknown label is false, and
 * the failures are Paper's. Every test is one synchronous body on the server thread.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class CommandDispatchGameTests {

    private CommandDispatchGameTests() {}

    private static MinecraftServer server(GameTestHelper helper) {
        return helper.getLevel().getServer();
    }

    private static ErisGameBridge bridge(GameTestHelper helper) {
        return new ErisGameBridge(server(helper), System.getLogger("eris-test"));
    }

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    /** A real player in the player list, not an op. */
    private static ServerPlayer player(GameTestHelper helper) {
        UUID id = UUID.randomUUID();
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-d-" + id.toString().substring(0, 8)), false);
        ServerPlayer player =
                new ServerPlayer(
                        server(helper),
                        helper.getLevel(),
                        cookie.gameProfile(),
                        cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        server(helper).getPlayerList().placeNewPlayer(connection, player, cookie);
        player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        return player;
    }

    private static void removePlayer(GameTestHelper helper, ServerPlayer player) {
        server(helper).getPlayerList().remove(player);
    }

    private static Sheep sheep(GameTestHelper helper) {
        Sheep sheep = EntityType.SHEEP.create(helper.getLevel());
        sheep.moveTo(helper.absoluteVec(new Vec3(1.5, 2, 1.5)));
        helper.getLevel().addFreshEntity(sheep);
        return sheep;
    }

    /** Plain decimals: gametest areas sit far out, where Double#toString switches to 1.2E7. */
    private static String coordinates(Vec3 at) {
        return String.format(java.util.Locale.ROOT, "%.2f %.2f %.2f", at.x, at.y, at.z);
    }

    private static ServerLevel overworldCheck(GameTestHelper helper) {
        return helper.getLevel();
    }

    /** A sender that only claims to be something: never mapped, whatever its kind says. */
    private static final class Claiming implements CommandSenderBridge {
        private final SenderKind kind;

        Claiming(SenderKind kind) {
            this.kind = kind;
        }

        @Override
        public String name() {
            return "claiming";
        }

        @Override
        public void sendMessage(String legacyText) {}

        @Override
        public void sendComponent(String componentJson) {}

        @Override
        public boolean hasPermission(String permission) {
            return true;
        }

        @Override
        public SenderKind kind() {
            return kind;
        }
    }

    private static Throwable thrownBy(Runnable action) {
        try {
            action.run();
            return null;
        } catch (Throwable t) {
            return t;
        }
    }

    // ---- vanilla ---------------------------------------------------------------------------

    /**
     * The line is parsed as given, as on Paper: the label {@code /eristestmod} keeps its slash and
     * does not run {@code eristestmod}.
     */
    @GameTest(template = "empty")
    public static void aLabelWithItsOwnSlashIsNotStripped(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        try {
            int plain = TestModCommands.RUNS.get();
            int slashed = TestModCommands.SLASH_RUNS.get();
            require(
                    helper,
                    bridge.commands().dispatch(bridge.console(), "/eristestmod"),
                    "the command is known");
            require(
                    helper,
                    TestModCommands.SLASH_RUNS.get() == slashed + 1
                            && TestModCommands.RUNS.get() == plain,
                    "ran slashed="
                            + (TestModCommands.SLASH_RUNS.get() - slashed)
                            + " plain="
                            + (TestModCommands.RUNS.get() - plain));
            require(
                    helper,
                    !bridge.commands().dispatch(bridge.console(), "/gamemode creative"),
                    "a slash in front of an unknown label is unknown");
        } finally {
            bridge.close();
        }
        helper.succeed();
    }

    /** {@code tp} as the console moves the entity; {@code minecraft:tp} is the same command. */
    @GameTest(template = "empty")
    public static void tpRunsAsTheConsoleAndMinecraftTpToo(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Sheep sheep = sheep(helper);
        List<String> replies = new ArrayList<>();
        CommandSenderBridge console =
                new McFeedbackForwardingSender(
                        bridge.console(), message -> replies.add(message.getString()));
        Vec3 first = helper.absoluteVec(new Vec3(3.5, 2, 3.5));
        Vec3 second = helper.absoluteVec(new Vec3(5.5, 2, 4.5));
        // The entity is looked up by UUID across the levels: wait until the server sees it.
        helper.succeedWhen(() -> {
            try {
                if (server(helper).overworld().getEntity(sheep.getUUID()) == null
                        && helper.getLevel().getEntity(sheep.getUUID()) == null) {
                    helper.fail("the server does not see the entity yet");
                }
                boolean ran =
                        bridge.commands()
                                .dispatch(
                                        console,
                                        "tp " + sheep.getUUID() + " " + coordinates(first));
                require(helper, ran, "tp did not report the label as existing");
                require(
                        helper,
                        sheep.position().distanceTo(first) < 0.01,
                        "tp did not move the entity: "
                                + sheep.position()
                                + " vs "
                                + first
                                + " replies "
                                + replies);
                require(
                        helper,
                        bridge.commands().ownerOf("tp") == CommandOwner.VANILLA
                                && bridge.commands().ownerOf("minecraft:tp")
                                        == CommandOwner.VANILLA,
                        "tp is not vanilla's");
                ran =
                        bridge.commands()
                                .dispatch(
                                        console,
                                        "minecraft:tp "
                                                + sheep.getUUID()
                                                + " "
                                                + coordinates(second));
                require(helper, ran, "minecraft:tp did not report the label as existing");
                require(
                        helper,
                        sheep.position().distanceTo(second) < 0.01,
                        "minecraft:tp did not move the entity: "
                                + sheep.position()
                                + " replies "
                                + replies);
                // The label is lower-cased, as Paper's SimpleCommandMap does.
                require(
                        helper,
                        bridge.commands().dispatch(console, "TP " + sheep.getUUID() + " ~ ~ ~"),
                        "an upper case label is unknown");
                sheep.discard();
                bridge.close();
            } catch (RuntimeException | Error e) {
                throw e;
            }
        });
    }

    @GameTest(template = "empty")
    public static void giveRunsAndTheItemArrives(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerPlayer player = player(helper);
        try {
            boolean ran =
                    bridge.commands()
                            .dispatch(
                                    bridge.console(),
                                    "give "
                                            + player.getGameProfile().getName()
                                            + " minecraft:diamond 3");
            require(helper, ran, "give did not report the label as existing");
            int count = 0;
            for (var stack : player.getInventory().items) {
                if (stack.is(Items.DIAMOND)) {
                    count += stack.getCount();
                }
            }
            require(helper, count == 3, "the player holds " + count + " diamonds, not 3");
        } finally {
            removePlayer(helper, player);
            bridge.close();
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void anUnknownLabelIsFalseAndRunsNothing(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        try {
            require(
                    helper,
                    !bridge.commands().dispatch(bridge.console(), "eris_no_such_command a b"),
                    "an unknown label returned true");
            require(
                    helper,
                    !bridge.commands().dispatch(bridge.console(), ""),
                    "an empty line returned true");
            // No slash stripping (Paper's SimpleCommandMap does none).
            require(
                    helper,
                    !bridge.commands().dispatch(bridge.console(), "/tp x"),
                    "a slash label returned true");
            require(
                    helper,
                    bridge.commands().ownerOf("eris_no_such_command") == CommandOwner.NONE,
                    "an unknown label has an owner");
            // An unknown label is false before the sender is looked at, as on Paper.
            require(
                    helper,
                    !bridge.commands()
                            .dispatch(new Claiming(SenderKind.OTHER), "eris_no_such_command"),
                    "an unmapped sender with an unknown label did not return false");
        } finally {
            bridge.close();
        }
        helper.succeed();
    }

    // ---- mods and ownership ----------------------------------------------------------------

    @GameTest(template = "empty")
    public static void aModCommandRuns(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        try {
            int before = TestModCommands.RUNS.get();
            require(
                    helper,
                    bridge.commands().ownerOf("eristestmod") == CommandOwner.MOD,
                    "the test mod's command is not a mod command");
            require(
                    helper,
                    bridge.commands().dispatch(bridge.console(), "eristestmod"),
                    "the mod command is unknown");
            require(
                    helper,
                    TestModCommands.RUNS.get() == before + 1,
                    "the mod command did not run exactly once");
            var labels = bridge.commands().rootLabels();
            require(
                    helper,
                    labels.contains("eristestmod")
                            && labels.contains("tp")
                            && labels.contains("minecraft:tp")
                            && labels.contains("neoforge"),
                    "rootLabels misses a vanilla, a namespaced or a mod label: " + labels.size());
            boolean immutable =
                    thrownBy(() -> labels.add("x")) instanceof UnsupportedOperationException;
            require(helper, immutable, "rootLabels is modifiable");
        } finally {
            bridge.close();
        }
        helper.succeed();
    }

    /** A plugin label over a vanilla one reaches the plugin; {@code minecraft:} reaches vanilla. */
    @GameTest(template = "empty")
    public static void pluginOverVanillaAndMinecraftPrefix(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        MinecraftServer server = server(helper);
        Difficulty before = server.getWorldData().getDifficulty();
        List<String> seen = new ArrayList<>();
        Subscription registration =
                bridge.commands()
                        .register(
                                "difficulty",
                                List.of("erisdisp:difficulty"),
                                (sender, label, args) -> {
                                    seen.add(label + "|" + String.join(" ", args));
                                    return true;
                                });
        try {
            require(
                    helper,
                    bridge.commands().ownerOf("difficulty") == CommandOwner.PLUGIN,
                    "a plugin over vanilla does not own the label: "
                            + bridge.commands().ownerOf("difficulty"));
            require(
                    helper,
                    bridge.commands().ownerOf("minecraft:difficulty") == CommandOwner.VANILLA
                            && bridge.commands().ownerOf("erisdisp:difficulty")
                                    == CommandOwner.PLUGIN,
                    "the namespaced owners are wrong");
            require(
                    helper,
                    bridge.commands().dispatch(bridge.console(), "difficulty hard")
                            && seen.equals(List.of("difficulty|hard")),
                    "the plugin did not get the line: " + seen);
            require(
                    helper,
                    server.getWorldData().getDifficulty() == before,
                    "vanilla ran although the plugin owns the label");
            Difficulty target =
                    before == Difficulty.PEACEFUL ? Difficulty.EASY : Difficulty.PEACEFUL;
            require(
                    helper,
                    bridge.commands()
                            .dispatch(bridge.console(), "minecraft:difficulty " + target.getKey()),
                    "minecraft:difficulty is unknown");
            require(
                    helper,
                    server.getWorldData().getDifficulty() == target && seen.size() == 1,
                    "minecraft:difficulty did not reach vanilla");
            require(
                    helper,
                    bridge.commands().rootLabels().contains("erisdisp:difficulty"),
                    "rootLabels misses the plugin's namespaced label");
        } finally {
            registration.close();
            server.setDifficulty(before, true);
            bridge.close();
        }
        helper.succeed();
    }

    /** ADR-023: a mod keeps its label against a same-name plugin command, and so does dispatch. */
    @GameTest(template = "empty")
    public static void aModLabelWithASamePluginCommandReachesTheMod(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        List<String> seen = new ArrayList<>();
        Subscription registration =
                bridge.commands()
                        .register(
                                "eristestmod",
                                List.of("erisdisp:eristestmod"),
                                (sender, label, args) -> {
                                    seen.add(label);
                                    return true;
                                });
        try {
            int before = TestModCommands.RUNS.get();
            require(
                    helper,
                    bridge.commands().ownerOf("eristestmod") == CommandOwner.MOD,
                    "the mod lost its label: " + bridge.commands().ownerOf("eristestmod"));
            require(
                    helper,
                    bridge.commands().dispatch(bridge.console(), "eristestmod"),
                    "eristestmod is unknown");
            require(
                    helper,
                    TestModCommands.RUNS.get() == before + 1 && seen.isEmpty(),
                    "the line did not reach the mod only: " + seen);
            require(
                    helper,
                    bridge.commands().dispatch(bridge.console(), "erisdisp:eristestmod")
                            && seen.equals(List.of("erisdisp:eristestmod")),
                    "the plugin's own namespaced way in is not the plugin's: " + seen);
        } finally {
            registration.close();
            bridge.close();
        }
        helper.succeed();
    }

    /** A plugin that unregistered its label no longer owns it. */
    @GameTest(template = "empty")
    public static void anUnregisteredPluginLabelIsNobodys(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Subscription registration =
                bridge.commands()
                        .register(
                                "eris_dispatch_gone",
                                List.of("erisdisp:eris_dispatch_gone"),
                                (sender, label, args) -> true);
        try {
            require(
                    helper,
                    bridge.commands().ownerOf("eris_dispatch_gone") == CommandOwner.PLUGIN
                            && bridge.commands().dispatch(bridge.console(), "eris_dispatch_gone"),
                    "the live plugin label is not the plugin's");
            registration.close();
            require(
                    helper,
                    bridge.commands().ownerOf("eris_dispatch_gone") == CommandOwner.NONE
                            && !bridge.commands().dispatch(bridge.console(), "eris_dispatch_gone")
                            && !bridge.commands().rootLabels().contains("eris_dispatch_gone"),
                    "a dead plugin label is still dispatchable");
        } finally {
            registration.close();
            bridge.close();
        }
        helper.succeed();
    }

    // ---- failures --------------------------------------------------------------------------

    @GameTest(template = "empty")
    public static void anAsyncDispatchThrowsPapersMessage(GameTestHelper helper)
            throws InterruptedException {
        ErisGameBridge bridge = bridge(helper);
        AtomicReference<Throwable> thrown = new AtomicReference<>();
        try {
            Thread thread =
                    new Thread(
                            () ->
                                    thrown.set(
                                            thrownBy(() ->
                                                    bridge.commands()
                                                            .dispatch(bridge.console(), "tp a b"))),
                            "eris-dispatch-async");
            thread.start();
            thread.join();
        } finally {
            bridge.close();
        }
        require(
                helper,
                thrown.get() instanceof IllegalStateException
                        && "Asynchronous Command Dispatched Async: tp a b!"
                                .equals(thrown.get().getMessage()),
                "the async dispatch threw " + thrown.get());
        helper.succeed();
    }

    /** A dispatch that fails is logged with the label only: the arguments may hold a password. */
    @GameTest(template = "empty")
    public static void aFailingDispatchIsLoggedWithoutItsArguments(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        List<String> logged = new java.util.concurrent.CopyOnWriteArrayList<>();
        LoggerContext context = (LoggerContext) LogManager.getContext(false);
        AbstractAppender appender =
                new AbstractAppender(
                        "eris-dispatch-capture", (Filter) null, null, true, Property.EMPTY_ARRAY) {
                    @Override
                    public void append(LogEvent event) {
                        logged.add(event.getMessage().getFormattedMessage());
                    }
                };
        appender.start();
        context.getConfiguration().getRootLogger().addAppender(appender, null, null);
        context.updateLoggers();
        java.util.function.Consumer<CommandEvent> failing =
                event -> {
                    if (event.getParseResults().getReader().getString().contains("hunter2")) {
                        throw new IllegalStateException("eris-test listener failed");
                    }
                };
        NeoForge.EVENT_BUS.addListener(failing);
        try {
            require(
                    helper,
                    bridge.commands().dispatch(bridge.console(), "say hunter2secret"),
                    "say is a known label");
        } finally {
            NeoForge.EVENT_BUS.unregister(failing);
            context.getConfiguration().getRootLogger().removeAppender(appender.getName());
            context.updateLoggers();
            appender.stop();
            bridge.close();
        }
        require(
                helper,
                logged.stream().anyMatch(line -> line.contains("Command 'say' threw")),
                "the failure was not logged: " + logged);
        require(
                helper,
                logged.stream().noneMatch(line -> line.contains("hunter2secret")),
                "the arguments were logged");
        helper.succeed();
    }

    /** As Paper's handleCommand, one slash is dropped: "//x" runs the command "/x". */
    @GameTest(template = "empty")
    public static void chatKeepsTheSecondSlashOfACommand(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerPlayer player = player(helper);
        List<String> ran = new ArrayList<>();
        try {
            bridge.commands()
                    .register(
                            "/eriswand",
                            List.of(),
                            (sender, label, args) -> {
                                ran.add(label);
                                return true;
                            });
            bridge.wrap(player).chat("//eriswand");
        } finally {
            removePlayer(helper, player);
            bridge.close();
        }
        require(helper, ran.equals(List.of("/eriswand")), "ran " + ran);
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void anUnmappedSenderThrows(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        try {
            // A foreign sender never maps, whatever kind() says it is.
            for (SenderKind claimed : SenderKind.values()) {
                Throwable thrown =
                        thrownBy(() -> bridge.commands().dispatch(new Claiming(claimed), "tp a b"));
                require(
                        helper,
                        thrown instanceof IllegalArgumentException
                                && "Unsupported sender: claiming".equals(thrown.getMessage()),
                        "a foreign sender claiming " + claimed + " did not throw: " + thrown);
            }
            // A platform sender around a source the platform does not know is OTHER and throws.
            CommandSource unknown =
                    new CommandSource() {
                        @Override
                        public void sendSystemMessage(Component message) {}

                        @Override
                        public boolean acceptsSuccess() {
                            return false;
                        }

                        @Override
                        public boolean acceptsFailure() {
                            return false;
                        }

                        @Override
                        public boolean shouldInformAdmins() {
                            return false;
                        }
                    };
            CommandSenderBridge other =
                    bridge.sender(server(helper).createCommandSourceStack().withSource(unknown));
            require(
                    helper,
                    other.kind() == SenderKind.OTHER,
                    "an unknown source is " + other.kind());
            Throwable thrown = thrownBy(() -> bridge.commands().dispatch(other, "tp a b"));
            require(
                    helper,
                    thrown instanceof IllegalArgumentException,
                    "an unknown source did not throw: " + thrown);
            thrown = thrownBy(() -> bridge.commands().proxied(other, bridge.console()));
            require(
                    helper,
                    thrown instanceof IllegalArgumentException,
                    "proxied accepted an unmapped caller: " + thrown);
            require(
                    helper,
                    thrownBy(() -> bridge.commands().dispatch(null, "tp"))
                                    instanceof NullPointerException
                            && thrownBy(() -> bridge.commands().dispatch(bridge.console(), null))
                                    instanceof NullPointerException,
                    "null arguments are not rejected");
        } finally {
            bridge.close();
        }
        helper.succeed();
    }

    /** The sender lacks the permission: the refusal is the game's, the label exists, so true. */
    @GameTest(template = "empty")
    public static void aPermissionRefusalReturnsTrueAndRunsNothing(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        MinecraftServer server = server(helper);
        ServerPlayer player = player(helper);
        Difficulty before = server.getWorldData().getDifficulty();
        try {
            CommandSenderBridge sender = bridge.sender(player.createCommandSourceStack());
            require(helper, sender.kind() == SenderKind.PLAYER, "a player is " + sender.kind());
            require(
                    helper,
                    !player.createCommandSourceStack().hasPermission(2),
                    "the test player is an operator");
            Difficulty target =
                    before == Difficulty.PEACEFUL ? Difficulty.EASY : Difficulty.PEACEFUL;
            boolean ran = bridge.commands().dispatch(sender, "difficulty " + target.getKey());
            require(helper, ran, "a refused command returned false");
            require(
                    helper,
                    server.getWorldData().getDifficulty() == before,
                    "the refused command ran");
        } finally {
            server.setDifficulty(before, true);
            removePlayer(helper, player);
            bridge.close();
        }
        helper.succeed();
    }

    // ---- sender mapping --------------------------------------------------------------------

    private static final class RecordingBlock extends BaseCommandBlock {
        private final ServerLevel level;

        RecordingBlock(ServerLevel level) {
            this.level = level;
        }

        @Override
        public ServerLevel getLevel() {
            return level;
        }

        @Override
        public void onUpdated() {}

        @Override
        public Vec3 getPosition() {
            return Vec3.ZERO;
        }

        @Override
        public CommandSourceStack createCommandSourceStack() {
            return new CommandSourceStack(
                    this,
                    Vec3.ZERO,
                    net.minecraft.world.phys.Vec2.ZERO,
                    level,
                    2,
                    "@",
                    Component.literal("@"),
                    level.getServer(),
                    null);
        }

        @Override
        public boolean isValid() {
            return true;
        }
    }

    @GameTest(template = "empty")
    public static void everyMappedKindRunsACommand(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        MinecraftServer server = server(helper);
        ServerLevel level = overworldCheck(helper);
        ServerPlayer player = player(helper);
        try {
            // console
            require(
                    helper,
                    bridge.console().kind() == SenderKind.CONSOLE,
                    "the console is " + bridge.console().kind());

            // command block
            RecordingBlock block = new RecordingBlock(level);
            CommandSenderBridge blockSender = bridge.sender(block.createCommandSourceStack());
            require(
                    helper,
                    blockSender.kind() == SenderKind.COMMAND_BLOCK,
                    "a command block is " + blockSender.kind());
            require(
                    helper,
                    bridge.commands().dispatch(blockSender, "difficulty")
                            && block.getLastOutput() != null,
                    "the command block got no reply");

            // command block minecart
            MinecartCommandBlock cart =
                    new MinecartCommandBlock(EntityType.COMMAND_BLOCK_MINECART, level);
            CommandSenderBridge cartSender =
                    bridge.sender(cart.getCommandBlock().createCommandSourceStack());
            require(
                    helper,
                    cartSender.kind() == SenderKind.COMMAND_BLOCK_MINECART,
                    "a minecart is " + cartSender.kind());
            require(
                    helper,
                    bridge.commands().dispatch(cartSender, "difficulty")
                            && cart.getCommandBlock().getLastOutput() != null,
                    "the minecart got no reply");

            // rcon
            RconConsoleSource rcon = new RconConsoleSource(server);
            CommandSenderBridge rconSender = bridge.sender(rcon.createCommandSourceStack());
            require(helper, rconSender.kind() == SenderKind.RCON, "rcon is " + rconSender.kind());
            rcon.prepareForCommand();
            require(
                    helper,
                    bridge.commands().dispatch(rconSender, "difficulty")
                            && !rcon.getCommandResponse().isEmpty(),
                    "rcon got no reply");

            // feedback forwarding
            List<String> forwarded = new ArrayList<>();
            CommandSenderBridge forwarding =
                    new McFeedbackForwardingSender(
                            bridge.console(), message -> forwarded.add(message.getString()));
            require(
                    helper,
                    forwarding.kind() == SenderKind.FEEDBACK_FORWARDING
                            && bridge.commands().dispatch(forwarding, "difficulty")
                            && forwarded.size() == 1,
                    "the forwarding sender did not forward: " + forwarded);

            // proxied: the callee's authority, the caller's replies
            List<String> replies = new ArrayList<>();
            CommandSenderBridge caller =
                    new McFeedbackForwardingSender(
                            bridge.console(), message -> replies.add(message.getString()));
            CommandSenderBridge proxied = bridge.commands().proxied(caller, bridge.console());
            require(helper, proxied.kind() == SenderKind.PROXIED, "proxied is " + proxied.kind());
            require(
                    helper,
                    bridge.commands().dispatch(proxied, "difficulty") && replies.size() == 1,
                    "the proxied sender's feedback did not reach the caller: " + replies);
            // A non-operator callee keeps its own authority: the command is refused.
            CommandSenderBridge weak = bridge.sender(player.createCommandSourceStack());
            replies.clear();
            Difficulty before = server.getWorldData().getDifficulty();
            CommandSenderBridge weakProxy = bridge.commands().proxied(caller, weak);
            require(
                    helper,
                    bridge.commands().dispatch(weakProxy, "difficulty hard")
                            && server.getWorldData().getDifficulty() == before,
                    "a proxied non-operator callee ran an operator command");
            require(helper, !replies.isEmpty(), "the refusal did not reach the caller");
        } finally {
            removePlayer(helper, player);
            bridge.close();
        }
        helper.succeed();
    }
}
