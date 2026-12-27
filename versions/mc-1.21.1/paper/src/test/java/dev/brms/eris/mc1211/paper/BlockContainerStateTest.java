// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.brms.eris.bridge.BlockLoot;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.bukkit.Bukkit;
import org.bukkit.DyeColor;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Barrel;
import org.bukkit.block.Bed;
import org.bukkit.block.BlastFurnace;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.BrewingStand;
import org.bukkit.block.Chest;
import org.bukkit.block.Container;
import org.bukkit.block.Crafter;
import org.bukkit.block.Dispenser;
import org.bukkit.block.Dropper;
import org.bukkit.block.Furnace;
import org.bukkit.block.Hopper;
import org.bukkit.block.ShulkerBox;
import org.bukkit.block.Smoker;
import org.bukkit.block.TileState;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.BrewerInventory;
import org.bukkit.inventory.FurnaceInventory;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/**
 * The typed container states and the generic tile state (ADR-063). {@code
 * BlockContainerStateFacadeTest} of the facade module runs every case again with the CraftBukkit
 * classes.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class BlockContainerStateTest {

    private static final String AT = "5,70,5";
    private static final NamespacedKey OWNER = new NamespacedKey("test", "owner");

    final FakeBridge game = new FakeBridge();
    private PaperBinding binding;

    PaperBinding binding(Path tmp) throws IOException {
        return new PaperBinding(
                game,
                getClass().getClassLoader(),
                Files.createDirectories(tmp.resolve("plugins")),
                System.getLogger("eris-test"));
    }

    @BeforeAll
    void start(@TempDir Path tmp) throws IOException {
        for (Material type :
                List.of(
                        Material.BARREL,
                        Material.SHULKER_BOX,
                        Material.LIGHT_BLUE_SHULKER_BOX,
                        Material.DISPENSER,
                        Material.DROPPER,
                        Material.CRAFTER,
                        Material.FURNACE,
                        Material.BLAST_FURNACE,
                        Material.SMOKER,
                        Material.BREWING_STAND,
                        Material.CHEST,
                        Material.HOPPER,
                        Material.SPAWNER,
                        Material.LIGHT_BLUE_BED)) {
            game.blocks.add(
                    type.getKey().getKey(), Map.of(), false, true, true, true, "minecraft:stick");
        }
        game.blocks.add("testmod:crate", Map.of(), false, true, true, true, "minecraft:stick");
        binding = binding(tmp);
        binding.start();
    }

    @AfterAll
    void stop() {
        binding.close();
    }

    @BeforeEach
    void emptyWorld() {
        FakeWorlds.FakeWorld world = fake();
        world.blocks.clear();
        world.blockEntities.clear();
        world.blockData.clear();
        world.containers.clear();
        world.loot.clear();
        game.tick(1);
    }

    private FakeWorlds.FakeWorld fake() {
        return game.worlds.world("minecraft:overworld");
    }

    private Block block() {
        return Bukkit.getWorld("world").getBlockAt(5, 70, 5);
    }

    private HopperEventsTest.Box place(Material type, int slots) {
        block().setType(type);
        HopperEventsTest.Box box = new HopperEventsTest.Box(game, slots);
        fake().containers.put(AT, box);
        return box;
    }

    private static ItemStack diamonds(int amount) {
        return new ItemStack(Material.DIAMOND, amount);
    }

    private static int amount(Inventory inventory, int slot) {
        ItemStack stack = inventory.getItem(slot);
        return stack == null ? 0 : stack.getAmount();
    }

    private Inventory live() {
        return ((Container) block().getState()).getInventory();
    }

    /** Its contents are not implemented, so it must not claim to hold an inventory (ADR-062). */
    @Test
    void aLecternIsNotAnInventoryHolderOutsideItsEvent() {
        place(Material.LECTERN, 1);
        assertThat(block().getState()).isNotInstanceOf(InventoryHolder.class);
    }

    @Test
    void everyContainerBlockHasTheStatePaperGivesIt() {
        Map<Material, Class<? extends BlockState>> expected =
                Map.of(
                        Material.BARREL, Barrel.class,
                        Material.SHULKER_BOX, ShulkerBox.class,
                        Material.DISPENSER, Dispenser.class,
                        Material.DROPPER, Dropper.class,
                        Material.CRAFTER, Crafter.class,
                        Material.FURNACE, Furnace.class,
                        Material.BLAST_FURNACE, BlastFurnace.class,
                        Material.SMOKER, Smoker.class,
                        Material.BREWING_STAND, BrewingStand.class,
                        Material.CHEST, Chest.class);
        expected.forEach((type, api) -> {
            place(type, 27);
            assertThat(block().getState()).as(type.name()).isInstanceOf(api);
            assertThat(block().getState()).isInstanceOf(InventoryHolder.class);
            assertThat(block().getState()).isInstanceOf(TileState.class);
        });
        place(Material.HOPPER, 5);
        assertThat(block().getState()).isInstanceOf(Hopper.class);
    }

    @Test
    void theFurnaceAndTheBrewingStandHaveTheirNamedSlots() {
        place(Material.FURNACE, 3);
        Furnace furnace = (Furnace) block().getState();
        FurnaceInventory inventory = furnace.getInventory();
        inventory.setFuel(new ItemStack(Material.STICK, 2));
        inventory.setResult(diamonds(3));
        assertThat(inventory.getType()).isEqualTo(InventoryType.FURNACE);
        assertThat(inventory.getHolder()).isSameAs(furnace);
        assertThat(amount(inventory, 1)).isEqualTo(2);
        // The state holds the items of when it was made: nothing then, the result now.
        assertThat(furnace.getSnapshotInventory().getResult()).isNull();
        assertThat(((Furnace) block().getState()).getSnapshotInventory().getResult().getAmount())
                .isEqualTo(3);
        assertThat(furnace.getSnapshotInventory().getSize()).isEqualTo(3);

        place(Material.BREWING_STAND, 5);
        BrewerInventory brewer = ((BrewingStand) block().getState()).getInventory();
        brewer.setIngredient(diamonds(1));
        assertThat(amount(brewer, 3)).isEqualTo(1);
        assertThat(brewer.getType()).isEqualTo(InventoryType.BREWING);
    }

    @Test
    void theSnapshotInventoryChangesNothingUntilUpdate() {
        place(Material.BARREL, 27);
        live().setItem(0, diamonds(8));
        Barrel state = (Barrel) block().getState();

        state.getSnapshotInventory().clear();
        assertThat(amount(live(), 0)).isEqualTo(8);
        assertThat(state.update()).isTrue();

        assertThat(amount(live(), 0)).isZero();
    }

    @Test
    void updateWritesOnlyTheSlotsThePluginChanged() {
        place(Material.BARREL, 27);
        live().setItem(0, diamonds(8));
        Barrel state = (Barrel) block().getState();
        state.getSnapshotInventory().setItem(1, diamonds(2));
        // The game moves items after the snapshot was taken.
        live().setItem(0, diamonds(5));
        live().setItem(2, diamonds(7));

        assertThat(state.update()).isTrue();
        assertThat(amount(live(), 0)).isEqualTo(5);
        assertThat(amount(live(), 1)).isEqualTo(2);
        assertThat(amount(live(), 2)).isEqualTo(7);

        // A second update writes nothing again: the plugin changed nothing since.
        live().setItem(1, null);
        assertThat(state.update()).isTrue();
        assertThat(amount(live(), 1)).isZero();
    }

    @Test
    void updateWithoutASnapshotNeverTouchesTheItems() {
        place(Material.BARREL, 27);
        Barrel state = (Barrel) block().getState();
        live().setItem(0, diamonds(8));

        assertThat(state.update(true)).isTrue();

        assertThat(amount(live(), 0)).isEqualTo(8);
    }

    @Test
    void aCopyHasItsOwnSnapshotAndItsUpdateWritesNoItem() {
        place(Material.BARREL, 27);
        live().setItem(0, diamonds(8));
        Barrel state = (Barrel) block().getState();
        state.getSnapshotInventory().setItem(0, diamonds(1));
        Barrel copy = (Barrel) state.copy();
        copy.getSnapshotInventory().setItem(0, diamonds(2));

        assertThat(amount(state.getSnapshotInventory(), 0)).isEqualTo(1);
        assertThat(amount(copy.getSnapshotInventory(), 0)).isEqualTo(2);
        assertThat(copy.update()).isTrue();
        assertThat(amount(live(), 0)).isEqualTo(8);
        assertThat(state.update()).isTrue();
        assertThat(amount(live(), 0)).isEqualTo(1);
    }

    @Test
    void theChestSnapshotIsThisHalfAndDetached() {
        place(Material.CHEST, 27);
        ((Chest) block().getState()).getInventory().setItem(3, diamonds(4));
        Chest chest = (Chest) block().getState();

        chest.getSnapshotInventory().setItem(3, null);

        assertThat(chest.getSnapshotInventory().getSize()).isEqualTo(27);
        assertThat(amount(chest.getBlockInventory(), 3)).isEqualTo(4);
    }

    @Test
    void aBrokenOrReplacedContainerTakesNoItems() {
        place(Material.BARREL, 27);
        Barrel state = (Barrel) block().getState();
        state.getSnapshotInventory().setItem(0, diamonds(1));
        HopperEventsTest.Box other = place(Material.FURNACE, 3);

        assertThat(state.update()).isFalse();
        assertThatThrownBy(state::getInventory).isInstanceOf(IllegalStateException.class);
        assertThat(other.slots.get(0).isEmpty()).isTrue();
    }

    @Test
    void updateOntoABrokenContainerRestoresTheItemsItHad() {
        place(Material.BARREL, 27);
        live().setItem(0, diamonds(8));
        Barrel state = (Barrel) block().getState();
        block().setType(Material.AIR);
        HopperEventsTest.Box placed = new HopperEventsTest.Box(game, 27);
        fake().containers.remove(AT);

        assertThat(amount(state.getSnapshotInventory(), 0)).isEqualTo(8);
        fake().containers.put(AT, placed);
        assertThat(state.update(true)).isTrue();

        assertThat(placed.slots.get(0).count()).isEqualTo(8);
    }

    @Test
    void aSecondUpdateAfterRestoringBringsNothingBack() {
        place(Material.BARREL, 27);
        live().setItem(0, diamonds(8));
        Barrel state = (Barrel) block().getState();
        state.getSnapshotInventory().setItem(1, diamonds(2));
        block().setType(Material.AIR);
        HopperEventsTest.Box placed = new HopperEventsTest.Box(game, 27);
        fake().containers.put(AT, placed);
        assertThat(state.update(true)).isTrue();
        assertThat(amount(live(), 0)).isEqualTo(8);

        live().setItem(0, null);
        live().setItem(1, null);
        assertThat(state.update()).isTrue();

        assertThat(amount(live(), 0)).isZero();
        assertThat(amount(live(), 1)).isZero();
    }

    @Test
    void aLiveStateEditsTheBlockWithoutUpdate() {
        place(Material.BARREL, 27);
        live().setItem(0, diamonds(8));
        Barrel state = (Barrel) block().getState(false);

        state.getSnapshotInventory().setItem(0, diamonds(3));

        assertThat(amount(live(), 0)).isEqualTo(3);
        Barrel copy = (Barrel) state.copy();
        copy.getSnapshotInventory().setItem(0, diamonds(1));
        assertThat(amount(live(), 0)).isEqualTo(3);
    }

    @Test
    void aContainerWithPendingLootTakesNoItems() {
        HopperEventsTest.Box box = place(Material.BARREL, 27);
        fake().loot.put(AT, new BlockLoot("minecraft:chests/simple_dungeon", 1));
        Barrel state = (Barrel) block().getState();
        state.getSnapshotInventory().setItem(0, diamonds(1));

        assertThat(state.update()).isTrue();

        assertThat(box.slots.get(0).isEmpty()).isTrue();
        assertThat(box.rolls).hasValue(0);
    }

    @Test
    void everyTileStateKeepsItsData() {
        for (Material type :
                List.of(
                        Material.BARREL,
                        Material.FURNACE,
                        Material.SPAWNER,
                        Material.LIGHT_BLUE_BED)) {
            block().setType(Material.AIR);
            block().setType(type);
            TileState state = (TileState) block().getState();
            state.getPersistentDataContainer().set(OWNER, PersistentDataType.STRING, type.name());
            assertThat(state.update()).isTrue();

            assertThat(
                            ((TileState) block().getState())
                                    .getPersistentDataContainer()
                                    .get(OWNER, PersistentDataType.STRING))
                    .isEqualTo(type.name());
        }
    }

    @Test
    void aModBlockEntityIsATileStateAndNothingVanilla() {
        fake().blocks.put(AT, "testmod:crate");
        fake().blockEntities.add(AT);

        BlockState state = block().getState();

        assertThat(state).isInstanceOf(TileState.class).isNotInstanceOf(Container.class);
        ((TileState) state)
                .getPersistentDataContainer()
                .set(OWNER, PersistentDataType.STRING, "me");
        assertThat(state.update()).isTrue();
        assertThat(
                        ((TileState) block().getState())
                                .getPersistentDataContainer()
                                .get(OWNER, PersistentDataType.STRING))
                .isEqualTo("me");
    }

    @Test
    void theColoursComeFromTheBlock() {
        place(Material.LIGHT_BLUE_SHULKER_BOX, 27);
        assertThat(((ShulkerBox) block().getState()).getColor()).isEqualTo(DyeColor.LIGHT_BLUE);
        place(Material.SHULKER_BOX, 27);
        assertThat(((ShulkerBox) block().getState()).getColor()).isNull();
        block().setType(Material.LIGHT_BLUE_BED);
        assertThat(((Bed) block().getState()).getColor()).isEqualTo(DyeColor.LIGHT_BLUE);
    }
}
