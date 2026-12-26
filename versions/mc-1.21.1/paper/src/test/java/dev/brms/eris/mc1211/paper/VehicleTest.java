// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.brms.eris.bridge.BoatBridge;
import dev.brms.eris.bridge.EntityKind;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.LocationRecord;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.TreeSpecies;
import org.bukkit.entity.Boat;
import org.bukkit.entity.ChestBoat;
import org.bukkit.entity.Egg;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Vehicle;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/** ADR-062 track V1b over the fake bridge, without the CraftBukkit facade. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@SuppressWarnings({"deprecation", "removal"}) // the legacy calls plugins make
class VehicleTest {

    private final FakeBridge bridge = new FakeBridge();
    private PaperBinding binding;

    @BeforeAll
    void start(@TempDir Path tmp) throws IOException {
        Path plugins = Files.createDirectories(tmp.resolve("plugins"));
        binding =
                new PaperBinding(
                        bridge,
                        getClass().getClassLoader(),
                        plugins,
                        System.getLogger("eris-test"));
        binding.start();
    }

    @AfterAll
    void stop() {
        binding.close();
    }

    private FakeWorlds.FakeEntity fake(String type, EntityKind kind) {
        FakeWorlds.FakeEntity entity =
                new FakeWorlds.FakeEntity(
                        bridge, type, new LocationRecord("minecraft:overworld", 2, 65, 2, 0, 0));
        entity.kind = kind;
        return entity;
    }

    private Entity wrap(FakeWorlds.FakeEntity entity) {
        return ((ErisServer) Bukkit.getServer()).objects().entity(entity);
    }

    @Test
    void theKindsGiveTheTypes() {
        assertThat(wrap(fake("minecraft:boat", EntityKind.BOAT)))
                .isInstanceOf(Boat.class)
                .isNotInstanceOf(ChestBoat.class);
        assertThat(wrap(fake("somemod:skiff", EntityKind.BOAT))).isInstanceOf(Boat.class);
        assertThat(wrap(fake("minecraft:chest_boat", EntityKind.CHEST_BOAT)))
                .isInstanceOf(ChestBoat.class);
        assertThat(wrap(fake("somemod:barge", EntityKind.CHEST_BOAT)))
                .isInstanceOf(ChestBoat.class);
        assertThat(wrap(fake("somemod:carpet", EntityKind.VEHICLE)))
                .isInstanceOf(Vehicle.class)
                .isNotInstanceOf(Boat.class);
        assertThat(wrap(fake("minecraft:egg", EntityKind.OTHER))).isInstanceOf(Egg.class);
    }

    @Test
    void theBoatMembersAnswerAsPapers() {
        var entity = fake("minecraft:boat", EntityKind.BOAT);
        Boat boat = (Boat) wrap(entity);
        assertThat(boat.getBoatType()).isEqualTo(Boat.Type.OAK);
        assertThat(boat.getWoodType()).isEqualTo(TreeSpecies.GENERIC);
        boat.setBoatType(Boat.Type.BAMBOO);
        assertThat(entity.boat.variant).isEqualTo("bamboo");
        assertThat(boat.getWoodType()).isEqualTo(TreeSpecies.GENERIC);
        boat.setWoodType(TreeSpecies.REDWOOD);
        assertThat(boat.getBoatType()).isEqualTo(Boat.Type.SPRUCE);
        assertThat(boat.getWoodType()).isEqualTo(TreeSpecies.REDWOOD);
        assertThatThrownBy(() -> boat.setBoatType(null))
                .isInstanceOf(IllegalArgumentException.class);
        // A mod's wood never throws.
        entity.boat.variant = "somemod_ebony";
        assertThat(boat.getBoatType()).isEqualTo(Boat.Type.OAK);
        assertThat(boat.getWoodType()).isEqualTo(TreeSpecies.GENERIC);
        entity.boat.itemKey = "minecraft:birch_boat";
        assertThat(boat.getBoatMaterial()).isEqualTo(Material.BIRCH_BOAT);
        entity.boat.status = BoatBridge.Status.UNDER_FLOWING_WATER;
        assertThat(boat.getStatus()).isEqualTo(Boat.Status.UNDER_FLOWING_WATER);

        assertThat(boat.getMaxSpeed()).isEqualTo(0.4);
        assertThat(boat.getOccupiedDeceleration()).isEqualTo(0.2);
        assertThat(boat.getUnoccupiedDeceleration()).isEqualTo(-1);
        assertThat(boat.getWorkOnLand()).isFalse();
        boat.setMaxSpeed(2);
        boat.setMaxSpeed(-1);
        boat.setMaxSpeed(Double.NaN);
        boat.setOccupiedDeceleration(3);
        boat.setOccupiedDeceleration(-1);
        boat.setUnoccupiedDeceleration(-7);
        boat.setWorkOnLand(true);
        assertThat(boat.getMaxSpeed()).isEqualTo(2);
        assertThat(boat.getOccupiedDeceleration()).isEqualTo(3);
        assertThat(boat.getUnoccupiedDeceleration()).isEqualTo(-7);
        assertThat(boat.getWorkOnLand()).isTrue();
        // The same wrapper answers the same settings.
        assertThat(((Boat) wrap(entity)).getMaxSpeed()).isEqualTo(2);
    }

    @Test
    void aChestBoatHoldsItsInventory() {
        var entity = fake("somemod:barge", EntityKind.CHEST_BOAT);
        ChestBoat boat = (ChestBoat) wrap(entity);
        assertThat(boat.getInventory().getSize()).isEqualTo(27);
        boat.getInventory().setItem(0, new ItemStack(Material.DIAMOND, 3));
        assertThat(boat.getInventory().getItem(0).getAmount()).isEqualTo(3);
        assertThat(boat.getInventory().getHolder()).isSameAs(boat);
        assertThat(boat.getInventory()).isEqualTo(boat.getInventory());
        assertThat(boat.getEntity()).isSameAs(boat);
        assertThat(boat.hasLootTable()).isFalse();
    }

    @Test
    void aViewKeepsItsTopSlotsWhenTheEntityIsRemoved() {
        var entity = fake("minecraft:chest_boat", EntityKind.CHEST_BOAT);
        ChestBoat boat = (ChestBoat) wrap(entity);
        ErisServer server = (ErisServer) Bukkit.getServer();
        ErisInventory top = (ErisInventory) boat.getInventory();
        ErisInventoryView view = new ErisInventoryView(server, null, top, top, false, "Chest");

        // As the bridge answers once the entity is gone: the same view, without slots.
        entity.container = new FakeItems.FakeInventory(bridge, 0, null);

        assertThat(boat.getInventory().getSize()).isZero();
        assertThat(view.convertSlot(5)).isEqualTo(5);
        assertThat(view.countSlots()).isEqualTo(27 + 36);
    }

    @Test
    void anEggAnswersItsStackAndNeverThrows() {
        var entity = fake("minecraft:egg", EntityKind.OTHER);
        entity.thrown = ItemSnapshot.of("minecraft:diamond", 1);
        Egg egg = (Egg) wrap(entity);
        assertThat(egg.getItem().getType()).isEqualTo(Material.DIAMOND);
        entity.thrown = null;
        assertThat(egg.getItem().getType()).isEqualTo(Material.EGG);
    }
}
