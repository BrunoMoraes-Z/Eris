// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.api.permission.ErisPermissions;
import dev.brms.eris.bridge.PermissionProvider;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.bridge.Tri;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.PluginService;
import io.netty.channel.embedded.EmbeddedChannel;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.players.ServerOpListEntry;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.CommandBlockEntity;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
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
 * Commands of a mod machine: the operator list decides its level, no permission provider is asked,
 * and every command of a mod block is logged (ADR-040 section 6, M2 and M2b).
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class MachineCommandGameTests {

    private MachineCommandGameTests() {}

    private static MinecraftServer server(GameTestHelper helper) {
        return helper.getLevel().getServer();
    }

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    private static ServerPlayer player(GameTestHelper helper, UUID id) {
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-c-" + id.toString().substring(0, 8)), false);
        ServerPlayer player =
                new ServerPlayer(
                        server(helper),
                        helper.getLevel(),
                        cookie.gameProfile(),
                        cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        server(helper).getPlayerList().placeNewPlayer(connection, player, cookie);
        return player;
    }

    private static void run(GameTestHelper helper, CommandSourceStack source, String command) {
        server(helper).getCommands().performPrefixedCommand(source.withSuppressedOutput(), command);
    }

    private static String setblock(BlockPos pos, String block) {
        return "setblock " + pos.getX() + " " + pos.getY() + " " + pos.getZ() + " " + block;
    }

    private static FakePlayer machine(GameTestHelper helper, UUID id, String name) {
        return FakePlayerFactory.get(helper.getLevel(), new GameProfile(id, name));
    }

    private static CommandEvent event(
            GameTestHelper helper, CommandSourceStack source, String command) {
        return new CommandEvent(
                server(helper).getCommands().getDispatcher().parse(command, source));
    }

    // A mod's command source: an object of a class from outside the game, NeoForge and Eris.
    private static CommandSource modSource() {
        return (CommandSource)
                Proxy.newProxyInstance(
                        MachineCommandGameTests.class.getClassLoader(),
                        new Class<?>[] {CommandSource.class},
                        (proxy, method, args) ->
                                switch (method.getName()) {
                                    case "hashCode" -> System.identityHashCode(proxy);
                                    case "equals" -> proxy == args[0];
                                    default -> false;
                                });
    }

    private static CommandSourceStack noEntity(
            GameTestHelper helper, CommandSource source, ServerLevel level) {
        return new CommandSourceStack(
                source,
                Vec3.atCenterOf(helper.absolutePos(new BlockPos(1, 2, 1))),
                Vec2.ZERO,
                level,
                4,
                "@",
                Component.literal("@"),
                server(helper),
                null);
    }

    @GameTest(template = "empty")
    public static void anOperatorsMachineHasHisLevelWhenTheCommandRuns(GameTestHelper helper) {
        require(helper, PluginService.active(), "the test server runs plugins");
        UUID id = UUID.randomUUID();
        ServerPlayer owner = player(helper, id);
        GameProfile profile = owner.getGameProfile();
        var list = server(helper).getPlayerList();
        BlockPos pos = helper.absolutePos(new BlockPos(1, 3, 1));
        boolean online = true;
        try {
            FakePlayer fake = machine(helper, id, "Deployer");
            run(helper, fake.createCommandSourceStack(), setblock(pos, "minecraft:stone"));
            require(helper, helper.getLevel().getBlockState(pos).isAir(), "no operator yet");
            // An entry with a level of its own: the test server's default operator level is 0.
            list.getOps().add(new ServerOpListEntry(profile, 2, false));
            require(helper, fake.createCommandSourceStack().hasPermission(2), "the op's level");
            run(helper, fake.createCommandSourceStack(), setblock(pos, "minecraft:stone"));
            require(helper, helper.getLevel().getBlockState(pos).is(Blocks.STONE), "op runs");
            list.remove(owner);
            online = false;
            run(helper, fake.createCommandSourceStack(), setblock(pos, "minecraft:dirt"));
            require(helper, helper.getLevel().getBlockState(pos).is(Blocks.DIRT), "owner offline");
            list.deop(profile);
            run(helper, fake.createCommandSourceStack(), setblock(pos, "minecraft:stone"));
            require(helper, helper.getLevel().getBlockState(pos).is(Blocks.DIRT), "de-opped");
            // A shared identity names nobody, whoever placed the machine.
            FakePlayer shared = machine(helper, UUID.randomUUID(), "[IF]");
            require(helper, !shared.createCommandSourceStack().hasPermission(1), "shared: none");
        } finally {
            list.deop(profile);
            if (online) {
                list.remove(owner);
            }
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aProviderThatGrantsTheOwnerEverythingGrantsTheMachineNothing(
            GameTestHelper helper) {
        UUID id = UUID.randomUUID();
        ServerPlayer owner = player(helper, id);
        PermissionProvider everything =
                new PermissionProvider() {
                    @Override
                    public Tri check(UUID subject, String node) {
                        return subject.equals(id) ? Tri.TRUE : Tri.UNDEFINED;
                    }
                };
        Subscription registration = ErisPermissions.get().addProvider(everything);
        try {
            var root = server(helper).getCommands().getDispatcher().getRoot();
            var node = root.getChild("gamemode");
            require(helper, node.canUse(owner.createCommandSourceStack()), "the owner is granted");
            FakePlayer fake = FakePlayerFactory.get(helper.getLevel(), new GameProfile(id, "[IF]"));
            require(helper, !node.canUse(fake.createCommandSourceStack()), "not the machine");
        } finally {
            registration.close();
            server(helper).getPlayerList().remove(owner);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void theLogNamesTheCommandsOfModBlocksOnly(GameTestHelper helper) {
        List<String> lines = new ArrayList<>();
        ErisGameBridge bridge = new ErisGameBridge(server(helper), System.getLogger("eris-test"));
        UUID id = UUID.randomUUID();
        ServerPlayer human = player(helper, UUID.randomUUID());
        try {
            MachineCommandLog log = new MachineCommandLog(bridge, () -> 0, lines::add);
            FakePlayer fake = machine(helper, id, "[IF]");
            CommandSourceStack own = fake.createCommandSourceStack();
            log.command(event(helper, own.withPermission(2), "say one"));
            require(helper, lines.size() == 1, "a fake player: " + lines);
            BlockPos at = BlockPos.containing(own.getPosition());
            String expected =
                    "Mod block ran a command: /say one | #IF ("
                            + id
                            + ") | level 2 | minecraft:overworld "
                            + at.getX()
                            + " "
                            + at.getY()
                            + " "
                            + at.getZ();
            require(helper, lines.get(0).equals(expected), lines.get(0));
            CommandSource mod = modSource();
            log.command(event(helper, noEntity(helper, mod, helper.getLevel()), "say two"));
            require(helper, lines.size() == 2, "a mod's source");
            require(helper, lines.get(1).contains(mod.getClass().getName()), lines.get(1));
            log.command(
                    event(
                            helper,
                            noEntity(helper, CommandSource.NULL, helper.getLevel()),
                            "say three"));
            require(helper, lines.size() == 3, "the null source without an entity");
            log.command(event(helper, noEntity(helper, mod, null), "say a\nb\u00a7c"));
            require(helper, lines.size() == 4, "a source without a world");
            require(helper, lines.get(3).contains("/say a?b?c | "), lines.get(3));
            require(helper, lines.get(3).contains(" | ? "), lines.get(3));

            CommandBlockEntity block =
                    new CommandBlockEntity(
                            helper.absolutePos(new BlockPos(1, 2, 1)),
                            Blocks.COMMAND_BLOCK.defaultBlockState());
            block.setLevel(helper.getLevel());
            CommandSourceStack console = server(helper).createCommandSourceStack();
            CommandSourceStack person = human.createCommandSourceStack().withPermission(2);
            for (CommandSourceStack source :
                    List.of(
                            console,
                            person,
                            // What a click on a sign builds: level 2 and the null source.
                            person.withSource(CommandSource.NULL),
                            block.getCommandBlock().createCommandSourceStack())) {
                log.command(event(helper, source, "say nobody"));
            }
            // Refused: the machine is no operator.
            log.command(event(helper, own, "say refused"));
            require(helper, lines.size() == 4, "nothing for the others: " + lines);
        } finally {
            server(helper).getPlayerList().remove(human);
            bridge.close();
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void everyCommandIsWrittenOrCounted(GameTestHelper helper) {
        List<String> lines = new ArrayList<>();
        int[] tick = {100};
        ErisGameBridge bridge = new ErisGameBridge(server(helper), System.getLogger("eris-test"));
        try {
            MachineCommandLog log = new MachineCommandLog(bridge, () -> tick[0], lines::add);
            CommandSourceStack first =
                    machine(helper, UUID.randomUUID(), "[IF]")
                            .createCommandSourceStack()
                            .withPermission(2);
            CommandEvent same = event(helper, first, "say same");
            for (int i = 0; i < 1200; i++) {
                log.command(same);
            }
            require(helper, lines.size() == 1, "written once: " + lines.size());
            tick[0] += MachineCommandLog.WINDOW_TICKS - 1;
            log.tick();
            require(helper, lines.size() == 1, "the window is still open");
            tick[0]++;
            log.tick();
            require(helper, lines.size() == 2, "one count at the end");
            require(
                    helper,
                    lines.get(1)
                            .startsWith(
                                    "Mod block repeated a command 1199 times in 60 s: /say same"),
                    lines.get(1));

            lines.clear();
            for (int i = 0; i < 1200; i++) {
                log.command(event(helper, first, "say " + i));
            }
            log.flush();
            require(helper, lines.size() == 61, "60 and one count: " + lines.size());
            require(
                    helper,
                    lines.get(60).startsWith("Mod block commands not shown: 1140 in 0 s from #IF"),
                    lines.get(60));
            require(helper, lines.get(60).endsWith(", last: /say 1199"), lines.get(60));

            lines.clear();
            for (int actor = 0; actor < 10; actor++) {
                CommandSourceStack source =
                        machine(helper, UUID.randomUUID(), "[IF]")
                                .createCommandSourceStack()
                                .withPermission(2);
                for (int i = 0; i < MachineCommandLog.PER_ACTOR; i++) {
                    log.command(event(helper, source, "say " + i));
                }
            }
            require(helper, lines.size() == MachineCommandLog.ENTRIES, "full: " + lines.size());
            log.flush();
            require(
                    helper,
                    lines.get(lines.size() - 1)
                            .startsWith(
                                    "Mod block commands not shown: 88 in 0 s from other machines"),
                    lines.get(lines.size() - 1));
        } finally {
            bridge.close();
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void theLogListensWhileTheBridgeIsOpenAndSkipsCancelledCommands(
            GameTestHelper helper) {
        List<String> logged = new CopyOnWriteArrayList<>();
        LoggerContext context = (LoggerContext) LogManager.getContext(false);
        AbstractAppender appender =
                new AbstractAppender(
                        "eris-machine-log", (Filter) null, null, true, Property.EMPTY_ARRAY) {
                    @Override
                    public void append(LogEvent event) {
                        String message = event.getMessage().getFormattedMessage();
                        if (message.startsWith("Mod block ")) {
                            logged.add(message);
                        }
                    }
                };
        appender.start();
        context.getConfiguration().getRootLogger().addAppender(appender, null, null);
        context.updateLoggers();
        Consumer<CommandEvent> veto =
                event -> {
                    if (event.getParseResults().getReader().getString().contains("vetoed")) {
                        event.setCanceled(true);
                    }
                };
        NeoForge.EVENT_BUS.addListener(veto);
        ErisGameBridge bridge = null;
        try {
            CommandSourceStack source =
                    machine(helper, UUID.randomUUID(), "[IF]")
                            .createCommandSourceStack()
                            .withPermission(2);
            // The test server's own bridge may be listening: count what another one adds.
            run(helper, source, "say alpha");
            int others = logged.size();
            bridge = new ErisGameBridge(server(helper), System.getLogger("eris-test"));
            run(helper, source, "say beta");
            require(helper, logged.size() == 2 * others + 1, "one more line: " + logged);
            run(helper, source, "say vetoed");
            require(helper, logged.size() == 2 * others + 1, "cancelled: " + logged);
            run(helper, source, "say beta");
            logged.clear();
            // The pending count of the repeated command is written when the bridge closes.
            bridge.close();
            bridge = null;
            require(
                    helper,
                    logged.size() == 1
                            && logged.get(0).startsWith("Mod block repeated a command 1 time in ")
                            && logged.get(0).contains(": /say beta | "),
                    "written at close: " + logged);
            logged.clear();
            run(helper, source, "say gamma");
            require(helper, logged.size() == others, "closed: " + logged);
        } finally {
            NeoForge.EVENT_BUS.unregister(veto);
            context.getConfiguration().getRootLogger().removeAppender(appender.getName());
            context.updateLoggers();
            appender.stop();
            if (bridge != null) {
                bridge.close();
            }
        }
        helper.succeed();
    }
}
