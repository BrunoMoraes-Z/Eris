// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import com.destroystokyo.paper.event.inventory.PrepareResultEvent;
import dev.brms.eris.bridge.ClickKind;
import dev.brms.eris.bridge.InventoryClick;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.MenuResult;
import dev.brms.eris.bridge.OpenView;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.inventory.PrepareAnvilEvent;
import org.bukkit.event.inventory.PrepareGrindstoneEvent;
import org.bukkit.event.inventory.PrepareSmithingEvent;
import org.bukkit.event.inventory.SmithItemEvent;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/** The result events of the stations and the smithing click (ADR-070, track A). */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class MenuEventsTest {

    private final FakeBridge game = new FakeBridge();
    private PaperBinding binding;
    private int players;
    private final List<Event> seen = new ArrayList<>();
    private Consumer<Event> also = e -> {};

    @BeforeAll
    void start(@TempDir Path tmp) throws IOException {
        Files.copy(
                PaperBindingEndToEndTest.fixtureJar("hello"),
                Files.createDirectories(tmp.resolve("plugins")).resolve("hello.jar"),
                StandardCopyOption.REPLACE_EXISTING);
        binding =
                new PaperBinding(
                        game,
                        getClass().getClassLoader(),
                        tmp.resolve("plugins"),
                        System.getLogger("eris-test"));
        binding.start();
    }

    @AfterAll
    void stop() {
        binding.close();
    }

    @BeforeEach
    void forgetListeners() {
        HandlerList.unregisterAll(Bukkit.getPluginManager().getPlugin("Hello"));
        seen.clear();
        also = e -> {};
    }

    private void listen(Class<? extends Event> type) {
        Bukkit.getPluginManager()
                .registerEvent(
                        type,
                        new Listener() {},
                        EventPriority.NORMAL,
                        (listener, event) -> {
                            if (type.isInstance(event)) {
                                seen.add(event);
                                also.accept(event);
                            }
                        },
                        Bukkit.getPluginManager().getPlugin("Hello"));
    }

    private record Station(
            FakeBridge.FakePlayer player, FakeItems.FakeInventory top, MenuResult.Kind kind) {}

    private Station station(MenuResult.Kind kind) {
        String menu =
                "minecraft:"
                        + kind.name().toLowerCase(java.util.Locale.ROOT)
                        + (kind == MenuResult.Kind.CARTOGRAPHY ? "_table" : "");
        int size = 3;
        if (kind == MenuResult.Kind.SMITHING) {
            size = 4;
        }
        FakeBridge.FakePlayer fake = game.connect("Result" + players++);
        FakeItems.FakeInventory top = new FakeItems.FakeInventory(game, size, menu);
        if (kind == MenuResult.Kind.ANVIL) {
            top.anvil = new FakeEventContracts.FakeAnvilState();
        }
        fake.view = new OpenView(Optional.of(top), "Station", menu);
        for (int slot = 0; slot < size - 1; slot++) {
            top.slots().set(slot, ItemSnapshot.of("minecraft:stick", 2));
        }
        top.slots().set(size - 1, ItemSnapshot.of("minecraft:diamond", 1));
        return new Station(fake, top, kind);
    }

    private void prepare(Station station) {
        ((FakeItems.FakeInventoryHooks) game.inventoryHooks())
                .menus.prepare.fire(
                        new MenuResult(
                                station.player(),
                                station.player().view,
                                station.top(),
                                station.kind(),
                                station.top().size() - 1,
                                Optional.empty(),
                                false));
    }

    private static ItemSnapshot result(Station station) {
        return station.top().slots().get(station.top().size() - 1);
    }

    @Test
    void eachStationHasItsEventAndTheAnswerIsWritten() {
        listen(PrepareResultEvent.class);
        also = e -> ((PrepareResultEvent) e).setResult(new ItemStack(Material.STONE, 3));
        List<Class<?>> types =
                List.of(
                        PrepareAnvilEvent.class,
                        PrepareSmithingEvent.class,
                        PrepareGrindstoneEvent.class,
                        PrepareResultEvent.class);
        MenuResult.Kind[] kinds = {
            MenuResult.Kind.ANVIL,
            MenuResult.Kind.SMITHING,
            MenuResult.Kind.GRINDSTONE,
            MenuResult.Kind.CARTOGRAPHY
        };
        for (int i = 0; i < kinds.length; i++) {
            seen.clear();
            Station station = station(kinds[i]);

            prepare(station);

            assertThat(seen).hasSize(1);
            assertThat(seen.get(0).getClass()).isEqualTo(types.get(i));
            assertThat(result(station)).isEqualTo(ItemSnapshot.of("minecraft:stone", 3));
        }
    }

    /**
     * Paper creates only the subclasses of these two, which share the handler list: a listener of
     * the parent alone has to arm the hook and be called.
     */
    @Test
    @SuppressWarnings({"deprecation", "removal"})
    void aListenerOfAParentPrepareEventAloneIsCalled() {
        for (Class<? extends Event> parent :
                List.<Class<? extends Event>>of(
                        com.destroystokyo.paper.event.inventory.PrepareGrindstoneEvent.class,
                        org.bukkit.event.inventory.PrepareInventoryResultEvent.class)) {
            forgetListeners();
            listen(parent);

            prepare(station(MenuResult.Kind.GRINDSTONE));

            assertThat(seen)
                    .as(parent.getName())
                    .singleElement()
                    .isInstanceOf(PrepareGrindstoneEvent.class);
        }
    }

    /** One recipe the API refuses breaks neither the listing nor the click on its result. */
    @Test
    void aRecipeTheApiRefusesIsLeftOut() {
        var log =
                new dev.brms.eris.bridge.RecipeInfo.Ingredient(
                        List.of(ItemSnapshot.of("minecraft:oak_log", 1)), false);
        var planks = ItemSnapshot.of("minecraft:oak_planks", 4);
        game.recipes.recipes.add(
                new dev.brms.eris.bridge.RecipeInfo.Shapeless(
                        "eris_test:too_many",
                        "",
                        "MISC",
                        planks,
                        java.util.Collections.nCopies(10, log)));
        game.recipes.recipes.add(
                new dev.brms.eris.bridge.RecipeInfo.Shapeless(
                        "eris_test:fine", "", "MISC", planks, List.of(log)));
        try {
            List<org.bukkit.inventory.Recipe> listed = new ArrayList<>();
            Bukkit.recipeIterator().forEachRemaining(listed::add);
            assertThat(listed).hasSize(1);
            assertThat(Bukkit.getRecipesFor(listed.get(0).getResult())).hasSize(1);
            assertThat(Bukkit.getRecipe(org.bukkit.NamespacedKey.fromString("eris_test:too_many")))
                    .isNull();

            listen(InventoryClickEvent.class);
            FakeBridge.FakePlayer fake = game.connect("Recipe" + players++);
            FakeItems.FakeInventory top =
                    new FakeItems.FakeInventory(game, 10, "minecraft:crafting");
            fake.view = new OpenView(Optional.of(top), "Crafting", "minecraft:crafting");
            top.recipeKey = "eris_test:too_many";
            top.slots().set(0, planks);
            ((FakeItems.FakeInventoryHooks) game.inventoryHooks())
                    .click.fire(
                            new InventoryClick(
                                    fake,
                                    top,
                                    0,
                                    ClickKind.LEFT,
                                    -1,
                                    ItemSnapshot.of("minecraft:air", 0),
                                    planks,
                                    false));
            assertThat(seen)
                    .singleElement()
                    .extracting(Object::getClass)
                    .isEqualTo(InventoryClickEvent.class);
        } finally {
            game.recipes.recipes.clear();
        }
    }

    @Test
    void aNulledResultEmptiesTheSlotAndAnEditInPlaceSticks() {
        listen(PrepareResultEvent.class);
        Station station = station(MenuResult.Kind.GRINDSTONE);
        also = e -> ((PrepareResultEvent) e).setResult(null);
        prepare(station);
        assertThat(result(station).isEmpty()).isTrue();

        station = station(MenuResult.Kind.GRINDSTONE);
        also = e -> ((PrepareResultEvent) e).getResult().setAmount(5);
        prepare(station);
        assertThat(result(station).count()).isEqualTo(5);
    }

    /** As Paper: the event's result wins over a direct write of the result slot. */
    @Test
    void aDirectWriteOfTheResultSlotIsTakenBackUnlessAnInputChanged() {
        listen(PrepareResultEvent.class);
        Station station = station(MenuResult.Kind.GRINDSTONE);
        also =
                e ->
                        ((PrepareResultEvent) e)
                                .getInventory()
                                .setItem(2, new ItemStack(Material.DIRT));
        prepare(station);
        assertThat(result(station)).isEqualTo(ItemSnapshot.of("minecraft:diamond", 1));

        Station changed = station(MenuResult.Kind.GRINDSTONE);
        also =
                e -> {
                    var inventory = ((PrepareResultEvent) e).getInventory();
                    inventory.setItem(0, null);
                    inventory.setItem(2, null); // what the game computes for the new inputs
                };
        prepare(changed);
        assertThat(result(changed).isEmpty()).isTrue();
    }

    @Test
    void aClickOnASmithingResultIsASmithItemEvent() {
        listen(SmithItemEvent.class);
        also = e -> ((InventoryClickEvent) e).setCancelled(true);
        Station station = station(MenuResult.Kind.SMITHING);
        seen.clear();

        InventoryClick click = click(station, 3);
        ((FakeItems.FakeInventoryHooks) game.inventoryHooks()).click.fire(click);

        assertThat(seen).hasSize(1);
        SmithItemEvent event = (SmithItemEvent) seen.get(0);
        assertThat(event.getSlotType()).isEqualTo(InventoryType.SlotType.RESULT);
        assertThat(click.cancelled()).isTrue();

        seen.clear();
        ((FakeItems.FakeInventoryHooks) game.inventoryHooks()).click.fire(click(station, 0));
        assertThat(seen).isEmpty();
        station.top().slots().set(3, ItemSnapshot.of(ItemSnapshot.EMPTY_KEY, 0));
        ((FakeItems.FakeInventoryHooks) game.inventoryHooks()).click.fire(click(station, 3));
        assertThat(seen).isEmpty();
    }

    @Test
    void aClickOnACartographyResultIsACartographyItemEvent() {
        listen(io.papermc.paper.event.player.CartographyItemEvent.class);
        also = e -> ((InventoryClickEvent) e).setCancelled(true);
        Station station = station(MenuResult.Kind.CARTOGRAPHY);
        seen.clear();

        InventoryClick click = click(station, 2);
        ((FakeItems.FakeInventoryHooks) game.inventoryHooks()).click.fire(click);

        assertThat(seen).hasSize(1);
        var event = (io.papermc.paper.event.player.CartographyItemEvent) seen.get(0);
        assertThat(event.getSlotType()).isEqualTo(InventoryType.SlotType.RESULT);
        assertThat(click.cancelled()).isTrue();

        seen.clear();
        ((FakeItems.FakeInventoryHooks) game.inventoryHooks()).click.fire(click(station, 0));
        station.top().slots().set(2, ItemSnapshot.of(ItemSnapshot.EMPTY_KEY, 0));
        ((FakeItems.FakeInventoryHooks) game.inventoryHooks()).click.fire(click(station, 2));
        assertThat(seen).isEmpty();
    }

    private static InventoryClick click(Station station, int slot) {
        return new InventoryClick(
                station.player(),
                station.top(),
                slot,
                ClickKind.LEFT,
                -1,
                ItemSnapshot.of(ItemSnapshot.EMPTY_KEY, 0),
                station.top().slots().get(slot),
                false);
    }
}
