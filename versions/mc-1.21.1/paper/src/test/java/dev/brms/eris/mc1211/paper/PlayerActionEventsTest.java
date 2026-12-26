// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.bridge.BedEnter;
import dev.brms.eris.bridge.BedLeave;
import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockRef;
import dev.brms.eris.bridge.EntityShear;
import dev.brms.eris.bridge.EquipmentSlotKind;
import dev.brms.eris.bridge.ItemConsume;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.PlayerFish;
import dev.brms.eris.bridge.Tri;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerBedEnterEvent;
import org.bukkit.event.player.PlayerBedLeaveEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/** The consume, bed, shear and fish events of ADR-043 over a fake bridge. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PlayerActionEventsTest {

    private final FakeBridge bridge = new FakeBridge();
    private final Listener marker = new Listener() {};
    private PaperBinding binding;
    private Plugin plugin;
    private FakeBridge.FakePlayer player;
    private int generation;

    @BeforeAll
    void start(@TempDir Path tmp) throws Exception {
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
        player = new FakeBridge.FakePlayer("Probe");
        player.game = bridge;
        bridge.online.add(player);
    }

    @AfterEach
    void forgetListeners() {
        generation++;
    }

    @AfterAll
    void stop() {
        binding.close();
    }

    private <E extends Event> List<E> record(Class<E> type, java.util.function.Consumer<E> also) {
        List<E> seen = new ArrayList<>();
        int registeredIn = generation;
        Bukkit.getPluginManager()
                .registerEvent(
                        type,
                        marker,
                        EventPriority.NORMAL,
                        (listener, event) -> {
                            if (registeredIn == generation && type.isInstance(event)) {
                                seen.add(type.cast(event));
                                also.accept(type.cast(event));
                            }
                        },
                        plugin);
        return seen;
    }

    private ItemConsume consume(boolean offHand) {
        return new ItemConsume(player, offHand, () -> ItemSnapshot.of("minecraft:bread", 3));
    }

    @Test
    void anUntouchedConsumeChangesNothing() {
        List<PlayerItemConsumeEvent> seen =
                record(PlayerItemConsumeEvent.class, e -> e.setItem(e.getItem()));
        ItemConsume hook = consume(true);

        bridge.consume.fire(hook);

        assertThat(hook.cancelled()).isFalse();
        assertThat(hook.itemEdited()).isFalse();
        assertThat(hook.replacement()).isEmpty();
        assertThat(seen.get(0).getHand()).isEqualTo(EquipmentSlot.OFF_HAND);
        assertThat(seen.get(0).getItem().getAmount()).isEqualTo(3);
    }

    @Test
    void aChangedItemAndAReplacementAreHandedBack() {
        record(
                PlayerItemConsumeEvent.class,
                e -> {
                    org.bukkit.inventory.ItemStack item = e.getItem();
                    item.setAmount(5);
                    e.setItem(item);
                    e.setReplacement(new org.bukkit.inventory.ItemStack(Material.STICK, 7));
                });
        ItemConsume hook = consume(false);

        bridge.consume.fire(hook);

        assertThat(hook.itemEdited()).isTrue();
        assertThat(hook.item().count()).isEqualTo(5);
        assertThat(hook.replacement()).map(ItemSnapshot::typeKey).contains("minecraft:stick");
    }

    @Test
    void aCancelledConsumeIsHandedBack() {
        record(PlayerItemConsumeEvent.class, e -> e.setCancelled(true));
        ItemConsume hook = consume(false);

        bridge.consume.fire(hook);

        assertThat(hook.cancelled()).isTrue();
        assertThat(hook.itemEdited()).isFalse();
    }

    @Test
    void untouchedShearDropsStayTheGamesOwn() {
        record(org.bukkit.event.player.PlayerShearEntityEvent.class, e -> {});
        EntityShear hook = shear();

        bridge.shear.fire(hook);

        assertThat(hook.cancelled()).isFalse();
        assertThat(hook.dropsEdited()).isFalse();
    }

    @Test
    void aStackChangedInPlaceCountsAsSetDrops() {
        record(
                org.bukkit.event.player.PlayerShearEntityEvent.class,
                e -> e.getDrops().get(0).setAmount(9));
        EntityShear hook = shear();

        bridge.shear.fire(hook);

        assertThat(hook.dropsEdited()).isTrue();
        assertThat(hook.drops()).extracting(ItemSnapshot::count).containsExactly(9);
    }

    private EntityShear shear() {
        var sheep =
                new FakeWorlds.FakeLiving(
                        bridge,
                        "minecraft:sheep",
                        new dev.brms.eris.bridge.LocationRecord(
                                "minecraft:overworld", 0, 62, 0, 0, 0));
        return EntityShear.byPlayer(
                player,
                sheep,
                false,
                () -> ItemSnapshot.of("minecraft:shears", 1),
                () -> List.of(ItemSnapshot.of("minecraft:white_wool", 1)));
    }

    @Test
    void theFishEventCarriesEveryStateAndTheHook() {
        List<org.bukkit.event.player.PlayerFishEvent> seen =
                record(org.bukkit.event.player.PlayerFishEvent.class, e -> {});
        var bobber =
                new FakeWorlds.FakeBobber(
                        bridge,
                        new dev.brms.eris.bridge.LocationRecord(
                                "minecraft:overworld", 0, 62, 0, 0, 0));
        bobber.openWater = true;

        for (PlayerFish.State state : PlayerFish.State.values()) {
            bridge.fish.fire(
                    new PlayerFish(player, state, bobber, Optional.empty(), Optional.empty(), 0));
        }

        assertThat(seen).hasSize(PlayerFish.State.values().length);
        assertThat(seen.get(0).getHook().isInOpenWater()).isTrue();
        assertThat(seen.get(0).getHand()).isNull();
    }

    @Test
    void theExperienceAndCancelOfACatchAreHandedBack() {
        record(
                org.bukkit.event.player.PlayerFishEvent.class,
                e -> {
                    e.setExpToDrop(e.getExpToDrop() + 10);
                    e.setCancelled(true);
                });
        var bobber =
                new FakeWorlds.FakeBobber(
                        bridge,
                        new dev.brms.eris.bridge.LocationRecord(
                                "minecraft:overworld", 0, 62, 0, 0, 0));
        var hook =
                new PlayerFish(
                        player,
                        PlayerFish.State.CAUGHT_FISH,
                        bobber,
                        Optional.empty(),
                        Optional.of(EquipmentSlotKind.OFF_HAND),
                        3);

        bridge.fish.fire(hook);

        assertThat(hook.cancelled()).isTrue();
    }

    private BlockRef bed() {
        return new BlockRef("minecraft:overworld", new BlockCoord(1, 62, 1));
    }

    @Test
    void theBedEventCarriesEveryResultAndItsAnswer() {
        List<PlayerBedEnterEvent> seen =
                record(
                        PlayerBedEnterEvent.class,
                        e -> {
                            switch (e.getBedEnterResult()) {
                                case NOT_POSSIBLE_NOW -> e.setUseBed(Event.Result.ALLOW);
                                case OK -> e.setCancelled(true);
                                default -> {}
                            }
                        });

        for (BedEnter.Result result : BedEnter.Result.values()) {
            BedEnter hook = new BedEnter(player, bed(), result);
            bridge.bedEnter.fire(hook);
            assertThat(hook.use())
                    .as(result.name())
                    .isEqualTo(
                            result == BedEnter.Result.NOT_POSSIBLE_NOW
                                    ? Tri.TRUE
                                    : result == BedEnter.Result.OK ? Tri.FALSE : Tri.UNDEFINED);
        }

        assertThat(seen).hasSize(BedEnter.Result.values().length);
        assertThat(seen.get(0).getBed().getY()).isEqualTo(62);
    }

    @Test
    @SuppressWarnings("removal") // the flag Paper passes, deprecated in its API
    void aCancelledLeaveIsHandedBack() {
        List<PlayerBedLeaveEvent> seen =
                record(PlayerBedLeaveEvent.class, e -> e.setCancelled(true));
        BedLeave hook = new BedLeave(player, bed());

        bridge.bedLeave.fire(hook);

        assertThat(hook.cancelled()).isTrue();
        assertThat(seen.get(0).shouldSetSpawnLocation()).isTrue();
    }
}
