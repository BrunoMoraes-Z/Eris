// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import static dev.brms.eris.mc1211.platform.ConfigTestConnections.embedded;
import static dev.brms.eris.mc1211.platform.ConfigTestConnections.offThread;
import static dev.brms.eris.mc1211.platform.ConfigTestConnections.require;
import static dev.brms.eris.mc1211.platform.ConfigTestConnections.requireEquals;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.brms.eris.mc1211.platform.ConfigTestConnections.Embedded;
import dev.brms.eris.mc1211.platform.ConfigTestConnections.Wired;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.DisconnectionDetails;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ClientboundDisconnectPacket;
import net.minecraft.network.protocol.common.ClientboundPingPacket;
import net.minecraft.server.network.ConfigurationTask;
import net.minecraft.server.network.ServerConfigurationPacketListenerImpl;
import net.minecraft.server.network.config.JoinWorldTask;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * ADR-018 Amendment E.12: a kick that another mod cancels. The cancelling injection is stood in for
 * by an {@code original} that does not close the connection.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ConfigCancelledKickGameTests {

    private static final String BATCH = "eris_config_cancel";

    private ConfigCancelledKickGameTests() {}

    private static DisconnectionDetails reason(String text) {
        return new DisconnectionDetails(Component.literal(text));
    }

    private static Operation<Void> cancels(Runnable meanwhile) {
        return args -> {
            meanwhile.run();
            return null;
        };
    }

    /** A task that only counts how often it was started. */
    private static final class Recording implements ConfigurationTask {
        private static final ConfigurationTask.Type TYPE =
                new ConfigurationTask.Type("eris:recording");
        final AtomicInteger started = new AtomicInteger();

        @Override
        public void start(Consumer<Packet<?>> sender) {
            started.incrementAndGet();
        }

        @Override
        public ConfigurationTask.Type type() {
            return TYPE;
        }
    }

    @SuppressWarnings("unchecked")
    private static Recording queueTask(ServerConfigurationPacketListenerImpl listener) {
        try {
            Field field =
                    ServerConfigurationPacketListenerImpl.class.getDeclaredField(
                            "configurationTasks");
            field.setAccessible(true);
            Recording task = new Recording();
            ((Queue<ConfigurationTask>) field.get(listener)).add(task);
            return task;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** A listener with a send queue: one deferred ping. */
    private static Embedded queued(GameTestHelper helper) {
        Embedded setup = embedded(helper);
        offThread(helper, () -> setup.listener().send(new ClientboundPingPacket(1)));
        return setup;
    }

    private static void later(GameTestHelper helper, Runnable body) {
        helper.runAfterDelay(
                4,
                () -> {
                    try {
                        body.run();
                        helper.succeed();
                    } finally {
                        TestArming.disarm();
                    }
                });
    }

    /** E.12 test 1: the cancelling mod finishes the task itself; the next one starts, once. */
    @GameTest(template = "empty", batch = BATCH)
    public static void theTaskAfterTheOneFinishedDuringACancelledKickStarts(GameTestHelper helper) {
        TestArming.arm();
        Embedded setup = queued(helper);
        setup.listener().returnToWorld(); // the join task is current
        Recording next = queueTask(setup.listener());
        offThread(
                helper,
                () ->
                        setup.queue()
                                .disconnect(
                                        reason("vanilla"),
                                        cancels(() ->
                                                setup.listener()
                                                        .finishCurrentTask(JoinWorldTask.TYPE))));
        later(
                helper,
                () -> {
                    require(helper, next.started.get() == 0, "not started on the event loop");
                    setup.channel().runPendingTasks();
                    setup.channel().runPendingTasks();
                    require(helper, next.started.get() == 1, "started " + next.started);
                });
    }

    /** E.12 test 2: a start skipped while the kick waited runs once after the cancel. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aTaskSkippedWhileACancelledKickWaitedStarts(GameTestHelper helper) {
        TestArming.arm();
        Embedded setup = queued(helper);
        offThread(helper, () -> setup.queue().disconnect(reason("no"), cancels(() -> {})));
        setup.listener().returnToWorld();
        later(
                helper,
                () -> {
                    setup.channel().runPendingTasks();
                    requireEquals(
                            helper,
                            setup.written(),
                            List.of("ping 1", "ClientboundFinishConfigurationPacket"),
                            "the wire");
                });
    }

    /** E.12 test 2, the control: with no skipped start a cancelled kick starts nothing. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aCancelledKickWithNoSkippedStartStartsNothing(GameTestHelper helper) {
        TestArming.arm();
        Embedded setup = queued(helper);
        Recording task = queueTask(setup.listener());
        offThread(helper, () -> setup.queue().disconnect(reason("no"), cancels(() -> {})));
        later(
                helper,
                () -> {
                    setup.channel().runPendingTasks();
                    require(helper, task.started.get() == 0, "started " + task.started);
                });
    }

    /**
     * E.12 item 1, "if no task is current": another start ran between the cancel and the resume.
     * The resume then does nothing instead of failing on the running task.
     */
    @GameTest(template = "empty", batch = BATCH)
    public static void theResumeLeavesARunningTaskAlone(GameTestHelper helper) {
        TestArming.arm();
        Embedded setup = queued(helper);
        offThread(helper, () -> setup.queue().disconnect(reason("no"), cancels(() -> {})));
        setup.listener().returnToWorld(); // skipped
        later(
                helper,
                () -> {
                    setup.listener().returnToWorld(); // starts the task before the resume runs
                    setup.channel().runPendingTasks();
                    require(helper, setup.connection().isConnected(), "the connection was closed");
                    requireEquals(
                            helper,
                            setup.written(),
                            List.of("ping 1", "ClientboundFinishConfigurationPacket"),
                            "the wire");
                });
    }

    /** E.12 test 3: the second kick is carried out: no task starts, its reason arrives. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aSecondKickThatIsCarriedOutStartsNothing(GameTestHelper helper) {
        TestArming.arm();
        Embedded setup = queued(helper);
        DisconnectionDetails second = reason("second");
        offThread(
                helper,
                () -> {
                    setup.queue().disconnect(reason("first"), cancels(() -> {}));
                    setup.queue()
                            .disconnect(
                                    second,
                                    args -> {
                                        setup.connection()
                                                .send(
                                                        new ClientboundDisconnectPacket(
                                                                second.reason()),
                                                        PacketSendListener.thenRun(() ->
                                                                setup.connection()
                                                                        .disconnect(second)));
                                        setup.connection().setReadOnly();
                                        return null;
                                    });
                });
        setup.listener().returnToWorld();
        later(
                helper,
                () -> {
                    setup.channel().runPendingTasks();
                    requireEquals(
                            helper,
                            setup.written(),
                            List.of("ping 1", "disconnect second"),
                            "the wire");
                });
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * E.12 test 4: a cancelled kick's stall check does not bypass a later kick early; that kick has
     * its own five seconds and its own reason.
     */
    @GameTest(template = "empty", batch = "eris_config_cancel_stall", timeoutTicks = 400)
    public static void aLaterKickHasItsOwnStallCheck(GameTestHelper helper) {
        TestArming.arm();
        Wired wired = new Wired(helper);
        try {
            offThread(helper, () -> wired.listener.send(new ClientboundPingPacket(1)));
            offThread(helper, () -> wired.queue().disconnect(reason("one"), cancels(() -> {})));
            wired.listener.send(new ClientboundPingPacket(2)); // drains: kick one is cancelled
            sleep(4_000);
            offThread(helper, () -> wired.queue().disconnect(reason("two"), cancels(() -> {})));
            // The server thread is this one and stays busy.
            sleep(2_000);
            require(helper, wired.closed.getCount() == 1, "closed on the first kick's clock");
            require(helper, Wired.await(wired.closed, 5), "not closed within 7 s of kick two");
            requireEquals(
                    helper,
                    new ArrayList<>(wired.received),
                    List.of("ping 1", "ping 2", "disconnect two"),
                    "received");
        } finally {
            wired.close();
            TestArming.disarm();
        }
        helper.succeed();
    }

    /**
     * E.12 test 5: the first kick's {@code original} never returns in time; a second kick queued
     * after the first check already ran still has a time limit.
     */
    @GameTest(template = "empty", batch = "eris_config_cancel_stall2", timeoutTicks = 400)
    public static void aKickQueuedAfterTheFirstCheckStillHasOne(GameTestHelper helper) {
        TestArming.arm();
        Wired wired = new Wired(helper);
        boolean[] closed = {false};
        try {
            offThread(helper, () -> wired.listener.send(new ClientboundPingPacket(1)));
            offThread(
                    helper,
                    () ->
                            wired.queue()
                                    .disconnect(
                                            reason("one"),
                                            cancels(() -> {
                                                sleep(5_500);
                                                offThread(
                                                        helper,
                                                        () ->
                                                                wired.queue()
                                                                        .disconnect(
                                                                                reason("two"),
                                                                                cancels(() -> {})));
                                                closed[0] = Wired.await(wired.closed, 7);
                                            })));
            wired.listener.send(new ClientboundPingPacket(2));
            require(helper, closed[0], "not closed while the server thread was blocked");
            require(
                    helper,
                    wired.received.contains("disconnect two")
                            && !wired.received.contains("disconnect one"),
                    "received " + wired.received);
        } finally {
            wired.close();
            TestArming.disarm();
        }
        helper.succeed();
    }

    /** E.12 item 2: two waiting kicks and a stalled server: one bypass, with the first reason. */
    @GameTest(template = "empty", batch = "eris_config_cancel_stall3", timeoutTicks = 400)
    public static void aQueueIsBypassedOnce(GameTestHelper helper) {
        TestArming.arm();
        Wired wired = new Wired(helper);
        List<String> warnings = new java.util.concurrent.CopyOnWriteArrayList<>();
        var appender = ConfigDisconnectGameTests.capture("did not disconnect", warnings);
        try {
            offThread(
                    helper,
                    () -> {
                        wired.listener.send(new ClientboundPingPacket(1));
                        wired.queue().disconnect(reason("one"), cancels(() -> {}));
                        wired.queue().disconnect(reason("two"), cancels(() -> {}));
                    });
            require(helper, Wired.await(wired.closed, 7), "not closed");
            sleep(1_000); // the second check has had its turn
            requireEquals(
                    helper,
                    new ArrayList<>(wired.received),
                    List.of("ping 1", "disconnect one"),
                    "received");
            require(helper, warnings.size() == 1, "bypasses " + warnings);
        } finally {
            ConfigDisconnectGameTests.release(appender);
            wired.close();
            TestArming.disarm();
        }
        helper.succeed();
    }
}
