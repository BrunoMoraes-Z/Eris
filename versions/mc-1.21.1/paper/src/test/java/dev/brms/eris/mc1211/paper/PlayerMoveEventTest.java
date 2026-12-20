// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.brms.eris.bridge.EntityTeleport;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.PlayerMove;
import dev.brms.eris.bridge.TeleportReason;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/**
 * ADR-030 track 3: the {@code PlayerMove} hook against a fake bridge, and the teleport causes that
 * reach {@code PlayerTeleportEvent}. Event semantics come from the real Paper API classes (checked
 * with {@code javap} against build 133).
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PlayerMoveEventTest {

    private static final LocationRecord FROM =
            new LocationRecord("minecraft:overworld", 10, 64, 10, 90f, 0f);
    private static final LocationRecord TO =
            new LocationRecord("minecraft:overworld", 11, 64, 10, 100f, 5f);

    private final FakeBridge bridge = new FakeBridge();
    private PaperBinding binding;
    private Plugin plugin;
    private final List<Event> seen = new ArrayList<>();
    private final Listener listener = new Listener() {};

    @BeforeAll
    void start(@TempDir Path tmp) throws IOException {
        Path plugins = tmp.resolve("plugins");
        Files.createDirectories(plugins);
        Files.copy(
                PaperBindingEndToEndTest.fixtureJar("hello"),
                plugins.resolve("hello.jar"),
                StandardCopyOption.REPLACE_EXISTING);
        binding =
                new PaperBinding(
                        bridge,
                        getClass().getClassLoader(),
                        plugins,
                        System.getLogger("eris-test"));
        binding.start();
        plugin = Bukkit.getPluginManager().getPlugin("Hello");
        // Handlers cannot be unregistered one by one, so each priority gets one fixed handler that
        // delegates to the body a test installs.
        for (EventPriority priority :
                List.of(EventPriority.LOW, EventPriority.NORMAL, EventPriority.HIGH)) {
            register(PlayerMoveEvent.class, priority, false);
        }
        register(PlayerMoveEvent.class, EventPriority.HIGH, true);
        register(PlayerTeleportEvent.class, EventPriority.NORMAL, false);
    }

    private void register(
            Class<? extends Event> type, EventPriority priority, boolean ignoreCancelled) {
        Bukkit.getPluginManager()
                .registerEvent(
                        type,
                        listener,
                        priority,
                        (l, event) -> {
                            seen.add(event);
                            Consumer<Event> body =
                                    bodies.get(new Key(type, priority, ignoreCancelled));
                            if (body != null) {
                                body.accept(event);
                            }
                        },
                        plugin,
                        ignoreCancelled);
    }

    private record Key(
            Class<? extends Event> type, EventPriority priority, boolean ignoreCancelled) {}

    private final Map<Key, Consumer<Event>> bodies = new HashMap<>();

    @BeforeEach
    void reset() {
        seen.clear();
        bodies.clear();
    }

    @AfterAll
    void stop() {
        binding.close();
    }

    private void listen(
            Class<? extends Event> type,
            EventPriority priority,
            boolean ignoreCancelled,
            Consumer<Event> body) {
        bodies.put(new Key(type, priority, ignoreCancelled), body);
    }

    @Test
    void roundTripCarriesFromToAndPlayer() {
        listen(PlayerMoveEvent.class, EventPriority.NORMAL, false, e -> {});
        FakeBridge.FakePlayer fake = bridge.connect("Bob");
        PlayerMove move = new PlayerMove(fake, FROM, TO);

        bridge.move.fire(move);

        PlayerMoveEvent event = (PlayerMoveEvent) seen.get(0);
        assertThat(event.getPlayer()).isSameAs(Bukkit.getPlayer(fake.uuid()));
        assertThat(event.getFrom().getX()).isEqualTo(10);
        assertThat(event.getFrom().getYaw()).isEqualTo(90f);
        assertThat(event.getTo().getX()).isEqualTo(11);
        assertThat(event.getTo().getPitch()).isEqualTo(5f);
        assertThat(event.getTo().getWorld().getName()).isEqualTo("world");
        assertThat(event.hasChangedPosition()).isTrue();
        assertThat(event.hasChangedBlock()).isTrue();
        assertThat(event.hasChangedOrientation()).isTrue();
        assertThat(move.cancelled()).isFalse();
        assertThat(move.to()).isEqualTo(TO);
    }

    @Test
    void anUntouchedEventLeavesThePayloadAlone() {
        listen(PlayerMoveEvent.class, EventPriority.NORMAL, false, e -> {});
        PlayerMove move = new PlayerMove(bridge.connect("Bob"), FROM, TO);
        bridge.move.fire(move);
        assertThat(move.cancelled()).isFalse();
        assertThat(move.to()).isSameAs(TO);
    }

    @Test
    void aCancelIsWrittenBack() {
        listen(
                PlayerMoveEvent.class,
                EventPriority.NORMAL,
                false,
                e -> ((PlayerMoveEvent) e).setCancelled(true));
        PlayerMove move = new PlayerMove(bridge.connect("Bob"), FROM, TO);
        bridge.move.fire(move);
        assertThat(move.cancelled()).isTrue();
        assertThat(move.to()).isEqualTo(TO);
    }

    @Test
    void aCancelThatIsUndoneByALaterHandlerLeavesTheMove() {
        listen(
                PlayerMoveEvent.class,
                EventPriority.LOW,
                false,
                e -> ((PlayerMoveEvent) e).setCancelled(true));
        listen(
                PlayerMoveEvent.class,
                EventPriority.HIGH,
                false,
                e -> ((PlayerMoveEvent) e).setCancelled(false));
        PlayerMove move = new PlayerMove(bridge.connect("Bob"), FROM, TO);
        bridge.move.fire(move);
        assertThat(move.cancelled()).isFalse();
    }

    @Test
    void ignoreCancelledSkipsALaterHandlerAfterACancel() {
        listen(
                PlayerMoveEvent.class,
                EventPriority.LOW,
                false,
                e -> ((PlayerMoveEvent) e).setCancelled(true));
        List<String> order = new ArrayList<>();
        listen(PlayerMoveEvent.class, EventPriority.HIGH, true, e -> order.add("ignoring"));
        listen(PlayerMoveEvent.class, EventPriority.HIGH, false, e -> order.add("plain"));
        PlayerMove move = new PlayerMove(bridge.connect("Bob"), FROM, TO);
        bridge.move.fire(move);
        assertThat(order).containsExactly("plain");
        assertThat(move.cancelled()).isTrue();
    }

    @Test
    void aChangedToIsWrittenBack() {
        listen(
                PlayerMoveEvent.class,
                EventPriority.NORMAL,
                false,
                e -> {
                    PlayerMoveEvent event = (PlayerMoveEvent) e;
                    Location to = event.getTo();
                    to.setX(50);
                    to.setYaw(12f);
                    event.setTo(to);
                });
        PlayerMove move = new PlayerMove(bridge.connect("Bob"), FROM, TO);
        bridge.move.fire(move);
        assertThat(move.cancelled()).isFalse();
        assertThat(move.to())
                .isEqualTo(new LocationRecord("minecraft:overworld", 50, 64, 10, 12f, 5f));
    }

    @Test
    void aToInAnotherWorldIsWrittenBack() {
        listen(
                PlayerMoveEvent.class,
                EventPriority.NORMAL,
                false,
                e ->
                        ((PlayerMoveEvent) e)
                                .setTo(
                                        new Location(
                                                Bukkit.getWorld("world_nether"),
                                                1,
                                                70,
                                                2,
                                                3f,
                                                4f)));
        PlayerMove move = new PlayerMove(bridge.connect("Bob"), FROM, TO);
        bridge.move.fire(move);
        assertThat(move.to())
                .isEqualTo(new LocationRecord("minecraft:the_nether", 1, 70, 2, 3f, 4f));
    }

    @Test
    void setToNullIsRejectedByTheEventLikeInPaper() {
        List<Throwable> thrown = new ArrayList<>();
        listen(
                PlayerMoveEvent.class,
                EventPriority.NORMAL,
                false,
                e -> {
                    try {
                        ((PlayerMoveEvent) e).setTo(null);
                    } catch (RuntimeException ex) {
                        thrown.add(ex);
                    }
                });
        PlayerMove move = new PlayerMove(bridge.connect("Bob"), FROM, TO);
        bridge.move.fire(move);
        assertThat(thrown).hasSize(1).first().isInstanceOf(IllegalArgumentException.class);
        assertThat(move.to()).isSameAs(TO);
        assertThatThrownBy(() -> move.to(null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    void aThrowingHandlerIsIsolatedAndTheMoveProceeds() {
        listen(
                PlayerMoveEvent.class,
                EventPriority.NORMAL,
                false,
                e -> {
                    throw new IllegalStateException("boom");
                });
        PlayerMove move = new PlayerMove(bridge.connect("Bob"), FROM, TO);
        bridge.move.fire(move);
        assertThat(move.cancelled()).isFalse();
        assertThat(move.to()).isSameAs(TO);
    }

    @Test
    void aMoveDoesNotReachTeleportListenersAndViceVersa() {
        listen(PlayerMoveEvent.class, EventPriority.NORMAL, false, e -> {});
        listen(PlayerTeleportEvent.class, EventPriority.NORMAL, false, e -> {});
        FakeBridge.FakePlayer fake = bridge.connect("Bob");
        bridge.move.fire(new PlayerMove(fake, FROM, TO));
        assertThat(seen).isNotEmpty().noneMatch(e -> e instanceof PlayerTeleportEvent);
        seen.clear();
        bridge.entityTeleport.fire(new EntityTeleport(fake, FROM, TO, TeleportReason.COMMAND));
        assertThat(seen).hasSize(1).first().isInstanceOf(PlayerTeleportEvent.class);
    }

    @Test
    void everyTeleportReasonMapsToItsPaperCause() {
        listen(PlayerTeleportEvent.class, EventPriority.NORMAL, false, e -> {});
        FakeBridge.FakePlayer fake = bridge.connect("Bob");
        for (TeleportReason reason : TeleportReason.values()) {
            seen.clear();
            bridge.entityTeleport.fire(new EntityTeleport(fake, FROM, TO, reason));
            PlayerTeleportEvent event = (PlayerTeleportEvent) seen.get(0);
            assertThat(event.getCause().name()).as("cause of %s", reason).isEqualTo(reason.name());
            assertThat(event.getFrom().getX()).isEqualTo(10);
            assertThat(event.getTo().getX()).isEqualTo(11);
        }
    }

    @Test
    void aTeleportCancelAndRewriteAreWrittenBack() {
        listen(
                PlayerTeleportEvent.class,
                EventPriority.NORMAL,
                false,
                e -> {
                    PlayerTeleportEvent event = (PlayerTeleportEvent) e;
                    if (event.getCause() == PlayerTeleportEvent.TeleportCause.CHORUS_FRUIT) {
                        event.setCancelled(true);
                    } else if (event.getCause() == PlayerTeleportEvent.TeleportCause.COMMAND) {
                        event.setTo(new Location(event.getTo().getWorld(), 70, 64, 10));
                    }
                });
        FakeBridge.FakePlayer fake = bridge.connect("Bob");
        EntityTeleport chorus = new EntityTeleport(fake, FROM, TO, TeleportReason.CHORUS_FRUIT);
        bridge.entityTeleport.fire(chorus);
        assertThat(chorus.cancelled()).isTrue();
        EntityTeleport command = new EntityTeleport(fake, FROM, TO, TeleportReason.COMMAND);
        bridge.entityTeleport.fire(command);
        assertThat(command.cancelled()).isFalse();
        assertThat(command.to().x()).isEqualTo(70);
    }
}
