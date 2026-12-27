// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.brms.eris.bridge.CommandOwner;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * ADR-034 track 3: {@code Server#dispatchCommand} routing, the read-only wrappers of the game's
 * commands, aliases that reach them and {@code Spigot#restart}. Paper's label handling comes from
 * {@code javap} on build 133 ({@code SimpleCommandMap#dispatch}, {@code CraftServer}).
 */
class CommandDispatchTest {

    @TempDir Path root;

    private FakeBridge bridge;
    private ErisServer server;
    private final List<LogRecord> records = new ArrayList<>();

    @BeforeEach
    void start() throws IOException {
        bridge = new FakeBridge();
        bridge.serverInfo.pluginsFolder = Files.createDirectories(root.resolve("plugins"));
        server = new ErisServer(bridge);
        server.install(new ErisPluginManager(server), null);
        server.getLogger()
                .addHandler(
                        new Handler() {
                            @Override
                            public void publish(LogRecord record) {
                                records.add(record);
                            }

                            @Override
                            public void flush() {}

                            @Override
                            public void close() {}
                        });
        bridge.gameCommands.put("tp", CommandOwner.VANILLA);
        bridge.gameCommands.put("give", CommandOwner.VANILLA);
        bridge.gameCommands.put("minecraft:give", CommandOwner.VANILLA);
        bridge.gameCommands.put("stop", CommandOwner.VANILLA);
        bridge.gameCommands.put("modcmd", CommandOwner.MOD);
        bridge.gameCommands.put("tell", CommandOwner.VANILLA);
        bridge.redirects.put("tell", "msg");
    }

    private String lastLine() {
        return (String) bridge.dispatched.get(bridge.dispatched.size() - 1)[1];
    }

    @Test
    void vanillaAndModLabelsGoToTheGameAndReturnItsAnswer() {
        CommandSender console = server.getConsoleSender();

        assertThat(server.dispatchCommand(console, "tp a b")).isTrue();
        assertThat(lastLine()).isEqualTo("tp a b");
        assertThat(bridge.dispatched.get(0)[0]).isSameAs(bridge.console);
        assertThat(server.dispatchCommand(console, "give a stone")).isTrue();
        assertThat(server.dispatchCommand(console, "modcmd x")).isTrue();
        assertThat(server.dispatchCommand(console, "nosuchcommand x")).isFalse();
        assertThat(bridge.dispatched).hasSize(3);
    }

    @Test
    void labelsAreHandledAsPaperDoes() {
        CommandSender console = server.getConsoleSender();

        // Upper case and repeated or leading spaces: the label is lower-cased, words collapse.
        assertThat(server.dispatchCommand(console, "  TP   a    b ")).isTrue();
        assertThat(lastLine()).isEqualTo("tp a b");
        // No slash stripping: "/tp" is an unknown label.
        assertThat(server.dispatchCommand(console, "/tp a b")).isFalse();
        // A blank line: Paper's fallback reads word 0 of an empty array (observed on build 133).
        assertThatThrownBy(() -> server.dispatchCommand(console, ""))
                .isInstanceOf(ArrayIndexOutOfBoundsException.class);
        assertThatThrownBy(() -> server.dispatchCommand(console, "   "))
                .isInstanceOf(ArrayIndexOutOfBoundsException.class);
        assertThat(bridge.dispatched).hasSize(1);
    }

    @Test
    void nullsAreIllegalArguments() {
        assertThatThrownBy(() -> server.dispatchCommand(null, "tp"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("sender cannot be null");
        assertThatThrownBy(() -> server.dispatchCommand(server.getConsoleSender(), null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("commandLine cannot be null");
    }

    @Test
    void anAsyncCallLogsAnErrorAndThrowsPapersText() throws Exception {
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Thread thread =
                new Thread(() -> {
                    try {
                        server.dispatchCommand(server.getConsoleSender(), "tp a");
                    } catch (Throwable t) {
                        failure.set(t);
                    }
                });
        thread.start();
        thread.join();

        assertThat(failure.get())
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Asynchronous Command Dispatched Async: tp a!");
        assertThat(records).anyMatch(r -> r.getLevel() == Level.SEVERE);
        assertThat(bridge.dispatched).isEmpty();
    }

    @Test
    void aPluginCommandKeepsItsBukkitSenderAndShadowsTheGame() {
        List<CommandSender> seen = new ArrayList<>();
        server.getCommandMap().register("test", plugin("tp", seen));
        bridge.gameCommands.remove("tp"); // the platform answers PLUGIN once the overlay exists

        assertThat(server.dispatchCommand(server.getConsoleSender(), "tp x")).isTrue();
        assertThat(seen).containsExactly(server.getConsoleSender());
        assertThat(bridge.dispatched).isEmpty();
    }

    @Test
    void aCommandRegisteredAtRunTimeStillRoutesToTheMap() {
        List<CommandSender> seen = new ArrayList<>();
        server.simpleCommandMap()
                .withoutBridge(() -> server.getCommandMap().register("t", plugin("raw", seen)));

        assertThat(server.dispatchCommand(server.getConsoleSender(), "raw")).isTrue();
        assertThat(seen).hasSize(1);
    }

    @Test
    void anUnmappableSenderIsRefusedWithPapersException() {
        // A plugin-implemented sender is not one of ours.
        CommandSender own =
                (CommandSender)
                        java.lang.reflect.Proxy.newProxyInstance(
                                getClass().getClassLoader(),
                                new Class<?>[] {CommandSender.class},
                                (proxy, method, args) ->
                                        method.getName().equals("toString") ? "Mine" : null);

        assertThatThrownBy(() -> server.dispatchCommand(own, "tp a"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Cannot make Mine a vanilla command listener");
        assertThatThrownBy(() -> server.dispatchCommand(own, "nosuchcommand"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void theGamesCommandsAreReadOnlyWrappers() {
        Command tp = server.getCommandMap().getCommand("tp");
        Command give = server.getCommandMap().getCommand("minecraft:give");

        assertThat(tp).isNotNull();
        assertThat(tp.getDescription()).isEqualTo("A Mojang provided command.");
        assertThat(tp.getPermission()).isEqualTo("minecraft.command.tp");
        assertThat(tp.canBeOverriden()).isTrue();
        assertThat(give.getPermission()).isEqualTo("minecraft.command.give");
        assertThat(server.getCommandMap().getCommand("modcmd").getPermission())
                .isEqualTo("minecraft.command.modcmd");
        assertThat(server.getCommandMap().getKnownCommands())
                .containsKeys("tp", "give", "minecraft:give", "modcmd", "version");
        assertThat(server.getPluginCommand("tp")).isNull();

        // Executing the wrapper runs the line in the game.
        assertThat(tp.execute(server.getConsoleSender(), "tp", new String[] {"a", "b"})).isTrue();
        assertThat(lastLine()).isEqualTo("tp a b");
    }

    @Test
    void aRedirectedWrapperNamesTheRootAsPaperDoes() {
        assertThat(server.getCommandMap().getCommand("tell").getPermission())
                .isEqualTo("minecraft.command.msg");
        assertThat(server.getCommandMap().getCommand("minecraft:give").getPermission())
                .isEqualTo("minecraft.command.give");
    }

    /**
     * A sender of one kind, standing for what the platform builds for rcon, blocks and entities.
     */
    private static final class KindSender extends FakeBridge.FakeSender {
        private final dev.brms.eris.bridge.SenderKind kind;
        private final dev.brms.eris.bridge.LocationRecord origin;

        KindSender(
                String name,
                dev.brms.eris.bridge.SenderKind kind,
                dev.brms.eris.bridge.LocationRecord origin) {
            super(name);
            this.kind = kind;
            this.origin = origin;
        }

        @Override
        public dev.brms.eris.bridge.SenderKind kind() {
            return kind;
        }

        @Override
        public dev.brms.eris.bridge.LocationRecord blockOrigin() {
            return origin;
        }
    }

    @Test
    void rconAndCommandBlockSendersReachPluginsAsPapersTypesAndDispatchBack() {
        KindSender rcon = new KindSender("Rcon", dev.brms.eris.bridge.SenderKind.RCON, null);
        CommandSender wrapped = server.objects().sender(rcon);
        assertThat(wrapped).isInstanceOf(org.bukkit.command.RemoteConsoleCommandSender.class);
        assertThat(wrapped.getName()).isEqualTo("Rcon");
        assertThat(wrapped.isOp()).isTrue();
        wrapped.sendMessage("hi");
        // RCON gets the text as it is and a line break, as a literal component.
        assertThat(rcon.messages).singleElement().asString().startsWith("json:").contains("hi\\n");
        assertThat(server.dispatchCommand(wrapped, "tp a")).isTrue();
        assertThat(bridge.dispatched.get(0)[0]).isSameAs(rcon);

        KindSender block =
                new KindSender(
                        "@",
                        dev.brms.eris.bridge.SenderKind.COMMAND_BLOCK,
                        new dev.brms.eris.bridge.LocationRecord(
                                "minecraft:overworld", 3.0, 64.0, -2.0, 0f, 0f));
        CommandSender blockSender = server.objects().sender(block);
        assertThat(blockSender).isInstanceOf(org.bukkit.command.BlockCommandSender.class);
        assertThat(blockSender.getName()).isEqualTo("@");
        assertThat(server.dispatchCommand(blockSender, "give a")).isTrue();
        assertThat(bridge.dispatched.get(1)[0]).isSameAs(block);
    }

    @Test
    @SuppressWarnings("deprecation") // the bungee chat API is what plugins call
    void spigotOfNonPlayerSendersDeliversComponentsAsLegacyText() {
        var red = new net.md_5.bungee.api.chat.TextComponent("hi");
        red.setColor(net.md_5.bungee.api.ChatColor.RED);
        for (var kind :
                List.of(
                        dev.brms.eris.bridge.SenderKind.RCON,
                        dev.brms.eris.bridge.SenderKind.COMMAND_BLOCK,
                        dev.brms.eris.bridge.SenderKind.OTHER)) {
            KindSender sender = new KindSender("x", kind, null);
            CommandSender wrapped = server.objects().sender(sender);
            wrapped.spigot().sendMessage(red);
            wrapped.spigot().sendMessage(red, new net.md_5.bungee.api.chat.TextComponent("!"));
            assertThat(sender.messages).hasSize(2);
            if (kind == dev.brms.eris.bridge.SenderKind.RCON) {
                assertThat(sender.messages.get(0)).contains("\u00a7chi\\n");
                assertThat(sender.messages.get(1)).contains("\u00a7chi").contains("!\\n");
            } else {
                assertThat(sender.messages.get(0)).isEqualTo("\u00a7chi");
                assertThat(sender.messages.get(1)).startsWith("\u00a7chi").endsWith("!");
            }
        }
        // As Paper's CraftEntity: dropped, not refused.
        ((CommandSender) zombie()).spigot().sendMessage(red);
        server.getConsoleSender().spigot().sendMessage(red);
    }

    private org.bukkit.entity.Entity zombie() {
        var at =
                new dev.brms.eris.bridge.LocationRecord(
                        "minecraft:overworld", 1.0, 64.0, 1.0, 0f, 0f);
        var fake = new FakeWorlds.FakeLiving(bridge, "minecraft:zombie", at);
        return server.objects().entity(fake);
    }

    @Test
    void anEntityThatNeverRanACommandCanDispatch() {
        org.bukkit.entity.Entity zombie = zombie();

        assertThat(server.dispatchCommand((CommandSender) zombie, "tp a")).isTrue();

        assertThat(bridge.senderRequests).hasSize(1);
        assertThat(bridge.dispatched.get(0)[0]).isSameAs(bridge.builtSenders.get(0));
    }

    @Test
    void twoDispatchesBuildTwoSenders() {
        CommandSender zombie = (CommandSender) zombie();

        server.dispatchCommand(zombie, "tp a");
        server.dispatchCommand(zombie, "tp b");

        assertThat(bridge.builtSenders).hasSize(2);
        assertThat(bridge.dispatched.get(0)[0]).isNotSameAs(bridge.dispatched.get(1)[0]);
    }

    @Test
    void aRemovedEntityStillDispatches() {
        org.bukkit.entity.Entity zombie = zombie();
        zombie.remove();

        assertThat(server.dispatchCommand((CommandSender) zombie, "tp a")).isTrue();
        assertThat(bridge.builtSenders).hasSize(1);
    }

    @Test
    void aBridgeWithoutSenderOfGivesTheRefusalText() {
        bridge.supportsSenderOf = false;
        CommandSender zombie = (CommandSender) zombie();

        assertThatThrownBy(() -> server.dispatchCommand(zombie, "tp a"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("a vanilla command listener");
    }

    @Test
    void registeringOrUnregisteringAWrapperIsRefusedWithAnInfoLine() {
        Command tp = server.getCommandMap().getCommand("tp");

        assertThat(server.getCommandMap().register("x", tp)).isFalse();
        assertThat(server.getCommandMap().getKnownCommands().remove("tp")).isNull();
        assertThat(tp.unregister(server.getCommandMap())).isFalse();
        assertThat(server.getCommandMap().getKnownCommands().remove("give", tp)).isFalse();

        assertThat(records)
                .filteredOn(r -> r.getLevel() == Level.INFO)
                .filteredOn(r -> r.getMessage().contains("/tp"))
                .hasSizeGreaterThanOrEqualTo(3);
        assertThat(server.getCommandMap().getCommand("tp")).isNotNull();
    }

    @Test
    void aPluginCommandOverridesAWrapperInTheMapAndLeavesItWhenRemoved() {
        List<CommandSender> seen = new ArrayList<>();
        Command mine = plugin("tp", seen);
        assertThat(server.getCommandMap().register("test", mine)).isTrue();
        assertThat(server.getCommandMap().getCommand("tp")).isSameAs(mine);

        server.getCommandMap().getKnownCommands().remove("tp");
        assertThat(server.getCommandMap().getCommand("tp").getDescription())
                .isEqualTo("A Mojang provided command.");
    }

    @Test
    void theWrapperPermissionHonoursEitherNode() {
        Command tp = server.getCommandMap().getCommand("tp");
        assertThat(tp.testPermissionSilent(sender(true, "command.tp", false))).isFalse();
        assertThat(tp.testPermissionSilent(sender(true, "minecraft.command.tp", false))).isFalse();
        assertThat(tp.testPermissionSilent(sender(false, "command.tp", true))).isTrue();
        assertThat(tp.testPermissionSilent(sender(true, null, false))).isTrue();
        assertThat(tp.testPermissionSilent(sender(false, null, false))).isFalse();
    }

    /** A sender whose default is {@code byDefault} and with one explicit node (or none). */
    private static CommandSender sender(boolean byDefault, String node, boolean value) {
        return (CommandSender)
                java.lang.reflect.Proxy.newProxyInstance(
                        CommandDispatchTest.class.getClassLoader(),
                        new Class<?>[] {CommandSender.class},
                        (proxy, method, args) ->
                                switch (method.getName()) {
                                    case "isPermissionSet" -> args[0].equals(node);
                                    case "hasPermission" ->
                                            args[0].equals(node) ? value : byDefault;
                                    default -> null;
                                });
    }

    @Test
    void anAliasWhoseTargetIsAVanillaCommandReachesIt() throws IOException {
        Files.writeString(root.resolve("eris.toml"), "[commands.aliases]\nwarp = [\"tp $1 0\"]\n");
        server.aliases().register();

        // The target's first word is a vanilla label: the alias is registered, not skipped.
        // (Running
        // it goes through Bukkit.dispatchCommand, which needs the static server; the differential
        // covers that.)
        assertThat(server.getCommandMap().getCommand("warp"))
                .isInstanceOf(org.bukkit.command.FormattedCommandAlias.class);
        assertThat(records).noneMatch(r -> r.getLevel() == Level.WARNING);
        assertThat(bridge.commands).containsKey("warp");
        assertThat(server.dispatchCommand(server.getConsoleSender(), "tp bob 0")).isTrue();
        assertThat(lastLine()).isEqualTo("tp bob 0");
    }

    @Test
    void restartStopsTheServerOnTheMainThreadAndQueuesOtherwise() throws Exception {
        server.spigot().restart();
        assertThat(lastLine()).isEqualTo("stop");
        bridge.dispatched.clear();

        Thread thread = new Thread(() -> server.spigot().restart());
        thread.start();
        thread.join();
        assertThat(bridge.dispatched).isEmpty();
        assertThat(records)
                .anyMatch(r ->
                        r.getLevel() == Level.WARNING
                                && r.getMessage().contains("queued to the main thread"));

        server.mainQueue().drain();
        assertThat(bridge.dispatched).hasSize(1);
        assertThat(lastLine()).isEqualTo("stop");
    }

    private static Command plugin(String name, List<CommandSender> seen) {
        return new Command(name) {
            @Override
            public boolean execute(CommandSender sender, String label, String[] args) {
                seen.add(sender);
                return true;
            }
        };
    }
}
