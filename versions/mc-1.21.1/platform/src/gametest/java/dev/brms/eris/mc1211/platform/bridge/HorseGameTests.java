// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.HorseBridge;
import dev.brms.eris.bridge.InventoryBridge;
import dev.brms.eris.bridge.InventoryOpen;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.LiveStack;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.MixinAudit;
import dev.brms.eris.mc1211.platform.PlatformHooks;
import dev.brms.eris.mc1211.platform.TestModEntities;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.horse.AbstractChestedHorse;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.entity.animal.horse.Horse;
import net.minecraft.world.inventory.HorseInventoryMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * ADR-057 section 8: the horse bridge, its inventory view and the maximum domestication. The
 * inventory tests count the items, so that one lost or copied shows.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings("try") // a subscription is held open, not called
public final class HorseGameTests {

    private static final String BATCH = "eris_horses";
    private static final String KEY = "Bukkit.MaxDomestication";

    private HorseGameTests() {}

    @GameTest(template = "empty", batch = BATCH)
    public static void theMixinsAreApplied(GameTestHelper helper) {
        spawn(helper, EntityType.LLAMA).discard();
        // Loading the menu class applies its accessor.
        require(helper, HorseInventoryMenu.class.getDeclaredFields().length > 0, "menu class");
        for (String mixin :
                new String[] {
                    "AbstractHorseMixin",
                    "LlamaMixin",
                    "AbstractHorseFlagsAccess",
                    "HorseInventoryMenuAccess"
                }) {
            require(helper, MixinAudit.isApplied(mixin), mixin + " is not applied");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aViewTakenBeforeTheChestSeesTheNewContainer(GameTestHelper helper) {
        AbstractChestedHorse donkey = (AbstractChestedHorse) spawn(helper, EntityType.DONKEY);
        InventoryBridge view = view(helper, donkey);
        require(helper, view.size() == 2, "without a chest: " + view.size());
        view.set(0, item(helper, Items.SADDLE, 1));
        require(helper, donkey.isSaddled(), "the saddle flag");
        LiveStack stale = view.live(0);
        ItemStack old = donkey.getInventory().getItem(0);

        putChestOn(donkey);
        require(helper, donkey.getInventory().getItem(0) != old, "the container was not replaced");
        require(helper, view.size() == 17, "with a chest: " + view.size());
        require(helper, total(donkey, Items.SADDLE) == 1, "saddles");
        // The stale stack stands for an object no slot holds.
        stale.setCount(5);
        stale.set(item(helper, Items.DIAMOND, 7));
        require(helper, total(donkey, Items.SADDLE) == 1, "a stale write reached a slot");
        require(helper, total(donkey, Items.DIAMOND) == 0, "a stale write added items");

        view.set(2, item(helper, Items.DIAMOND, 5));
        require(helper, donkey.getInventory().getItem(1).getCount() == 5, "slot 2 is game slot 1");
        view.live(2).setCount(3);
        require(helper, donkey.getInventory().getItem(1).getCount() == 3, "live write");
        require(helper, view.get(2).count() == 3, "read");
        require(helper, total(donkey, Items.DIAMOND) == 3, "diamonds");
        donkey.discard();
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void theSameAcrossASaveAndLoad(GameTestHelper helper) {
        AbstractChestedHorse donkey = (AbstractChestedHorse) spawn(helper, EntityType.DONKEY);
        putChestOn(donkey);
        InventoryBridge view = view(helper, donkey);
        view.set(0, item(helper, Items.SADDLE, 1));
        view.set(2, item(helper, Items.DIAMOND, 5));
        view.set(16, item(helper, Items.EMERALD, 2));
        LiveStack stale = view.live(2);
        var oldContainer = donkey.getInventory();

        donkey.load(donkey.saveWithoutId(new CompoundTag()));

        require(helper, donkey.getInventory() != oldContainer, "the container was not replaced");
        require(helper, view.get(2).count() == 5, "read after the load");
        stale.setCount(0);
        require(helper, total(donkey, Items.DIAMOND) == 5, "a stale write reached a slot");
        view.live(2).setCount(4);
        view.set(16, ItemSnapshot.of(ItemSnapshot.EMPTY_KEY, 0));
        require(helper, total(donkey, Items.DIAMOND) == 4, "diamonds");
        require(helper, total(donkey, Items.EMERALD) == 0, "emeralds");
        require(helper, total(donkey, Items.SADDLE) == 1, "saddles");
        require(helper, view.equals(view(helper, donkey)), "equality");
        donkey.discard();
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void theArmourSlotAndSaveClearRestore(GameTestHelper helper) {
        AbstractHorse horse = spawn(helper, EntityType.HORSE);
        InventoryBridge view = view(helper, horse);
        view.set(0, item(helper, Items.SADDLE, 1));
        view.set(1, item(helper, Items.DIAMOND_HORSE_ARMOR, 1));
        require(helper, horse.getBodyArmorItem().is(Items.DIAMOND_HORSE_ARMOR), "armour");
        require(helper, view.live(1).count() == 1, "armour read");

        LiveStack saddle = view.live(0);
        LiveStack armour = view.live(1);
        view.clear();
        require(helper, view.get(0).isEmpty() && view.get(1).isEmpty(), "not cleared");
        require(helper, !horse.isSaddled(), "saddle flag after clear");
        require(helper, saddle.count() == 1 && armour.count() == 1, "clear emptied the stacks");
        view.set(0, saddle.get());
        view.set(1, armour.get());
        require(helper, horse.getInventory().getItem(0).is(Items.SADDLE), "saddle restored");
        require(helper, horse.getBodyArmorItem().is(Items.DIAMOND_HORSE_ARMOR), "armour restored");

        // The armour setter takes any count, and the game cannot save one above 99.
        view.set(1, item(helper, Items.GOLD_INGOT, 1).withCount(200));
        require(helper, horse.getBodyArmorItem().getCount() == 99, "count not limited");
        horse.saveWithoutId(new CompoundTag());
        view.live(1).setCount(0);
        require(helper, horse.getBodyArmorItem().isEmpty(), "armour not removed");

        require(helper, outOfRange(view, 2) && outOfRange(view, -1), "a slot out of range");
        horse.discard();
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aGoneHorseTakesNoItemAndADeadOneOnlyLosesThem(GameTestHelper helper) {
        AbstractChestedHorse donkey = (AbstractChestedHorse) spawn(helper, EntityType.DONKEY);
        putChestOn(donkey);
        InventoryBridge view = view(helper, donkey);
        view.set(2, item(helper, Items.DIAMOND, 5));
        LiveStack live = view.live(2);

        donkey.setHealth(0);
        require(helper, view.get(2).count() == 5, "a dead horse can be read");
        require(helper, refuses(view, 3, item(helper, Items.EMERALD, 1)), "set on a dead horse");
        boolean refused = false;
        try {
            live.set(item(helper, Items.EMERALD, 1));
        } catch (IllegalStateException e) {
            refused = true;
        }
        require(helper, refused, "a live write of another item into a dead horse");
        require(helper, total(donkey, Items.EMERALD) == 0, "emeralds");
        require(helper, total(donkey, Items.DIAMOND) == 5, "diamonds");
        view.set(2, ItemSnapshot.of(ItemSnapshot.EMPTY_KEY, 0));
        require(helper, total(donkey, Items.DIAMOND) == 0, "a dead horse can be emptied");

        view.clear();
        donkey.discard();
        require(helper, view.size() == 0, "size of a gone horse");
        require(helper, view.get(0).isEmpty(), "read of a gone horse");
        require(helper, view.live(0) == null, "live read of a gone horse");
        require(helper, view.nativeHandle() == null, "handle of a gone horse");
        view.clear();
        require(helper, refuses(view, 0, item(helper, Items.SADDLE, 1)), "set on a gone horse");
        require(
                helper,
                refuses(view, 0, ItemSnapshot.of(ItemSnapshot.EMPTY_KEY, 0)),
                "empty set on a gone horse");
        require(helper, view.holderEntity().isPresent(), "holder");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void theOpenHorseScreenIsTheSameView(GameTestHelper helper) {
        AbstractChestedHorse donkey = (AbstractChestedHorse) spawn(helper, EntityType.DONKEY);
        donkey.setTamed(true);
        putChestOn(donkey);
        InventoryBridge view = view(helper, donkey);
        view.set(0, item(helper, Items.SADDLE, 1));
        view.set(1, item(helper, Items.RED_CARPET, 1));
        view.set(2, item(helper, Items.DIAMOND, 5));
        view.set(16, item(helper, Items.EMERALD, 2));
        ServerPlayer player = InventoryViewGameTests.mockPlayer(helper);
        try {
            AtomicReference<InventoryOpen> opened = new AtomicReference<>();
            ErisGameBridge bridge = InventoryViewGameTests.bridge(helper);
            try (var subscription =
                    bridge.inventoryHooks()
                            .open()
                            .subscribe(event -> {
                                if (event.player().uuid().equals(player.getUUID())) {
                                    opened.set(event);
                                }
                            })) {
                player.openHorseInventory(donkey, donkey.getInventory());
            }
            require(helper, player.containerMenu instanceof HorseInventoryMenu, "no screen");
            InventoryBridge top = bridge.wrap(player).openView().top().orElseThrow();
            require(helper, top.equals(view), "openView: " + top);
            require(helper, opened.get() != null, "no open event");
            require(helper, opened.get().top().equals(view), "the open event: " + opened.get());
            require(helper, top.size() == 17, "size " + top.size());
            for (int slot = 0; slot < top.size(); slot++) {
                ItemStack shown = player.containerMenu.slots.get(slot).getItem();
                LiveStack held = top.live(slot);
                require(
                        helper,
                        held == null ? shown.isEmpty() : held.count() == shown.getCount(),
                        "slot " + slot + " differs from the screen: " + shown);
            }
            require(
                    helper,
                    top.holderEntity().orElseThrow().uuid().equals(donkey.getUUID()),
                    "holder");
            require(
                    helper,
                    view.viewers().equals(java.util.List.of(bridge.wrap(player))),
                    "viewers " + view.viewers());
            require(helper, !bridge.wrap(player).open(view, "x"), "a plain menu over a horse");

            // A screen whose container was replaced is no viewer; the game closes it.
            donkey.load(donkey.saveWithoutId(new CompoundTag()));
            require(helper, view.viewers().isEmpty(), "a stale screen " + view.viewers());
        } finally {
            player.closeContainer();
            InventoryViewGameTests.removePlayer(helper, player);
            donkey.discard();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void theMaximumDomestication(GameTestHelper helper) {
        AbstractHorse llama = spawn(helper, EntityType.LLAMA);
        require(helper, bridge(helper, llama).maxDomestication() == 30, "a llama's own maximum");
        AbstractHorse horse = spawn(helper, EntityType.HORSE);
        require(helper, !horse.saveWithoutId(new CompoundTag()).contains(KEY), "untouched");
        require(helper, !llama.saveWithoutId(new CompoundTag()).contains(KEY), "untouched llama");

        for (AbstractHorse one :
                new AbstractHorse[] {horse, llama, spawn(helper, TestModEntities.STEED)}) {
            int own = one.getMaxTemper();
            HorseBridge bridge = bridge(helper, one);
            bridge.setMaxDomestication(0);
            require(helper, one.getMaxTemper() == own, "0 is ignored");
            bridge.setMaxDomestication(55);
            require(helper, one.getMaxTemper() == 55, "set");
            require(helper, bridge.maxDomestication() == 55, "read");
            CompoundTag saved = one.saveWithoutId(new CompoundTag());
            require(helper, saved.getInt(KEY) == 55, "saved " + saved.get(KEY));

            AbstractHorse loaded = (AbstractHorse) one.getType().create(helper.getLevel());
            loaded.load(saved);
            require(helper, loaded.getMaxTemper() == 55, "loaded");
            // Without plugins the data stays and has no effect.
            PlatformHooks.DOMESTICATION.setActive(false);
            try {
                require(helper, loaded.getMaxTemper() == own, "effect without plugins");
                require(
                        helper,
                        loaded.saveWithoutId(new CompoundTag()).getInt(KEY) == 55,
                        "lost without plugins");
            } finally {
                PlatformHooks.DOMESTICATION.setActive(true);
            }

            bridge.setMaxDomestication(own);
            require(
                    helper,
                    !one.saveWithoutId(new CompoundTag()).contains(KEY),
                    "the class's own value was saved");
            one.discard();
        }

        // A Paper world has the key on every horse; the class's own value is not kept.
        CompoundTag paper = new CompoundTag();
        horse.saveWithoutId(paper);
        paper.putInt(KEY, 100);
        AbstractHorse fromPaper = EntityType.HORSE.create(helper.getLevel());
        fromPaper.load(paper);
        require(helper, !fromPaper.saveWithoutId(new CompoundTag()).contains(KEY), "Paper's 100");

        // A mod's horse with an answer of its own ignores the setting.
        Horse stubborn =
                new Horse(EntityType.HORSE, helper.getLevel()) {
                    @Override
                    public int getMaxTemper() {
                        return 12;
                    }
                };
        stubborn.moveTo(helper.absoluteVec(new Vec3(2.5, 2, 2.5)));
        HorseBridge ignored =
                new McHorse(
                        new McEntity(InventoryViewGameTests.bridge(helper), stubborn),
                        HorseBridge.Breed.HORSE);
        ignored.setMaxDomestication(70);
        require(helper, ignored.maxDomestication() == 12, "the mod's own answer");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void theOtherMembersAndTheBreeds(GameTestHelper helper) {
        AbstractHorse horse = spawn(helper, EntityType.HORSE);
        HorseBridge bridge = bridge(helper, horse);
        bridge.setDomestication(42);
        require(helper, horse.getTemper() == 42 && bridge.domestication() == 42, "temper");
        bridge.setJumpStrength(0.9);
        require(helper, bridge.jumpStrength() == 0.9, "jump");
        require(helper, horse.getAttributeBaseValue(Attributes.JUMP_STRENGTH) == 0.9, "base");
        bridge.setJumpStrength(Double.NaN);
        require(helper, bridge.jumpStrength() == 0.9, "NaN");
        bridge.setGrazing(true);
        require(helper, horse.isEating() && bridge.grazing(), "grazing");
        bridge.setRearing(true);
        require(helper, horse.isStanding() && bridge.rearing(), "rearing");
        require(helper, horse.isEating(), "rearing stopped the grazing");
        bridge.setMouthOpen(true);
        require(helper, bridge.mouthOpen() && horse.isStanding(), "mouth");
        bridge.setMouthOpen(false);
        require(helper, !bridge.mouthOpen() && horse.isEating(), "mouth closed");
        horse.discard();
        require(helper, bridge.domestication() == 0 && !bridge.grazing(), "a gone horse");
        require(helper, bridge.breed() == HorseBridge.Breed.HORSE, "breed of a gone horse");
        bridge.setMouthOpen(true);

        breed(helper, EntityType.DONKEY, HorseBridge.Breed.DONKEY);
        breed(helper, EntityType.MULE, HorseBridge.Breed.MULE);
        breed(helper, EntityType.SKELETON_HORSE, HorseBridge.Breed.SKELETON_HORSE);
        breed(helper, EntityType.ZOMBIE_HORSE, HorseBridge.Breed.ZOMBIE_HORSE);
        breed(helper, EntityType.LLAMA, HorseBridge.Breed.LLAMA);
        breed(helper, EntityType.TRADER_LLAMA, HorseBridge.Breed.LLAMA);
        breed(helper, EntityType.CAMEL, HorseBridge.Breed.CAMEL);
        breed(helper, TestModEntities.STEED, HorseBridge.Breed.HORSE);
        breed(helper, TestModEntities.COURSER, HorseBridge.Breed.HORSE);
        breed(helper, TestModEntities.PACK_LLAMA, HorseBridge.Breed.LLAMA);

        Entity cow = spawn(helper, EntityType.COW, Entity.class);
        require(helper, entity(helper, cow).horse().isEmpty(), "a cow is no horse");
        cow.discard();
        helper.succeed();
    }

    // --- fixture -----------------------------------------------------------------------------

    private static void breed(
            GameTestHelper helper,
            EntityType<? extends AbstractHorse> type,
            HorseBridge.Breed expected) {
        AbstractHorse horse = spawn(helper, type);
        HorseBridge.Breed breed = bridge(helper, horse).breed();
        require(helper, breed == expected, type + ": " + breed);
        horse.discard();
    }

    private static <T extends Entity> T spawn(
            GameTestHelper helper, EntityType<?> type, Class<T> as) {
        T entity = as.cast(type.create(helper.getLevel()));
        entity.moveTo(helper.absoluteVec(new Vec3(2.5, 2, 2.5)));
        helper.getLevel().addFreshEntity(entity);
        return entity;
    }

    private static AbstractHorse spawn(GameTestHelper helper, EntityType<?> type) {
        return spawn(helper, type, AbstractHorse.class);
    }

    private static dev.brms.eris.bridge.EntityBridge entity(GameTestHelper helper, Entity entity) {
        return InventoryViewGameTests.bridge(helper)
                .worlds()
                .byKey(Level.OVERWORLD.location().toString())
                .orElseThrow()
                .entity(entity.getUUID())
                .orElseThrow();
    }

    private static HorseBridge bridge(GameTestHelper helper, AbstractHorse horse) {
        return entity(helper, horse).horse().orElseThrow();
    }

    private static InventoryBridge view(GameTestHelper helper, AbstractHorse horse) {
        return bridge(helper, horse).inventory();
    }

    private static void putChestOn(AbstractChestedHorse horse) {
        horse.getSlot(499).set(new ItemStack(Items.CHEST));
    }

    private static ItemSnapshot item(GameTestHelper helper, Item item, int count) {
        return InventoryViewGameTests.snapshot(helper, new ItemStack(item, count));
    }

    /** How many of an item the horse holds, armour included. */
    private static int total(AbstractHorse horse, Item item) {
        int total = horse.getBodyArmorItem().is(item) ? horse.getBodyArmorItem().getCount() : 0;
        var chest = horse.getInventory();
        for (int slot = 0; slot < chest.getContainerSize(); slot++) {
            if (chest.getItem(slot).is(item)) {
                total += chest.getItem(slot).getCount();
            }
        }
        return total;
    }

    private static boolean refuses(InventoryBridge view, int slot, ItemSnapshot stack) {
        try {
            view.set(slot, stack);
            return false;
        } catch (IllegalStateException e) {
            return true;
        }
    }

    private static boolean outOfRange(InventoryBridge view, int slot) {
        try {
            view.set(slot, ItemSnapshot.of(ItemSnapshot.EMPTY_KEY, 0));
            return false;
        } catch (IndexOutOfBoundsException e) {
            return true;
        }
    }

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }
}
