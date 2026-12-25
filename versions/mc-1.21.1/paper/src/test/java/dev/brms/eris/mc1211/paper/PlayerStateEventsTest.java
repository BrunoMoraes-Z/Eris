// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.bridge.FoodChange;
import dev.brms.eris.bridge.GameModeChange;
import dev.brms.eris.bridge.GameModeKind;
import dev.brms.eris.bridge.HealthRegain;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.LocationRecord;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityRegainHealthEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.player.PlayerGameModeChangeEvent;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/** The game mode, food and health events of ADR-043 over a fake bridge. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PlayerStateEventsTest {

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

    /** One binding per JVM, and listeners cannot be removed: older tests' handlers go quiet. */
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

    @Test
    void theGameModeEventCarriesEveryCauseWithPapersMessage() {
        List<PlayerGameModeChangeEvent> seen = record(PlayerGameModeChangeEvent.class, e -> {});

        for (GameModeChange.Cause cause : GameModeChange.Cause.values()) {
            var hook = new GameModeChange(player, GameModeKind.ADVENTURE, cause);
            bridge.gameModeChange.fire(hook);
            assertThat(hook.cancelled()).isFalse();
        }

        assertThat(seen).hasSize(GameModeChange.Cause.values().length);
        for (int i = 0; i < seen.size(); i++) {
            PlayerGameModeChangeEvent event = seen.get(i);
            GameModeChange.Cause cause = GameModeChange.Cause.values()[i];
            assertThat(event.getCause().name()).isEqualTo(cause.name());
            assertThat(event.getNewGameMode()).isEqualTo(GameMode.ADVENTURE);
            assertThat(event.getPlayer().getName()).isEqualTo("Probe");
            boolean command =
                    cause == GameModeChange.Cause.COMMAND
                            || cause == GameModeChange.Cause.DEFAULT_GAMEMODE;
            assertThat(event.cancelMessage()).isEqualTo(command ? Component.empty() : null);
        }
    }

    @Test
    void aCancelledGameModeChangeIsHandedBack() {
        record(PlayerGameModeChangeEvent.class, e -> e.setCancelled(true));
        var hook = new GameModeChange(player, GameModeKind.CREATIVE, GameModeChange.Cause.PLUGIN);

        bridge.gameModeChange.fire(hook);

        assertThat(hook.cancelled()).isTrue();
    }

    @Test
    void theFoodEventReadsTheItemOnlyWhenAskedAndOnce() {
        List<FoodLevelChangeEvent> seen = record(FoodLevelChangeEvent.class, e -> {});
        AtomicInteger reads = new AtomicInteger();
        var hook =
                new FoodChange(
                        player,
                        22,
                        () -> {
                            reads.incrementAndGet();
                            return ItemSnapshot.of("minecraft:bread", 3);
                        });

        bridge.foodChange.fire(hook);

        assertThat(reads).hasValue(0);
        assertThat(hook.cancelled()).isFalse();
        assertThat(hook.foodLevel()).isEqualTo(22);
        FoodLevelChangeEvent event = seen.get(0);
        assertThat(event.getEntity()).isInstanceOf(Player.class);
        assertThat(event.getFoodLevel()).isEqualTo(22);
        assertThat(event.getEventName()).isEqualTo("FoodLevelChangeEvent");
    }

    @Test
    void theItemOfAFoodEventIsACopyOfTheEatenStack() {
        AtomicInteger reads = new AtomicInteger();
        List<org.bukkit.inventory.ItemStack> items = new ArrayList<>();
        record(
                FoodLevelChangeEvent.class,
                e -> {
                    items.add(e.getItem());
                    items.add(e.getItem());
                });

        bridge.foodChange.fire(
                new FoodChange(
                        player,
                        10,
                        () -> {
                            reads.incrementAndGet();
                            return ItemSnapshot.of("minecraft:bread", 3);
                        }));

        assertThat(reads).hasValue(1);
        assertThat(items.get(0)).isSameAs(items.get(1));
        assertThat(items.get(0).getType()).isEqualTo(Material.BREAD);
        assertThat(items.get(0).getAmount()).isEqualTo(3);
    }

    @Test
    void aFoodChangeWithoutAnItemHasNone() {
        List<org.bukkit.inventory.ItemStack> items = new ArrayList<>();
        record(FoodLevelChangeEvent.class, e -> items.add(e.getItem()));

        bridge.foodChange.fire(new FoodChange(player, 8, null));

        assertThat(items).containsExactly((org.bukkit.inventory.ItemStack) null);
    }

    @Test
    void aFoodEventIsCancelledOrEdited() {
        record(FoodLevelChangeEvent.class, e -> e.setCancelled(e.getFoodLevel() == 4));
        record(
                FoodLevelChangeEvent.class,
                e -> {
                    if (e.getFoodLevel() == 10) {
                        e.setFoodLevel(15);
                    }
                });
        var cancelled = new FoodChange(player, 4, null);
        var edited = new FoodChange(player, 10, null);

        bridge.foodChange.fire(cancelled);
        bridge.foodChange.fire(edited);

        assertThat(cancelled.cancelled()).isTrue();
        assertThat(edited.cancelled()).isFalse();
        assertThat(edited.foodLevel()).isEqualTo(15);
    }

    @Test
    void theHealthEventCarriesEveryReasonAndTheFastFlag() {
        List<EntityRegainHealthEvent> seen = record(EntityRegainHealthEvent.class, e -> {});
        var pig =
                new FakeWorlds.FakeLiving(
                        bridge,
                        "minecraft:pig",
                        new LocationRecord("minecraft:overworld", 1, 65, 1, 0, 0));

        for (HealthRegain.Cause cause : HealthRegain.Cause.values()) {
            bridge.regainHealth.fire(new HealthRegain(pig, 1.5, cause, false));
        }
        bridge.regainHealth.fire(new HealthRegain(player, 0.5, HealthRegain.Cause.SATIATED, true));

        assertThat(seen).hasSize(HealthRegain.Cause.values().length + 1);
        for (int i = 0; i < HealthRegain.Cause.values().length; i++) {
            assertThat(seen.get(i).getRegainReason().name())
                    .isEqualTo(HealthRegain.Cause.values()[i].name());
            assertThat(seen.get(i).getAmount()).isEqualTo(1.5);
            assertThat(seen.get(i).isFastRegen()).isFalse();
            assertThat(seen.get(i).getEntity()).isInstanceOf(LivingEntity.class);
        }
        EntityRegainHealthEvent last = seen.get(seen.size() - 1);
        assertThat(last.getEntity()).isInstanceOf(Player.class);
        assertThat(last.isFastRegen()).isTrue();
        assertThat(last.getAmount()).isEqualTo(0.5);
    }

    @Test
    void aHealIsCancelledOrEditedAndOtherwiseUntouched() {
        record(
                EntityRegainHealthEvent.class,
                e -> {
                    if (e.getAmount() == 2) {
                        e.setCancelled(true);
                    } else if (e.getAmount() == 3) {
                        e.setAmount(7);
                    }
                });
        var cancelled = new HealthRegain(player, 2, HealthRegain.Cause.MAGIC, false);
        var edited = new HealthRegain(player, 3, HealthRegain.Cause.MAGIC, false);
        var untouched = new HealthRegain(player, 4, HealthRegain.Cause.MAGIC, false);

        bridge.regainHealth.fire(cancelled);
        bridge.regainHealth.fire(edited);
        bridge.regainHealth.fire(untouched);

        assertThat(cancelled.cancelled()).isTrue();
        assertThat(edited.cancelled()).isFalse();
        assertThat(edited.amount()).isEqualTo(7);
        assertThat(untouched.cancelled()).isFalse();
        assertThat(untouched.amount()).isEqualTo(4);
    }

    @Test
    void aFailingListenerLeavesTheGamesValue() {
        record(
                EntityRegainHealthEvent.class,
                e -> {
                    throw new IllegalStateException("fixture failure");
                });
        var hook = new HealthRegain(player, 4, HealthRegain.Cause.MAGIC, false);

        bridge.regainHealth.fire(hook);

        assertThat(hook.cancelled()).isFalse();
        assertThat(hook.amount()).isEqualTo(4);
    }
}
