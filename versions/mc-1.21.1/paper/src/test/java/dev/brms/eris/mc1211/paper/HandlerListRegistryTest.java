// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.brms.eris.plugin.boundary.FailureBoundary;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.lang.reflect.Proxy;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;
import javax.tools.ToolProvider;
import org.bukkit.Bukkit;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.plugin.IllegalPluginAccessException;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.RegisteredListener;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/** ADR-042: the {@code HandlerList} of an event is where its listeners live. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class HandlerListRegistryTest {

    /** A cancellable custom event with its own list. */
    public static class Ping extends Event implements Cancellable {
        private static final HandlerList HANDLERS = new HandlerList();
        private boolean cancelled;

        @Override
        public boolean isCancelled() {
            return cancelled;
        }

        @Override
        public void setCancelled(boolean cancel) {
            cancelled = cancel;
        }

        @Override
        public HandlerList getHandlers() {
            return HANDLERS;
        }

        public static HandlerList getHandlerList() {
            return HANDLERS;
        }
    }

    /** Shares the list of {@link Ping}. */
    public static final class LoudPing extends Ping {}

    public static final class Recorder implements Listener {
        final List<String> seen = new ArrayList<>();

        @EventHandler(priority = EventPriority.HIGH)
        public void high(Ping event) {
            seen.add("high");
        }

        @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
        public void low(Ping event) {
            seen.add("low");
        }

        @EventHandler
        public void loudOnly(LoudPing event) {
            seen.add("loud");
        }
    }

    public static final class Lifter implements Listener {
        final List<String> seen = new ArrayList<>();

        @EventHandler(priority = EventPriority.LOW)
        public void lift(Ping event) {
            seen.add("lift:" + event.isCancelled());
            event.setCancelled(false);
            throw new IllegalStateException("after lifting");
        }

        @EventHandler(priority = EventPriority.MONITOR)
        public void monitor(Ping event) {
            seen.add("monitor:" + event.isCancelled());
        }

        @EventHandler(ignoreCancelled = true)
        public void skipped(Ping event) {
            seen.add("skipped");
        }
    }

    // One binding for the class (Bukkit.setServer runs once per JVM). The tests that disable a
    // plugin each have their own: Items for disablePlugin, Worlds for the failure trip.
    private final FakeBridge bridge = new FakeBridge();
    private PaperBinding binding;
    private Plugin hello;
    private PluginManager manager;

    @BeforeAll
    void start(@TempDir Path tmp) throws IOException {
        Path plugins = tmp.resolve("plugins");
        Files.createDirectories(plugins);
        for (String fixture : List.of("hello", "items", "worlds")) {
            Files.copy(
                    PaperBindingEndToEndTest.fixtureJar(fixture),
                    plugins.resolve(fixture + ".jar"),
                    StandardCopyOption.REPLACE_EXISTING);
        }
        binding =
                new PaperBinding(
                        bridge,
                        getClass().getClassLoader(),
                        plugins,
                        System.getLogger("eris-test"));
        binding.start();
        manager = Bukkit.getPluginManager();
        hello = manager.getPlugin("Hello");
        HandlerList.unregisterAll();
    }

    @AfterEach
    void forgetListeners() {
        HandlerList.unregisterAll();
    }

    @AfterAll
    void stop() {
        binding.close();
    }

    private ErisPluginManager eris() {
        return ((ErisServer) Bukkit.getServer()).erisPluginManager();
    }

    private FailureBoundary boundary() {
        return eris().boundaryOf(hello);
    }

    private static int listeners() {
        return Ping.getHandlerList().getRegisteredListeners().length;
    }

    @Test
    void theListOfTheEventHoldsTheRegistrations() {
        Recorder recorder = new Recorder();
        manager.registerEvents(recorder, hello);

        assertThat(Ping.getHandlerList().getRegisteredListeners())
                .extracting(RegisteredListener::getPriority)
                .containsExactly(EventPriority.LOW, EventPriority.NORMAL, EventPriority.HIGH);
        assertThat(HandlerList.getRegisteredListeners(hello))
                .filteredOn(r -> r.getListener() == recorder)
                .hasSize(3);

        new Ping().callEvent();
        assertThat(recorder.seen).containsExactly("low", "high");
        recorder.seen.clear();
        new LoudPing().callEvent();
        assertThat(recorder.seen).containsExactly("low", "loud", "high");
    }

    @Test
    void unregisterAllByListenerPluginAndEverythingStopsDelivery() {
        for (Consumer<Recorder> removal :
                List.<Consumer<Recorder>>of(
                        recorder -> HandlerList.unregisterAll(hello),
                        recorder -> HandlerList.unregisterAll(),
                        recorder -> HandlerList.unregisterAll((Listener) recorder))) {
            Recorder recorder = new Recorder();
            manager.registerEvents(recorder, hello);
            removal.accept(recorder);
            assertThat(listeners()).isZero();
            new LoudPing().callEvent();
            assertThat(recorder.seen).isEmpty();
        }
        Recorder kept = new Recorder();
        Recorder removed = new Recorder();
        manager.registerEvents(kept, hello);
        manager.registerEvents(removed, hello);
        HandlerList.unregisterAll((Listener) removed);
        new Ping().callEvent();
        assertThat(kept.seen).containsExactly("low", "high");
        assertThat(removed.seen).isEmpty();
        HandlerList.unregisterAll(hello);
        assertThat(HandlerList.getRegisteredListeners(hello)).isEmpty();
    }

    @Test
    void aRegistrationMadeByHandRunsInPriorityOrderThroughTheBoundary() {
        Recorder recorder = new Recorder();
        manager.registerEvents(recorder, hello);
        RegisteredListener byHand =
                new RegisteredListener(
                        new Listener() {},
                        (l, e) -> {
                            recorder.seen.add("hand");
                            throw new IllegalStateException("by hand");
                        },
                        EventPriority.NORMAL,
                        hello,
                        false);
        Ping.getHandlerList().register(byHand);
        long failures = boundary().stats().failures();

        new Ping().callEvent();

        assertThat(recorder.seen).containsExactly("low", "hand", "high");
        assertThat(boundary().stats().failures()).isEqualTo(failures + 1);
        Ping.getHandlerList().unregister(byHand);
        recorder.seen.clear();
        new Ping().callEvent();
        assertThat(recorder.seen).containsExactly("low", "high");
    }

    @Test
    void aListenerOfAPluginErisDoesNotKnowIsIsolated() {
        Plugin stranger =
                (Plugin)
                        Proxy.newProxyInstance(
                                Plugin.class.getClassLoader(),
                                new Class<?>[] {Plugin.class},
                                (proxy, method, args) ->
                                        switch (method.getName()) {
                                            case "isEnabled" -> true;
                                            case "getName" -> "Stranger";
                                            case "equals" -> proxy == args[0];
                                            case "hashCode" -> 1;
                                            default -> null;
                                        });
        Ping.getHandlerList()
                .register(
                        new RegisteredListener(
                                new Listener() {},
                                (l, e) -> {
                                    throw new IllegalStateException("stranger");
                                },
                                EventPriority.NORMAL,
                                stranger,
                                false));
        Recorder recorder = new Recorder();
        manager.registerEvents(recorder, hello);

        new Ping().callEvent();

        assertThat(recorder.seen).containsExactly("low", "high");
    }

    @Test
    void anotherPluginsBrokenRegistrationDoesNotStopACleanup() {
        Plugin broken =
                (Plugin)
                        Proxy.newProxyInstance(
                                Plugin.class.getClassLoader(),
                                new Class<?>[] {Plugin.class},
                                (proxy, method, args) -> {
                                    throw new IllegalStateException("broken plugin");
                                });
        for (Plugin other : Arrays.asList(null, broken)) {
            Recorder recorder = new Recorder();
            manager.registerEvents(recorder, hello);
            RegisteredListener bad =
                    new RegisteredListener(
                            new Listener() {}, (l, e) -> {}, EventPriority.LOWEST, other, false);
            Ping.getHandlerList().register(bad);

            eris().unregisterAll(boundary()); // what the runtime's cleanup calls

            assertThat(Ping.getHandlerList().getRegisteredListeners()).containsExactly(bad);
            Ping.getHandlerList().unregister(bad);
        }
    }

    public static final class Broken extends Event {
        public HandlerList getHandlerList() {
            return null;
        }

        @Override
        public HandlerList getHandlers() {
            return null;
        }
    }

    @Test
    void aNonStaticGetHandlerListIsRefusedAsOnPaper() {
        assertThatThrownBy(() ->
                        manager.registerEvent(
                                Broken.class,
                                new Listener() {},
                                EventPriority.NORMAL,
                                (l, e) -> {},
                                hello))
                .isInstanceOf(IllegalPluginAccessException.class);
    }

    @Test
    void aCancelledEventSkipsOnlyTheIgnoreCancelledListeners() {
        Recorder recorder = new Recorder();
        manager.registerEvents(recorder, hello);
        Ping ping = new Ping();
        ping.setCancelled(true);

        ping.callEvent();

        assertThat(recorder.seen).containsExactly("high");
    }

    @Test
    void callingARegisteredListenerDirectlyWorksAsOnPaper() throws Exception {
        Recorder recorder = new Recorder();
        manager.registerEvents(recorder, hello);
        Ping cancelled = new Ping();
        cancelled.setCancelled(true);

        for (RegisteredListener registered : Ping.getHandlerList().getRegisteredListeners()) {
            registered.callEvent(cancelled);
        }

        assertThat(recorder.seen).containsExactly("high");
    }

    @Test
    void registerEventHandsTheExecutorEveryEventOfTheListAsOnPaper() {
        List<Event> seen = new ArrayList<>();
        manager.registerEvent(
                LoudPing.class,
                new Listener() {},
                EventPriority.NORMAL,
                (l, e) -> seen.add(e),
                hello);

        new Ping().callEvent();
        LoudPing loud = new LoudPing();
        loud.callEvent();

        assertThat(seen).hasSize(2).last().isSameAs(loud);
    }

    @Test
    void aVetoIsReassertedAfterEveryHandlerEvenOneThatThrows() {
        Lifter lifter = new Lifter();
        manager.registerEvents(lifter, hello);
        Ping ping = new Ping();

        eris().dispatch(ping, true);

        assertThat(lifter.seen).containsExactly("lift:true", "monitor:true");
        assertThat(ping.isCancelled()).isTrue();
    }

    @Test
    void cancelAwarenessFollowsTheRegistrations() {
        assertThat(eris().hasCancelAwareListeners(Ping.class)).isFalse();
        Listener ignoring = new Listener() {};
        manager.registerEvent(
                Ping.class, ignoring, EventPriority.NORMAL, (l, e) -> {}, hello, true);
        assertThat(eris().hasListeners(Ping.class)).isTrue();
        assertThat(eris().hasCancelAwareListeners(Ping.class)).isFalse();
        Listener aware = new Listener() {};
        manager.registerEvent(Ping.class, aware, EventPriority.NORMAL, (l, e) -> {}, hello);
        assertThat(eris().hasCancelAwareListeners(Ping.class)).isTrue();
        HandlerList.unregisterAll(aware);
        assertThat(eris().hasCancelAwareListeners(Ping.class)).isFalse();
    }

    @Test
    void disablingAPluginRemovesItsListenersAndSkipsOnesAddedLater() {
        Plugin items = manager.getPlugin("Items");
        Recorder recorder = new Recorder();
        manager.registerEvents(recorder, items);

        manager.disablePlugin(items);

        assertThat(listeners()).isZero();
        Ping.getHandlerList()
                .register(
                        new RegisteredListener(
                                new Listener() {},
                                (l, e) -> recorder.seen.add("late"),
                                EventPriority.NORMAL,
                                items,
                                false));
        new Ping().callEvent();
        assertThat(recorder.seen).isEmpty();
    }

    @Test
    void aPluginDisabledByItsFailuresLosesItsListeners() {
        Plugin worlds = manager.getPlugin("Worlds");
        manager.registerEvent(
                Ping.class,
                new Listener() {},
                EventPriority.NORMAL,
                (l, e) -> {
                    throw new IllegalStateException("always");
                },
                worlds);

        for (int i = 0; i < FailureBoundary.DEFAULT_THRESHOLD; i++) {
            new Ping().callEvent();
        }

        assertThat(worlds.isEnabled()).isFalse();
        assertThat(listeners()).isZero();
    }

    @Test
    void theListenersOfACleanedUpPluginReleaseTheirClassLoader(@TempDir Path tmp) throws Exception {
        WeakReference<ClassLoader> loader = registerAndCleanUpThrowaway(tmp);

        for (int i = 0; i < 100 && loader.get() != null; i++) {
            System.gc();
            Thread.sleep(20);
        }

        assertThat(loader.get()).isNull();
    }

    // Its own frame, so that no local keeps the loader alive.
    private WeakReference<ClassLoader> registerAndCleanUpThrowaway(Path tmp) throws Exception {
        Path source = tmp.resolve("Throwaway.java");
        Files.writeString(
                source,
                """
                import org.bukkit.event.*;

                public class Throwaway implements Listener {
                    public static class Own extends Event {
                        private static final HandlerList HANDLERS = new HandlerList();
                        public HandlerList getHandlers() { return HANDLERS; }
                        public static HandlerList getHandlerList() { return HANDLERS; }
                    }

                    @EventHandler
                    public void on(Own event) {}

                    public static Event event() { return new Own(); }
                }
                """);
        Path classes = tmp.resolve("classes");
        String classpath =
                Path.of(Event.class.getProtectionDomain().getCodeSource().getLocation().toURI())
                        .toString();
        int status =
                ToolProvider.getSystemJavaCompiler()
                        .run(
                                null,
                                null,
                                null,
                                "-proc:none",
                                "-cp",
                                classpath,
                                "-d",
                                classes.toString(),
                                source.toString());
        assertThat(status).isZero();
        try (URLClassLoader loader =
                new URLClassLoader(
                        new URL[] {classes.toUri().toURL()}, getClass().getClassLoader())) {
            Class<?> type = loader.loadClass("Throwaway");
            manager.registerEvents((Listener) type.getConstructor().newInstance(), hello);
            Event event = (Event) type.getMethod("event").invoke(null);
            event.callEvent();
            assertThat(event.getHandlers().getRegisteredListeners()).hasSize(1);
            eris().unregisterAll(boundary()); // what the runtime's cleanup calls
            assertThat(event.getHandlers().getRegisteredListeners()).isEmpty();
            return new WeakReference<>(loader);
        }
    }
}
