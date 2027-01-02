// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import com.destroystokyo.paper.event.player.PlayerElytraBoostEvent;
import com.destroystokyo.paper.event.player.PlayerLaunchProjectileEvent;
import com.destroystokyo.paper.event.player.PlayerReadyArrowEvent;
import dev.brms.eris.bridge.BodyArrows;
import dev.brms.eris.bridge.CrossbowLoad;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.ProjectileLaunch;
import dev.brms.eris.bridge.ReadyArrow;
import dev.brms.eris.mc1211.paper.FakeBridge.FakePlayer;
import io.papermc.paper.event.entity.EntityLoadCrossbowEvent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.ArrowBodyCountChangeEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** ADR-071 track I3: what a listener reads of the shot events and what it writes back. */
class ShotEventsTest {

    private static final ItemSnapshot BOW = ItemSnapshot.of("minecraft:bow", 1);
    private static final LocationRecord AT =
            new LocationRecord("minecraft:overworld", 1, 65, 1, 0, 0);

    private final List<Event> seen = new ArrayList<>();
    private FakeBridge bridge;
    private FakePlayer player;

    /** One test: a JVM publishes one server, so the class boots one binding. */
    @Test
    void theShotEventsCarryTheAnswersBack(@TempDir Path tmp) throws Exception {
        Path plugins = tmp.resolve("plugins");
        Files.createDirectories(plugins);
        Files.copy(
                PaperBindingEndToEndTest.fixtureJar("hello"),
                plugins.resolve("hello.jar"),
                StandardCopyOption.REPLACE_EXISTING);
        bridge = new FakeBridge();
        try (PaperBinding binding =
                new PaperBinding(
                        bridge,
                        getClass().getClassLoader(),
                        plugins,
                        System.getLogger("eris-test"))) {
            binding.start();
            player = bridge.connect("Archer");
            nothingIsAnsweredWithoutAListener();
            aLaunchCanBeRefusedAndCanKeepTheItem();
            aBoostRaisesItsOwnEventAndNoOther();
            anArrowChoiceAndACrossbowLoadWriteTheAnswerBack();
            theArrowsInABodyCanBeEdited();
        }
    }

    private ProjectileLaunch launch(String type, boolean boost) {
        return new ProjectileLaunch(
                player,
                new FakeWorlds.FakeEntity(bridge, type, AT),
                new FakeLiveStack(bridge, null, 0, new FakeStack(BOW)),
                true,
                boost,
                true);
    }

    private <E extends Event> void listen(Class<E> type, Consumer<E> handler) {
        Bukkit.getPluginManager()
                .registerEvent(
                        type,
                        new Listener() {},
                        EventPriority.NORMAL,
                        (listener, event) -> {
                            if (type.isInstance(event)) {
                                seen.add(event);
                                handler.accept(type.cast(event));
                            }
                        },
                        Bukkit.getPluginManager().getPlugin("Hello"));
    }

    private void forget() {
        HandlerList.unregisterAll();
        seen.clear();
    }

    private void aLaunchCanBeRefusedAndCanKeepTheItem() {
        forget();
        listen(
                PlayerLaunchProjectileEvent.class,
                event -> {
                    event.setShouldConsume(false);
                    event.setCancelled(true);
                });
        ProjectileLaunch hook = launch("minecraft:snowball", false);

        bridge.blocks.adr071.itemsLaunch.fire(hook);

        assertThat(seen).hasSize(1);
        assertThat(hook.consume()).isFalse();
        assertThat(hook.cancelled()).isTrue();
    }

    private void aBoostRaisesItsOwnEventAndNoOther() {
        forget();
        listen(PlayerLaunchProjectileEvent.class, event -> {});
        listen(PlayerElytraBoostEvent.class, event -> event.setShouldConsume(false));
        ProjectileLaunch hook = launch("minecraft:firework_rocket", true);

        bridge.blocks.adr071.itemsLaunch.fire(hook);

        assertThat(seen).hasSize(1).first().isInstanceOf(PlayerElytraBoostEvent.class);
        assertThat(((PlayerElytraBoostEvent) seen.get(0)).getHand())
                .isEqualTo(org.bukkit.inventory.EquipmentSlot.OFF_HAND);
        assertThat(hook.consume()).isFalse();
        assertThat(hook.cancelled()).isFalse();
    }

    private void anArrowChoiceAndACrossbowLoadWriteTheAnswerBack() {
        forget();
        listen(PlayerReadyArrowEvent.class, event -> event.setCancelled(true));
        listen(
                EntityLoadCrossbowEvent.class,
                event -> {
                    event.setConsumeItem(false);
                    event.setCancelled(true);
                });
        ReadyArrow ready = new ReadyArrow(player, BOW, ItemSnapshot.of("minecraft:arrow", 3));
        CrossbowLoad load = new CrossbowLoad(player, BOW, false, true);

        bridge.blocks.adr071.itemsReadyArrow.fire(ready);
        bridge.blocks.adr071.itemsLoadCrossbow.fire(load);

        assertThat(ready.cancelled()).isTrue();
        assertThat(load.cancelled()).isTrue();
        assertThat(load.consume()).isFalse();
    }

    private void theArrowsInABodyCanBeEdited() {
        forget();
        listen(ArrowBodyCountChangeEvent.class, event -> event.setNewAmount(7));
        BodyArrows change = new BodyArrows(player, 2, 0, true);

        bridge.blocks.adr071.combatBodyArrows.fire(change);

        assertThat(((ArrowBodyCountChangeEvent) seen.get(0)).getOldAmount()).isEqualTo(2);
        assertThat(((ArrowBodyCountChangeEvent) seen.get(0)).isReset()).isTrue();
        assertThat(change.newCount()).isEqualTo(7);
        assertThat(change.cancelled()).isFalse();
    }

    private void nothingIsAnsweredWithoutAListener() {
        forget();
        ProjectileLaunch hook = launch("minecraft:snowball", false);

        bridge.blocks.adr071.itemsLaunch.fire(hook);

        assertThat(hook.consume()).isTrue();
        assertThat(hook.cancelled()).isFalse();
    }
}
