// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockRef;
import dev.brms.eris.bridge.EnterBlock;
import dev.brms.eris.bridge.EnterLove;
import dev.brms.eris.bridge.EntityBreed;
import dev.brms.eris.bridge.EntityDye;
import dev.brms.eris.bridge.EntitySit;
import dev.brms.eris.bridge.FertilizeEgg;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.PetDeathMessage;
import dev.brms.eris.bridge.SheepRegrow;
import io.papermc.paper.event.entity.EntityDyeEvent;
import io.papermc.paper.event.entity.EntityFertilizeEggEvent;
import io.papermc.paper.event.entity.EntityToggleSitEvent;
import io.papermc.paper.event.entity.TameableDeathMessageEvent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.DyeColor;
import org.bukkit.Material;
import org.bukkit.entity.Sheep;
import org.bukkit.entity.Tameable;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityBreedEvent;
import org.bukkit.event.entity.EntityEnterBlockEvent;
import org.bukkit.event.entity.EntityEnterLoveModeEvent;
import org.bukkit.event.entity.SheepDyeWoolEvent;
import org.bukkit.event.entity.SheepRegrowWoolEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The animal events of ADR-071 track E1. */
class AnimalEventsTest {

    private static final LocationRecord AT =
            new LocationRecord("minecraft:overworld", 2, 64, 2, 0, 0);

    private final FakeBridge game = new FakeBridge();

    private FakeWorlds.FakeLiving living(String key) {
        return new FakeWorlds.FakeLiving(game, "minecraft:" + key, AT);
    }

    // One test: Bukkit's server can be set once in a JVM, and a class has one.
    @Test
    void theHandlersCarryTheEventsBothWays(@TempDir Path tmp) throws Exception {
        Path plugins = tmp.resolve("plugins");
        Files.createDirectories(plugins);
        Files.copy(
                PaperBindingEndToEndTest.fixtureJar("hello"),
                plugins.resolve("hello.jar"),
                StandardCopyOption.REPLACE_EXISTING);
        try (PaperBinding binding =
                new PaperBinding(
                        game,
                        getClass().getClassLoader(),
                        plugins,
                        System.getLogger("eris-test"))) {
            binding.start();
            breeding();
            dyeing();
            states();
        }
    }

    private static <E extends Event> void listen(Class<E> type, Consumer<E> handler) {
        Bukkit.getPluginManager()
                .registerEvent(
                        type,
                        new Listener() {},
                        EventPriority.NORMAL,
                        (listener, event) -> {
                            if (type.isInstance(event)) {
                                handler.accept(type.cast(event));
                            }
                        },
                        Bukkit.getPluginManager().getPlugin("Hello"));
    }

    private void breeding() {
        var contracts = game.blocks.adr071;
        assertThat(contracts.animalsBreed.hasSubscribers()).isFalse();
        FakeBridge.FakePlayer player = new FakeBridge.FakePlayer("Probe");
        ItemSnapshot wheat = ItemSnapshot.of("minecraft:wheat", 5);

        List<EntityBreedEvent> births = new ArrayList<>();
        listen(
                EntityBreedEvent.class,
                event -> {
                    births.add(event);
                    event.setExperience(0);
                    event.setCancelled(true);
                });
        EntityBreed birth =
                new EntityBreed(
                        living("cow"),
                        living("cow"),
                        living("cow"),
                        Optional.of(player),
                        Optional.of(wheat),
                        4);
        contracts.animalsBreed.fire(birth);
        assertThat(births).hasSize(1);
        assertThat(births.get(0).getBreeder().getName()).isEqualTo("Probe");
        assertThat(births.get(0).getBredWith().getType()).isEqualTo(Material.WHEAT);
        assertThat(birth.cancelled()).isTrue();
        assertThat(birth.experience()).isZero();

        List<EntityEnterLoveModeEvent> loves = new ArrayList<>();
        listen(
                EntityEnterLoveModeEvent.class,
                event -> {
                    loves.add(event);
                    event.setTicksInLove(100);
                });
        EnterLove love = new EnterLove(living("cow"), Optional.empty(), 600);
        contracts.animalsLove.fire(love);
        assertThat(loves.get(0).getHumanEntity()).isNull();
        assertThat(love.ticks()).isEqualTo(100);
        assertThat(love.cancelled()).isFalse();

        listen(EntityFertilizeEggEvent.class, event -> event.setExperience(9));
        FertilizeEgg eggs =
                new FertilizeEgg(
                        living("turtle"), living("turtle"), Optional.empty(), Optional.empty(), 2);
        contracts.animalsFertilize.fire(eggs);
        assertThat(eggs.experience()).isEqualTo(9);
    }

    private void dyeing() {
        var contracts = game.blocks.adr071;
        List<EntityDyeEvent> dyes = new ArrayList<>();
        List<SheepDyeWoolEvent> wool = new ArrayList<>();
        listen(EntityDyeEvent.class, dyes::add);
        listen(SheepDyeWoolEvent.class, wool::add);
        listen(SheepDyeWoolEvent.class, event -> event.setColor(DyeColor.LIGHT_GRAY));
        listen(
                EntityDyeEvent.class,
                event -> event.setCancelled(event.getColor() == DyeColor.BLACK));

        EntityDye fleece = new EntityDye(living("sheep"), "red", Optional.empty());
        contracts.animalsDye.fire(fleece);
        // One event for the fleece, heard through the parent too.
        assertThat(dyes).hasSize(1);
        assertThat(wool).hasSize(1);
        assertThat(dyes.get(0)).isSameAs(wool.get(0));
        assertThat(fleece.color()).isEqualTo("light_gray");

        EntityDye collar = new EntityDye(living("wolf"), "black", Optional.empty());
        contracts.animalsDye.fire(collar);
        assertThat(dyes).hasSize(2);
        assertThat(wool).hasSize(1);
        assertThat(dyes.get(1).getEntity()).isInstanceOf(Tameable.class);
        assertThat(collar.cancelled()).isTrue();
        assertThat(collar.color()).isEqualTo("black");

        // A mod's colour raises no event and stays.
        EntityDye modded = new EntityDye(living("sheep"), "teal", Optional.empty());
        contracts.animalsDye.fire(modded);
        assertThat(dyes).hasSize(2);
        assertThat(modded.color()).isEqualTo("teal");
        assertThat(modded.cancelled()).isFalse();
    }

    private void states() {
        var contracts = game.blocks.adr071;
        List<Sheep> sheared = new ArrayList<>();
        listen(
                SheepRegrowWoolEvent.class,
                event -> {
                    sheared.add(event.getEntity());
                    event.setCancelled(true);
                });
        SheepRegrow regrow = new SheepRegrow(living("sheep"));
        contracts.animalsRegrow.fire(regrow);
        assertThat(sheared).hasSize(1);
        assertThat(regrow.cancelled()).isTrue();

        List<Boolean> sits = new ArrayList<>();
        listen(
                EntityToggleSitEvent.class,
                event -> {
                    sits.add(event.getSittingState());
                    event.setCancelled(true);
                });
        EntitySit sit = new EntitySit(living("fox"), true);
        contracts.animalsSit.fire(sit);
        assertThat(sits).containsExactly(true);
        assertThat(sit.cancelled()).isTrue();

        listen(
                TameableDeathMessageEvent.class,
                event -> {
                    String text =
                            PlainTextComponentSerializer.plainText()
                                    .serialize(event.deathMessage());
                    if (text.equals("Rex died")) {
                        event.deathMessage(Component.text("Rex sleeps"));
                    } else if (text.equals("null")) {
                        event.deathMessage(null);
                    } else if (text.equals("empty")) {
                        event.deathMessage(Component.empty());
                    }
                });
        PetDeathMessage same = new PetDeathMessage(living("wolf"), "{\"text\":\"Bo died\"}");
        contracts.animalsPetDeath.fire(same);
        assertThat(same.messageJson()).isEqualTo("{\"text\":\"Bo died\"}");
        PetDeathMessage changed = new PetDeathMessage(living("wolf"), "{\"text\":\"Rex died\"}");
        contracts.animalsPetDeath.fire(changed);
        assertThat(changed.messageJson()).contains("Rex sleeps");
        PetDeathMessage none = new PetDeathMessage(living("wolf"), "{\"text\":\"null\"}");
        contracts.animalsPetDeath.fire(none);
        assertThat(none.cancelled()).isTrue();
        PetDeathMessage blank = new PetDeathMessage(living("wolf"), "{\"text\":\"empty\"}");
        contracts.animalsPetDeath.fire(blank);
        assertThat(blank.cancelled()).isFalse();
        assertThat(blank.messageJson()).isEqualTo("\"\"");

        List<String> blocks = new ArrayList<>();
        listen(
                EntityEnterBlockEvent.class,
                event -> {
                    blocks.add(event.getBlock().getX() + "," + event.getBlock().getY());
                    event.setCancelled(true);
                });
        EnterBlock enter =
                new EnterBlock(
                        living("bee"),
                        new BlockRef("minecraft:overworld", new BlockCoord(3, 65, 4)));
        contracts.animalsEnterBlock.fire(enter);
        assertThat(blocks).containsExactly("3,65");
        assertThat(enter.cancelled()).isTrue();
    }
}
