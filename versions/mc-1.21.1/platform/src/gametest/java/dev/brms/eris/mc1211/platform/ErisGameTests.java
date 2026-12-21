// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.bridge.ErisGameBridge;
import dev.brms.eris.plugin.LoadedPlugin;
import dev.brms.eris.plugin.PluginState;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * In-game proof that the platform loaded in a real NeoForge server: the Mixin was applied, the
 * brand is still NeoForge's, and {@code /eris version} answers with the real runtime versions.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ErisGameTests {

    private ErisGameTests() {}

    /** The Mixin on MinecraftServer was applied by Mixin (recorded by the config plugin). */
    @GameTest(template = "empty")
    public static void mixinApplied(GameTestHelper helper) {
        if (!MixinAudit.isApplied("MinecraftServerMixin")) {
            helper.fail("MinecraftServerMixin was not applied: " + MixinAudit.describe());
        }
        helper.succeed();
    }

    /**
     * ADR-018 decision 1: the accessor Mixin was applied, and the member it adds is public, static,
     * keeps its name and returns the live server.
     */
    @GameTest(template = "empty")
    public static void serverAccessorAdded(GameTestHelper helper)
            throws ReflectiveOperationException {
        if (!MixinAudit.isApplied("MinecraftServerAccessorMixin")) {
            helper.fail("MinecraftServerAccessorMixin was not applied: " + MixinAudit.describe());
        }
        java.lang.reflect.Method method = MinecraftServer.class.getMethod("getServer");
        int modifiers = method.getModifiers();
        if (!java.lang.reflect.Modifier.isPublic(modifiers)
                || !java.lang.reflect.Modifier.isStatic(modifiers)
                || method.getReturnType() != MinecraftServer.class
                || method.getParameterCount() != 0) {
            helper.fail("MinecraftServer.getServer() has the wrong shape: " + method);
        }
        if (method.invoke(null) != server(helper)) {
            helper.fail("MinecraftServer.getServer() did not return the running server");
        }
        helper.succeed();
    }

    /**
     * ProtocolLib's lookup, {@code FuzzyReflection.fromClass(MinecraftServer).getSingleton()}: of
     * the public no-argument static methods returning {@code MinecraftServer} (and public static
     * fields of that type) exactly one must exist.
     */
    @GameTest(template = "empty")
    public static void serverAccessorIsUnique(GameTestHelper helper) {
        List<String> found = new ArrayList<>();
        for (java.lang.reflect.Method method : MinecraftServer.class.getMethods()) {
            if (java.lang.reflect.Modifier.isStatic(method.getModifiers())
                    && method.getParameterCount() == 0
                    && method.getReturnType() == MinecraftServer.class) {
                found.add(method.toString());
            }
        }
        for (java.lang.reflect.Field field : MinecraftServer.class.getFields()) {
            if (java.lang.reflect.Modifier.isStatic(field.getModifiers())
                    && field.getType() == MinecraftServer.class) {
                found.add(field.toString());
            }
        }
        if (found.size() != 1) {
            helper.fail("Expected exactly one public static MinecraftServer accessor: " + found);
        }
        helper.succeed();
    }

    /** The stop-loop Mixin (bounded unload drain) was applied by Mixin. */
    @GameTest(template = "empty")
    public static void serverStopMixinApplied(GameTestHelper helper) {
        if (!MixinAudit.isApplied("ServerStopMixin")) {
            helper.fail("ServerStopMixin was not applied: " + MixinAudit.describe());
        }
        helper.succeed();
    }

    /**
     * The stop-loop hook is on exactly while plugins run, so a server without plugins keeps the
     * stop path of official NeoForge. (A GameTest cannot drive stopServer; the behaviour is covered
     * by the worlds differential system test.)
     */
    @GameTest(template = "empty")
    public static void stopLoopHookFollowsPlugins(GameTestHelper helper) {
        if (PlatformHooks.STOP_LOOP.active() != PluginService.active()) {
            helper.fail(
                    "STOP_LOOP is "
                            + PlatformHooks.STOP_LOOP.active()
                            + " but plugins active is "
                            + PluginService.active());
        }
        helper.succeed();
    }

    /** With no plugins the brand stays NeoForge's (ARCHITECTURE 8.2) and the Mixin is a no-op. */
    @GameTest(template = "empty")
    public static void brandStaysNeoForge(GameTestHelper helper) {
        String brand = server(helper).getServerModName();
        if (!"neoforge".equals(brand)) {
            helper.fail("Server brand changed to '" + brand + "'");
        }
        helper.succeed();
    }

    /** {@code /eris version} replies with Eris, Minecraft, NeoForge and Java versions. */
    @GameTest(template = "empty")
    public static void versionCommand(GameTestHelper helper) throws CommandSyntaxException {
        MinecraftServer server = server(helper);
        List<String> replies = new ArrayList<>();
        // Permission level 0: the command must work for everybody.
        CommandSourceStack source = capturingSource(helper, replies, 0);
        int result = server.getCommands().getDispatcher().execute("eris version", source);
        if (result != 1 || replies.size() != 1) {
            helper.fail("Unexpected /eris version result " + result + " replies " + replies);
        }
        String reply = replies.get(0);
        String javaVersion = Runtime.version().toString();
        if (!reply.startsWith("Eris ")
                || !reply.contains("Minecraft 1.21.1")
                || !reply.contains("NeoForge 21.1.")
                || !reply.contains("Java " + javaVersion)) {
            helper.fail("Unexpected /eris version reply: " + reply);
        }
        helper.succeed();
    }

    private static CommandSourceStack capturingSource(
            GameTestHelper helper, List<String> replies, int permissionLevel) {
        CommandSource capture =
                new CommandSource() {
                    @Override
                    public void sendSystemMessage(Component message) {
                        replies.add(message.getString());
                    }

                    @Override
                    public boolean acceptsSuccess() {
                        return true;
                    }

                    @Override
                    public boolean acceptsFailure() {
                        return true;
                    }

                    @Override
                    public boolean shouldInformAdmins() {
                        return false;
                    }
                };
        return new CommandSourceStack(
                capture,
                Vec3.ZERO,
                Vec2.ZERO,
                helper.getLevel(),
                permissionLevel,
                "eris-test",
                Component.literal("eris-test"),
                server(helper),
                null);
    }

    private static LoadedPlugin plugin(GameTestHelper helper, String name) {
        return PluginService.plugins().stream()
                .filter(p -> p.name().equals(name))
                .findFirst()
                .orElseGet(() -> {
                    helper.fail("Plugin " + name + " is not known: " + PluginService.plugins());
                    return null;
                });
    }

    /** The hello fixture is enabled and the failing one failed without affecting it. */
    @GameTest(template = "empty")
    public static void fixturePluginsLoaded(GameTestHelper helper) {
        if (!PluginService.active()) {
            helper.fail("The plugin service is not active although plugins/ holds jars");
        }
        if (plugin(helper, "Hello").state() != PluginState.ENABLED) {
            helper.fail("Hello is " + plugin(helper, "Hello").state());
        }
        LoadedPlugin failing = plugin(helper, "Failing");
        if (failing.state() != PluginState.FAILED || !failing.failure().contains("onEnable")) {
            helper.fail("Failing is " + failing.state() + " " + failing.failure());
        }
        helper.succeed();
    }

    /** ADR-007: the plugin layer owns the Paper API; the game layer cannot see it. */
    @GameTest(template = "empty")
    public static void pluginLayerDoesNotLeak(GameTestHelper helper) throws ClassNotFoundException {
        ClassLoader layer = PluginService.layerLoader();
        Class<?> bukkit = Class.forName("org.bukkit.Bukkit", false, layer);
        if (bukkit.getClassLoader() != layer) {
            helper.fail("Bukkit was loaded by " + bukkit.getClassLoader());
        }
        try {
            Class.forName("org.bukkit.Bukkit", false, ErisPlatform.class.getClassLoader());
            helper.fail("org.bukkit.Bukkit is visible from the game layer");
        } catch (ClassNotFoundException expected) {
            // The game layer must not load plugin-layer classes.
        }
        // The Paper binding's own classes are defined by the plugin layer loader, never by the game
        // layer, and the game layer cannot see them either.
        for (String name :
                List.of(
                        "dev.brms.eris.mc1211.paper.ErisServer",
                        "dev.brms.eris.mc1211.paper.PaperPluginHost",
                        "dev.brms.eris.mc1211.paper.ErisScheduler")) {
            Class<?> binding = Class.forName(name, false, layer);
            if (binding.getClassLoader() != layer) {
                helper.fail(name + " was defined by " + binding.getClassLoader());
            }
            try {
                Class.forName(name, false, ErisPlatform.class.getClassLoader());
                helper.fail(name + " is visible from the game layer");
            } catch (ClassNotFoundException expected) {
                // Plugin-layer classes must not be reachable from the game layer.
            }
        }
        try {
            Class.forName("net.minecraft.server.MinecraftServer", false, layer);
            helper.fail("Minecraft is visible from the plugin layer");
        } catch (ClassNotFoundException expected) {
            // Plugins must not see the game.
        }
        helper.succeed();
    }

    /**
     * A plugin command dispatched through the server's Brigadier dispatcher replies to the sender.
     */
    @GameTest(template = "empty")
    public static void pluginCommandReplies(GameTestHelper helper) throws CommandSyntaxException {
        List<String> replies = new ArrayList<>();
        CommandSourceStack source = capturingSource(helper, replies, 0);
        int result = server(helper).getCommands().getDispatcher().execute("hello", source);
        if (result != 1 || !replies.equals(List.of("Hello, eris-test!"))) {
            helper.fail("Unexpected /hello result " + result + " replies " + replies);
        }
        // The namespaced form works too.
        replies.clear();
        server(helper).getCommands().getDispatcher().execute("hello:hello now", source);
        if (!replies.equals(List.of("Hello, eris-test!"))) {
            helper.fail("Unexpected /hello:hello replies " + replies);
        }
        helper.succeed();
    }

    /**
     * {@code /reload} builds a new dispatcher and fires {@code RegisterCommandsEvent} again: the
     * live plugin commands must be registered into it, and a command a mod registered first must be
     * left alone.
     */
    @GameTest(template = "empty")
    public static void pluginCommandsSurviveAReload(GameTestHelper helper)
            throws CommandSyntaxException {
        MinecraftServer server = server(helper);
        CommandDispatcher<CommandSourceStack> fresh = new CommandDispatcher<>();
        fresh.register(Commands.literal("hi").executes(context -> 42));
        // Another mod's command named like a plugin command: it must win.
        fresh.register(Commands.literal("hello:hello").executes(context -> 7));
        NeoForge.EVENT_BUS.post(
                new RegisterCommandsEvent(
                        fresh,
                        Commands.CommandSelection.DEDICATED,
                        CommandBuildContext.simple(
                                server.registryAccess(), server.getWorldData().enabledFeatures())));

        List<String> replies = new ArrayList<>();
        CommandSourceStack source = capturingSource(helper, replies, 0);
        if (fresh.execute("hello", source) != 1 || !replies.equals(List.of("Hello, eris-test!"))) {
            helper.fail("The plugin command is missing after a reload: " + replies);
        }
        if (fresh.execute("hello:hello", source) != 7) {
            helper.fail("A command registered by another mod was replaced");
        }
        helper.succeed();
    }

    /**
     * A command registered from a thread other than the server thread is queued to the server
     * thread: the dispatcher is untouched when the call returns and holds the command one tick
     * later; unregistering from that thread is queued the same way.
     */
    @GameTest(template = "empty")
    public static void commandRegistrationHopsToTheServerThread(GameTestHelper helper)
            throws InterruptedException {
        MinecraftServer server = server(helper);
        ErisGameBridge bridge = new ErisGameBridge(server, System.getLogger("eris-test"));
        CommandDispatcher<CommandSourceStack> dispatcher = server.getCommands().getDispatcher();
        List<Subscription> subscription = new ArrayList<>();
        Thread other =
                new Thread(
                        () ->
                                subscription.add(
                                        bridge.commands()
                                                .register(
                                                        "eristhread",
                                                        List.of(),
                                                        (sender, label, args) -> true)),
                        "eris-test-registrar");
        other.start();
        other.join();
        if (dispatcher.getRoot().getChild("eristhread") != null) {
            bridge.close();
            helper.fail("The dispatcher was changed from a thread other than the server thread");
        }
        helper.runAfterDelay(
                2,
                () -> {
                    try {
                        if (dispatcher.getRoot().getChild("eristhread") == null) {
                            helper.fail("The queued registration never reached the dispatcher");
                        }
                        subscription.get(0).close();
                        helper.succeed();
                    } finally {
                        bridge.close();
                    }
                });
    }

    /** {@code /eris plugins} lists the plugins and their state. */
    @GameTest(template = "empty")
    public static void erisPluginsCommand(GameTestHelper helper) throws CommandSyntaxException {
        List<String> replies = new ArrayList<>();
        server(helper)
                .getCommands()
                .getDispatcher()
                .execute("eris plugins", capturingSource(helper, replies, 0));
        String all = String.join("\n", replies);
        if (!all.contains("Hello 1.0.0 [ENABLED]") || !all.contains("[FAILED]")) {
            helper.fail("Unexpected /eris plugins output: " + all);
        }
        helper.succeed();
    }

    /**
     * A player joining fires the NeoForge login event, which reaches the hello plugin's Bukkit
     * {@code PlayerJoinEvent} handler (an invoker generated in the game layer against a
     * plugin-layer class) and makes it message the player.
     */
    @GameTest(template = "empty")
    @SuppressWarnings("removal") // the only mock server player the game offers
    public static void joinWelcomesThePlayer(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        try {
            Connection connection = player.connection.getConnection();
            EmbeddedChannel channel = (EmbeddedChannel) connection.channel();
            boolean welcomed = false;
            Object packet;
            while ((packet = channel.readOutbound()) != null) {
                if (packet instanceof ClientboundSystemChatPacket chat
                        && chat.content().getString().equals("Welcome, test-mock-player!")) {
                    welcomed = true;
                }
            }
            if (!welcomed) {
                helper.fail("The hello plugin did not welcome the joining player");
            }
        } finally {
            server(helper).getPlayerList().remove(player);
        }
        helper.succeed();
    }

    private static MinecraftServer server(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        return level.getServer();
    }
}
