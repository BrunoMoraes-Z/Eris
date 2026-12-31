// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import static dev.brms.eris.mc1211.platform.ConfigTestConnections.embedded;
import static dev.brms.eris.mc1211.platform.ConfigTestConnections.offThread;
import static dev.brms.eris.mc1211.platform.ConfigTestConnections.require;
import static dev.brms.eris.mc1211.platform.ConfigTestConnections.requireEquals;

import dev.brms.eris.bridge.ConfigurationOrderPort;
import dev.brms.eris.mc1211.platform.ConfigTestConnections.Embedded;
import dev.brms.eris.plugin.PluginBinding;
import dev.brms.eris.plugin.descriptor.LoadStage;
import io.netty.buffer.Unpooled;
import io.netty.channel.WriteBufferWaterMark;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.protocol.common.ClientboundPingPacket;
import net.minecraft.network.protocol.configuration.ConfigurationProtocols;
import net.minecraft.server.network.ServerConfigurationPacketListenerImpl;
import net.minecraft.server.network.config.ServerResourcePackConfigurationTask;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.event.RegisterConfigurationTasksEvent;

/**
 * ADR-018 Amendment E.3 and E.5: when the configuration send queue and the guard are armed, and
 * what the guard does not count. The GameTest server itself grants {@code NmsGranted} (and the
 * fixture {@code NmsUngranted} is denied), so its own arming is observed here.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ConfigArmingGameTests {

    private ConfigArmingGameTests() {}

    /** What the platform had before a test changed it. */
    private record Saved(
            Supplier<List<String>> plugins, ConfigurationOrderPort port, boolean armed) {
        static Saved take() {
            return new Saved(
                    NegotiationGuard.expected(),
                    ConfigPongHold.published(),
                    NegotiationGuardState.grantedPluginEnabled());
        }

        void restore() {
            NegotiationGuard.expect(plugins);
            ConfigPongHold.publish(port);
            NegotiationGuardState.set(armed);
        }
    }

    /** E.3 items 1 and 2: the server's own granted plugin armed it after the enable stages. */
    @GameTest(template = "empty", batch = "eris_config_arming_real")
    public static void anEnabledGrantedPluginArmedTheServer(GameTestHelper helper) {
        require(helper, NegotiationGuardState.grantedPluginEnabled(), "the server is not armed");
        require(helper, ConfigPongHold.published() != null, "no pong port");
        requireEquals(
                helper,
                NegotiationGuard.expected().get(),
                List.of("NmsGranted"),
                "the plugins it is armed for");
        helper.succeed();
    }

    /** E.3 item 1: a grant for a missing plugin or for one that failed to enable arms nothing. */
    @GameTest(template = "empty", batch = "eris_config_arming_real")
    public static void onlyAnEnabledGrantedPluginCounts(GameTestHelper helper) {
        require(
                helper,
                PluginService.plugins().stream().anyMatch(p -> p.name().equals("Failing")),
                "the failing fixture is not installed");
        for (String granted : List.of("NoSuchPlugin", "Failing")) {
            requireEquals(
                    helper,
                    NegotiationGuard.enabledGranted(PluginService.plugins(), granted::equals),
                    List.of(),
                    "enabled for a grant of " + granted);
        }
        requireEquals(
                helper,
                NegotiationGuard.enabledGranted(PluginService.plugins(), "Hello"::equals),
                List.of("Hello"),
                "an enabled plugin");
        helper.succeed();
    }

    /**
     * E.3 items 2, 3 and 5: a plugin enabled while the server runs arms within a second through the
     * real tick listener, and the flag then stays on when the plugin is disabled.
     */
    @GameTest(template = "empty", batch = "eris_config_arming_runtime", timeoutTicks = 200)
    public static void aPluginEnabledAtRunTimeArmsWithinASecond(GameTestHelper helper) {
        Saved saved = Saved.take();
        AtomicReference<List<String>> enabled = new AtomicReference<>(List.of());
        NegotiationGuard.disarm();
        NegotiationGuard.expect(enabled::get);
        helper.runAfterDelay(
                25,
                () -> {
                    boolean early = NegotiationGuardState.grantedPluginEnabled();
                    enabled.set(List.of("Late"));
                    helper.runAfterDelay(
                            21,
                            () -> {
                                boolean on = NegotiationGuardState.grantedPluginEnabled();
                                enabled.set(List.of());
                                helper.runAfterDelay(
                                        25,
                                        () -> {
                                            boolean still =
                                                    NegotiationGuardState.grantedPluginEnabled();
                                            saved.restore();
                                            require(helper, !early, "armed with nothing enabled");
                                            require(helper, on, "not armed within a second");
                                            require(helper, still, "turned off during the run");
                                            helper.succeed();
                                        });
                            });
                });
    }

    /** E.3 item 4: turning off clears the flag, the pong port and the plugin list. */
    @GameTest(template = "empty", batch = "eris_config_arming_runtime")
    public static void disarmingClearsTheFlagAndThePongPort(GameTestHelper helper) {
        Saved saved = Saved.take();
        boolean flag;
        ConfigurationOrderPort port;
        Supplier<List<String>> plugins;
        try {
            ConfigPongHold.publish(Runnable::run);
            NegotiationGuardState.set(true);
            NegotiationGuard.disarm();
            flag = NegotiationGuardState.grantedPluginEnabled();
            port = ConfigPongHold.published();
            plugins = NegotiationGuard.expected();
        } finally {
            saved.restore();
        }
        require(helper, !flag, "still armed");
        require(helper, port == null, "the pong port stayed");
        require(helper, plugins == null, "the plugin list stayed");
        helper.succeed();
    }

    /**
     * E.3 item 4: {@code ServerStoppedEvent} disarms too, because a crash skips {@code
     * ServerStoppingEvent}. The handler's body is called directly, without the running plugin
     * service: it would close the shared bridge's asynchronous reads and chunk loads for good, and
     * every later test would see a stopping server. The GameTest server is not a dedicated server,
     * so it does nothing else here.
     */
    @GameTest(template = "empty", batch = "eris_config_arming_runtime")
    public static void aStoppedServerDisarms(GameTestHelper helper) {
        require(
                helper,
                !(helper.getLevel().getServer()
                        instanceof net.minecraft.server.dedicated.DedicatedServer),
                "the handler would go on to the exit watchdog");
        Saved saved = Saved.take();
        boolean stopLoop = PlatformHooks.STOP_LOOP.active();
        boolean domestication = PlatformHooks.DOMESTICATION.active();
        boolean craftRemainder = PlatformHooks.CRAFT_REMAINDER.active();
        boolean flag;
        ConfigurationOrderPort port;
        try {
            ConfigPongHold.publish(Runnable::run);
            NegotiationGuardState.set(true);
            PluginService.stopped(
                    new net.neoforged.neoforge.event.server.ServerStoppedEvent(
                            helper.getLevel().getServer()),
                    null);
            flag = NegotiationGuardState.grantedPluginEnabled();
            port = ConfigPongHold.published();
        } finally {
            saved.restore();
            PlatformHooks.STOP_LOOP.setActive(stopLoop);
            PlatformHooks.DOMESTICATION.setActive(domestication);
            PlatformHooks.CRAFT_REMAINDER.setActive(craftRemainder);
        }
        require(helper, !flag, "still armed");
        require(helper, port == null, "the pong port stayed");
        helper.succeed();
    }

    /** E.8 test 5: a start that fails after it armed leaves the flag off and no port. */
    @GameTest(template = "empty", batch = "eris_config_arming_runtime")
    public static void aThrowingStartDisarms(GameTestHelper helper) {
        Saved saved = Saved.take();
        boolean flag;
        ConfigurationOrderPort port;
        Supplier<List<String>> plugins;
        try {
            PluginService.startOrDisarm(() -> {
                ConfigPongHold.publish(Runnable::run);
                NegotiationGuard.expect(() -> List.of("Half"));
                NegotiationGuard.recompute();
                throw new IllegalStateException("expected by the test");
            });
            flag = NegotiationGuardState.grantedPluginEnabled();
            port = ConfigPongHold.published();
            plugins = NegotiationGuard.expected();
        } finally {
            saved.restore();
        }
        require(helper, !flag, "still armed");
        require(helper, port == null, "the pong port stayed");
        require(helper, plugins == null, "the plugin list stayed");
        helper.succeed();
    }

    /** E.3 item 2: armed by the end of the STARTUP stage, without waiting for a tick. */
    @GameTest(template = "empty", batch = "eris_config_arming_runtime")
    public static void theStartupStageArmsAtOnce(GameTestHelper helper) {
        Saved saved = Saved.take();
        List<String> enabled = new ArrayList<>();
        boolean flag;
        try {
            NegotiationGuard.disarm();
            NegotiationGuard.expect(() -> enabled);
            PluginService.enableAndArm(
                    binding(stage -> enabled.add(stage.name())), LoadStage.STARTUP);
            flag = NegotiationGuardState.grantedPluginEnabled();
        } finally {
            saved.restore();
        }
        require(helper, flag, "not armed after the stage");
        helper.succeed();
    }

    /**
     * E.3 item 2: {@code ServerStartingEvent} runs the POSTWORLD stage and arms also when it fails
     * part-way. The running service is put aside for one with a binding of the test.
     */
    @GameTest(template = "empty", batch = "eris_config_arming_runtime")
    public static void thePostworldStageArmsEvenWhenItFails(GameTestHelper helper)
            throws ReflectiveOperationException {
        Field running = PluginService.class.getDeclaredField("running");
        running.setAccessible(true);
        Object service = running.get(null);
        Saved saved = Saved.take();
        List<String> enabled = new ArrayList<>();
        boolean flag;
        try {
            var constructor = PluginService.class.getDeclaredConstructors()[0];
            constructor.setAccessible(true);
            PluginBinding failing =
                    binding(stage -> {
                        enabled.add(stage.name());
                        throw new IllegalStateException("expected by the test");
                    });
            running.set(null, constructor.newInstance(null, null, failing, null));
            NegotiationGuard.disarm();
            NegotiationGuard.expect(() -> enabled);
            PluginService.onStarting(
                    new net.neoforged.neoforge.event.server.ServerStartingEvent(
                            helper.getLevel().getServer()));
            flag = NegotiationGuardState.grantedPluginEnabled();
        } finally {
            running.set(null, service);
            saved.restore();
        }
        requireEquals(helper, enabled, List.of("POSTWORLD"), "the stage");
        require(helper, flag, "not armed after the failed stage");
        helper.succeed();
    }

    /** A binding that does nothing but enable, as the test says. */
    private static PluginBinding binding(Consumer<LoadStage> enable) {
        return (PluginBinding)
                Proxy.newProxyInstance(
                        PluginBinding.class.getClassLoader(),
                        new Class<?>[] {PluginBinding.class},
                        (proxy, method, arguments) -> {
                            if (method.getName().equals("enable")) {
                                enable.accept((LoadStage) arguments[0]);
                                return null;
                            }
                            return method.getName().equals("plugins") ? List.of() : null;
                        });
    }

    /**
     * E.3 item 6: a listener that has a queue keeps using it, for sends and for the kick, whatever
     * the flag says, so a direct send cannot overtake what is queued.
     */
    @GameTest(template = "empty", batch = "eris_config_arming_runtime")
    public static void aQueueIsKeptWhenTheFlagTurnsOff(GameTestHelper helper) {
        Embedded setup = embedded(helper);
        TestArming.arm();
        try {
            offThread(helper, () -> setup.listener().send(new ClientboundPingPacket(1)));
        } finally {
            TestArming.disarm();
        }
        boolean before = NegotiationGuardState.grantedPluginEnabled();
        NegotiationGuardState.set(false);
        try {
            offThread(
                    helper,
                    () -> {
                        setup.listener().send(new ClientboundPingPacket(2));
                        setup.listener()
                                .disconnect(net.minecraft.network.chat.Component.literal("off"));
                    });
        } finally {
            NegotiationGuardState.set(before);
        }
        requireEquals(helper, setup.written(), List.of(), "something went direct");
        helper.runAfterDelay(
                4,
                () -> {
                    requireEquals(
                            helper,
                            setup.written(),
                            List.of("ping 1", "ping 2", "disconnect off"),
                            "the wire");
                    helper.succeed();
                });
    }

    /** E.5: the resource-pack step and an unwritable channel do not count, and the WARN text. */
    @GameTest(template = "empty", batch = "eris_config_arming_runtime")
    public static void theGuardDoesNotCountAClientThatIsBusy(GameTestHelper helper)
            throws ReflectiveOperationException {
        Embedded setup = embedded(helper);
        setup.connection()
                .setupInboundProtocol(ConfigurationProtocols.SERVERBOUND, setup.listener());
        Saved saved = Saved.take();
        List<String> warnings = new ArrayList<>();
        Supplier<List<String>> granted = () -> List.of("NmsGranted");
        long second = 1_000_000_000L;
        long start = System.nanoTime();
        try {
            // Connections other tests left open would be reported too: which ran before this one
            // depends on the batch order.
            NegotiationGuard.disarm();
            NegotiationGuard.expect(granted);
            NegotiationGuard.onRegisterConfigurationTasks(
                    new RegisterConfigurationTasksEvent(setup.listener()));
            task(setup.listener(), new ServerResourcePackConfigurationTask(null));
            NegotiationGuard.report(start + 40 * second, granted, warnings::add);
            require(helper, warnings.isEmpty(), "warned at the resource pack: " + warnings);

            task(setup.listener(), null);
            setup.channel().config().setWriteBufferWaterMark(new WriteBufferWaterMark(1, 2));
            setup.channel().write(Unpooled.wrappedBuffer(new byte[64]));
            require(helper, !setup.channel().isWritable(), "the channel is still writable");
            NegotiationGuard.report(start + 80 * second, granted, warnings::add);
            require(helper, warnings.isEmpty(), "warned while sending: " + warnings);
            setup.channel().flush();

            NegotiationGuard.report(start + 100 * second, granted, warnings::add);
            require(helper, warnings.isEmpty(), "the clock did not restart: " + warnings);
            NegotiationGuard.report(start + 111 * second, granted, warnings::add);
        } finally {
            // Forgets the test's connection too.
            NegotiationGuard.disarm();
            saved.restore();
        }
        require(helper, warnings.size() == 1, "warnings " + warnings);
        require(
                helper,
                warnings.get(0).contains("One possible cause, not the only one")
                        && warnings.get(0).contains("[NmsGranted]"),
                warnings.get(0));
        helper.succeed();
    }

    private static void task(ServerConfigurationPacketListenerImpl listener, Object task)
            throws ReflectiveOperationException {
        Field field = ServerConfigurationPacketListenerImpl.class.getDeclaredField("currentTask");
        field.setAccessible(true);
        field.set(listener, task);
    }

    /** ARCHITECTURE 8.3: the accessor applied. */
    @GameTest(template = "empty", batch = "eris_config_arming_runtime")
    public static void configCurrentTaskAccessIsApplied(GameTestHelper helper) {
        embedded(helper);
        require(
                helper,
                MixinAudit.isApplied("ConfigCurrentTaskAccess"),
                "ConfigCurrentTaskAccess was not applied");
        helper.succeed();
    }
}
