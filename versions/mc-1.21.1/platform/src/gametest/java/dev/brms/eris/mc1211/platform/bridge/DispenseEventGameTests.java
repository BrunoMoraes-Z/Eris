// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.BlockBreakBlock;
import dev.brms.eris.bridge.BlockDispense;
import dev.brms.eris.bridge.DispenseArmor;
import dev.brms.eris.bridge.DispenseLoot;
import dev.brms.eris.bridge.FailedDispense;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.MachineBlockHooks;
import dev.brms.eris.bridge.PreDispense;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.bridge.VaultDisplay;
import dev.brms.eris.mc1211.platform.DispenserMixinSupport;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.MixinAudit;
import dev.brms.eris.mc1211.platform.PluginService;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.dispenser.BlockSource;
import net.minecraft.core.dispenser.DefaultDispenseItemBehavior;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.VaultBlock;
import net.minecraft.world.level.block.entity.DispenserBlockEntity;
import net.minecraft.world.level.block.entity.TrialSpawnerBlockEntity;
import net.minecraft.world.level.block.entity.vault.VaultBlockEntity;
import net.minecraft.world.level.block.entity.vault.VaultState;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * ADR-071 track I5: the dispenser, vault, trial spawner and block breaking hooks, with item counts
 * for accept, cancel, edit and a handler that changes or removes the block. Each test subscribes,
 * acts and closes in one tick, so no other test meets its handler.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings({"try", "removal"}) // held subscriptions; the only way to a player in the level
public final class DispenseEventGameTests {

    /** The dispenser, facing east at the block the target stands on. */
    private static final BlockPos AT = new BlockPos(2, 2, 2);

    private static final BlockPos FRONT = AT.east();

    private DispenseEventGameTests() {}

    private static MachineBlockHooks machines(GameTestHelper helper) {
        ErisGameBridge bridge = PluginService.bridge();
        if (bridge == null) {
            helper.fail("The plugin service has no live bridge");
        }
        // Other tests build private bridges, which replace the shared handler.
        DispenserMixinSupport.handler(bridge.mcBlocks().hooksImpl());
        return bridge.blocks().hooks().machines();
    }

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    private static ItemSnapshot snapshot(Item item, int count) {
        return PluginService.bridge().itemCodec().snapshot(new ItemStack(item, count));
    }

    private static DispenserBlockEntity load(GameTestHelper helper, Block block, ItemStack stack) {
        helper.setBlock(AT, Blocks.AIR);
        // The machine of the step before drops its contents as it goes.
        sweep(helper);
        helper.setBlock(
                AT, block.defaultBlockState().setValue(DispenserBlock.FACING, Direction.EAST));
        DispenserBlockEntity entity = helper.getBlockEntity(AT);
        entity.setItem(0, stack);
        return entity;
    }

    private static void trigger(GameTestHelper helper) {
        BlockPos pos = helper.absolutePos(AT);
        helper.getLevel().getBlockState(pos).tick(helper.getLevel(), pos, helper.getLevel().random);
    }

    private static AABB area(GameTestHelper helper) {
        return new AABB(helper.absolutePos(AT)).inflate(3);
    }

    /** The items of {@code item} lying around the test's dispenser. */
    private static int lying(GameTestHelper helper, Item item) {
        return helper.getLevel().getEntitiesOfClass(ItemEntity.class, area(helper)).stream()
                .filter(entity -> entity.getItem().is(item))
                .mapToInt(entity -> entity.getItem().getCount())
                .sum();
    }

    private static void sweep(GameTestHelper helper) {
        helper.getLevel()
                .getEntities((Entity) null, area(helper), e -> !(e instanceof Player))
                .forEach(Entity::discard);
    }

    @GameTest(template = "empty", batch = "eris_dispense_events")
    public static void preDispenseAsksBeforeAnythingMoves(GameTestHelper helper) {
        MachineBlockHooks hooks = machines(helper);
        sweep(helper);
        for (Block block : List.of(Blocks.DISPENSER, Blocks.DROPPER)) {
            String name = block.getDescriptionId();
            List<PreDispense> asked = new ArrayList<>();
            DispenserBlockEntity entity = load(helper, block, new ItemStack(Items.COBBLESTONE, 5));
            try (Subscription s = hooks.preDispense().subscribe(asked::add)) {
                trigger(helper);
            }
            require(helper, asked.size() == 1 && asked.get(0).slot() == 0, name + " asked once");
            require(helper, asked.get(0).item().count() == 5, name + " whole stack");
            require(helper, entity.getItem(0).getCount() == 4, name + " accept: slot");
            require(helper, lying(helper, Items.COBBLESTONE) == 1, name + " accept: one out");
            sweep(helper);

            entity = load(helper, block, new ItemStack(Items.COBBLESTONE, 5));
            try (Subscription s = hooks.preDispense().subscribe(e -> e.cancelled(true))) {
                trigger(helper);
            }
            require(helper, entity.getItem(0).getCount() == 5, name + " cancel: slot");
            require(helper, lying(helper, Items.COBBLESTONE) == 0, name + " cancel: nothing");

            DispenserBlockEntity replaced =
                    load(helper, block, new ItemStack(Items.COBBLESTONE, 5));
            try (Subscription s =
                    hooks.preDispense()
                            .subscribe(e -> replaced.setItem(0, new ItemStack(Items.DIRT, 7)))) {
                trigger(helper);
            }
            require(helper, replaced.getItem(0).is(Items.DIRT), name + " replaced: kept");
            require(helper, replaced.getItem(0).getCount() == 7, name + " replaced: count");
            require(helper, lying(helper, Items.COBBLESTONE) == 0, name + " replaced: nothing");

            load(helper, block, new ItemStack(Items.COBBLESTONE, 5));
            try (Subscription s =
                    hooks.preDispense().subscribe(e -> helper.setBlock(AT, Blocks.AIR))) {
                trigger(helper);
            }
            require(
                    helper,
                    lying(helper, Items.COBBLESTONE) == 5,
                    name + " removed: only its own drop: " + lying(helper, Items.COBBLESTONE));
            sweep(helper);
        }
        require(
                helper,
                MixinAudit.isApplied("DropperMachineMixin"),
                "DropperMachineMixin not applied");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "eris_dispense_events")
    public static void anEmptyMachineAsksAboutItsClick(GameTestHelper helper) {
        MachineBlockHooks hooks = machines(helper);
        for (Block block : List.of(Blocks.DISPENSER, Blocks.DROPPER)) {
            load(helper, block, ItemStack.EMPTY);
            List<FailedDispense> asked = new ArrayList<>();
            try (Subscription s =
                    hooks.failedDispense()
                            .subscribe(e -> {
                                asked.add(e);
                                e.effect(false);
                            })) {
                trigger(helper);
            }
            require(helper, asked.size() == 1, block.getDescriptionId() + " asked " + asked.size());
        }
        helper.succeed();
    }

    /** What stands in front of a dressing dispense, and how to see what it wears. */
    private interface Wearer {
        Entity spawn(GameTestHelper helper);
    }

    private record Case(
            Item item, Wearer target, java.util.function.Function<Entity, ItemStack> worn) {}

    private static <T extends Entity> T still(GameTestHelper helper, EntityType<T> type) {
        T entity = helper.spawn(type, FRONT);
        if (entity instanceof net.minecraft.world.entity.Mob mob) {
            mob.setNoAi(true);
        }
        return entity;
    }

    private static List<Case> cases() {
        return List.of(
                new Case(
                        Items.IRON_CHESTPLATE,
                        helper -> still(helper, EntityType.ARMOR_STAND),
                        e -> ((ArmorStand) e).getItemBySlot(EquipmentSlot.CHEST)),
                new Case(
                        Items.ZOMBIE_HEAD,
                        helper -> still(helper, EntityType.ARMOR_STAND),
                        e -> ((ArmorStand) e).getItemBySlot(EquipmentSlot.HEAD)),
                new Case(
                        Items.CARVED_PUMPKIN,
                        helper -> still(helper, EntityType.ARMOR_STAND),
                        e -> ((ArmorStand) e).getItemBySlot(EquipmentSlot.HEAD)),
                new Case(
                        Items.WITHER_SKELETON_SKULL,
                        helper -> still(helper, EntityType.ARMOR_STAND),
                        e -> ((ArmorStand) e).getItemBySlot(EquipmentSlot.HEAD)),
                new Case(
                        Items.SADDLE,
                        helper -> still(helper, EntityType.PIG),
                        e ->
                                ((net.minecraft.world.entity.animal.Pig) e).isSaddled()
                                        ? new ItemStack(Items.SADDLE)
                                        : ItemStack.EMPTY),
                new Case(
                        Items.IRON_HORSE_ARMOR,
                        helper -> {
                            var horse = still(helper, EntityType.HORSE);
                            horse.setTamed(true);
                            return horse;
                        },
                        e ->
                                ((net.minecraft.world.entity.animal.horse.Horse) e)
                                        .getBodyArmorItem()),
                new Case(
                        Items.CHEST,
                        helper -> {
                            var donkey = still(helper, EntityType.DONKEY);
                            donkey.setTamed(true);
                            return donkey;
                        },
                        e ->
                                ((net.minecraft.world.entity.animal.horse.Donkey) e).hasChest()
                                        ? new ItemStack(Items.CHEST)
                                        : ItemStack.EMPTY));
    }

    /** Accept, cancel and a removed block for every dressing behaviour, one event each time. */
    @GameTest(template = "empty", batch = "eris_dispense_events")
    public static void armourAsksOnceAndKeepsTheItemWhenRefused(GameTestHelper helper) {
        MachineBlockHooks hooks = machines(helper);
        var blocks = PluginService.bridge().blocks().hooks();
        for (Case test : cases()) {
            String name = test.item().toString();
            for (String answer : List.of("accept", "cancel", "removed", "replaced")) {
                sweep(helper);
                String what = name + " " + answer;
                DispenserBlockEntity entity =
                        load(helper, Blocks.DISPENSER, new ItemStack(test.item(), 1));
                Entity target = test.target().spawn(helper);
                List<DispenseArmor> asked = new ArrayList<>();
                List<BlockDispense> plain = new ArrayList<>();
                try (Subscription generic = blocks.dispense().subscribe(plain::add);
                        Subscription armor =
                                hooks.dispenseArmor()
                                        .subscribe(e -> {
                                            asked.add(e);
                                            switch (answer) {
                                                case "cancel" -> e.cancelled(true);
                                                case "removed" -> helper.setBlock(AT, Blocks.AIR);
                                                case "replaced" ->
                                                        entity.setItem(
                                                                0, new ItemStack(Items.DIRT, 3));
                                                default -> {}
                                            }
                                        })) {
                    trigger(helper);
                }
                require(helper, asked.size() == 1, what + " armour events: " + asked.size());
                require(helper, plain.isEmpty(), what + " plain events: " + plain.size());
                int worn = test.worn().apply(target).getCount();
                int kept =
                        entity.getItem(0).is(test.item()) && !entity.isRemoved()
                                ? entity.getItem(0).getCount()
                                : 0;
                int out = lying(helper, test.item());
                String counts = what + " worn " + worn + " kept " + kept + " lying " + out;
                switch (answer) {
                    case "accept" -> require(helper, worn == 1 && kept == 0 && out == 0, counts);
                    case "cancel" -> require(helper, worn == 0 && kept == 1 && out == 0, counts);
                    case "removed" -> require(helper, worn == 0 && out == 1, counts);
                    default ->
                            require(
                                    helper,
                                    worn == 0
                                            && out == 0
                                            && entity.getItem(0).is(Items.DIRT)
                                            && entity.getItem(0).getCount() == 3,
                                    counts);
                }
            }
        }
        sweep(helper);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "eris_dispense_events")
    public static void anEditedPieceIsWornAndTheDispenserKeepsItsOwn(GameTestHelper helper) {
        MachineBlockHooks hooks = machines(helper);
        sweep(helper);
        // Another worn item goes on the target; an item with a behaviour of its own runs that.
        for (Item edited : List.of(Items.DIAMOND_CHESTPLATE, Items.COBBLESTONE)) {
            DispenserBlockEntity entity =
                    load(helper, Blocks.DISPENSER, new ItemStack(Items.IRON_CHESTPLATE));
            ArmorStand stand = still(helper, EntityType.ARMOR_STAND);
            AtomicCounter asked = new AtomicCounter();
            try (Subscription s =
                    hooks.dispenseArmor()
                            .subscribe(e -> {
                                asked.count++;
                                e.item(snapshot(edited, 1));
                            })) {
                trigger(helper);
            }
            require(helper, asked.count == 1, "asked " + asked.count);
            require(helper, entity.getItem(0).is(Items.IRON_CHESTPLATE), "the dispenser keeps it");
            ItemStack worn = stand.getItemBySlot(EquipmentSlot.CHEST);
            if (edited == Items.DIAMOND_CHESTPLATE) {
                require(helper, worn.is(edited), "the stand wears " + worn);
                require(helper, lying(helper, edited) == 0, "nothing is dropped");
            } else {
                require(helper, worn.isEmpty(), "the stand wears " + worn);
                require(helper, lying(helper, edited) == 1, "the other behaviour drops it");
            }
            sweep(helper);
        }
        helper.succeed();
    }

    /** A handler that dresses the target itself keeps its piece; the dispenser keeps its own. */
    @GameTest(template = "empty", batch = "eris_dispense_events")
    public static void aTargetDressedByTheHandlerIsNotDressedAgain(GameTestHelper helper) {
        MachineBlockHooks hooks = machines(helper);
        for (Item item : List.of(Items.IRON_HELMET, Items.CARVED_PUMPKIN)) {
            sweep(helper);
            DispenserBlockEntity entity = load(helper, Blocks.DISPENSER, new ItemStack(item));
            ArmorStand stand = still(helper, EntityType.ARMOR_STAND);
            try (Subscription s =
                    hooks.dispenseArmor()
                            .subscribe(e ->
                                    stand.setItemSlot(
                                            EquipmentSlot.HEAD,
                                            new ItemStack(Items.GOLDEN_HELMET)))) {
                trigger(helper);
            }
            require(
                    helper,
                    stand.getItemBySlot(EquipmentSlot.HEAD).is(Items.GOLDEN_HELMET),
                    "the handler's piece stays");
            require(helper, entity.getItem(0).is(item), "the dispenser keeps its own");
            require(helper, lying(helper, item) == 0, "nothing is dropped");
        }
        // A handler that triggers the same dispenser is not asked again from inside.
        sweep(helper);
        DispenserBlockEntity entity =
                load(helper, Blocks.DISPENSER, new ItemStack(Items.CARVED_PUMPKIN, 3));
        ArmorStand stand = still(helper, EntityType.ARMOR_STAND);
        AtomicCounter asked = new AtomicCounter();
        try (Subscription s =
                hooks.dispenseArmor()
                        .subscribe(e -> {
                            asked.count++;
                            trigger(helper);
                        })) {
            trigger(helper);
        }
        require(helper, asked.count == 1, "asked " + asked.count);
        require(helper, entity.getItem(0).getCount() == 2, "one piece left the dispenser");
        require(
                helper,
                stand.getItemBySlot(EquipmentSlot.HEAD).getCount() == 1,
                "the stand wears one");
        sweep(helper);
        helper.succeed();
    }

    /** NeoForge moves a dropper's item into a container by itself: asked before that. */
    @GameTest(template = "empty", batch = "eris_dispense_events")
    public static void aDropperFacingAChestAsksBeforeItMoves(GameTestHelper helper) {
        MachineBlockHooks hooks = machines(helper);
        for (boolean cancel : List.of(true, false)) {
            helper.setBlock(FRONT, Blocks.AIR);
            DispenserBlockEntity entity =
                    load(helper, Blocks.DROPPER, new ItemStack(Items.COBBLESTONE, 5));
            helper.setBlock(FRONT, Blocks.CHEST);
            net.minecraft.world.level.block.entity.ChestBlockEntity chest =
                    helper.getBlockEntity(FRONT);
            try (Subscription s = hooks.preDispense().subscribe(e -> e.cancelled(cancel))) {
                trigger(helper);
            }
            int moved = chest.countItem(Items.COBBLESTONE);
            require(
                    helper,
                    entity.getItem(0).getCount() == (cancel ? 5 : 4) && moved == (cancel ? 0 : 1),
                    "cancel " + cancel + ": kept " + entity.getItem(0).getCount() + " " + moved);
            chest.clearContent();
        }
        helper.setBlock(FRONT, Blocks.AIR);
        sweep(helper);
        helper.succeed();
    }

    private static final class AtomicCounter {
        int count;
    }

    @GameTest(template = "empty", batch = "eris_dispense_events")
    public static void brushingAnArmadilloAsksAsArmourDoes(GameTestHelper helper) {
        MachineBlockHooks hooks = machines(helper);
        sweep(helper);
        DispenserBlockEntity entity = load(helper, Blocks.DISPENSER, new ItemStack(Items.BRUSH));
        still(helper, EntityType.ARMADILLO);
        try (Subscription s = hooks.dispenseArmor().subscribe(e -> e.cancelled(true))) {
            trigger(helper);
        }
        require(helper, lying(helper, Items.ARMADILLO_SCUTE) == 0, "cancelled: no scute");
        require(helper, entity.getItem(0).getDamageValue() == 0, "cancelled: no wear");
        try (Subscription s = hooks.dispenseArmor().subscribe(e -> {})) {
            trigger(helper);
        }
        require(helper, lying(helper, Items.ARMADILLO_SCUTE) == 1, "accepted: one scute");
        require(helper, entity.getItem(0).getDamageValue() == 16, "accepted: worn by 16");
        sweep(helper);
        helper.succeed();
    }

    /**
     * Without a target the plain event fires and the armour one does not; a mod's behaviour too.
     */
    @GameTest(template = "empty", batch = "eris_dispense_events")
    public static void onlyADressingDispenseAsksAboutArmour(GameTestHelper helper) {
        MachineBlockHooks hooks = machines(helper);
        var blocks = PluginService.bridge().blocks().hooks();
        sweep(helper);
        DispenserBlockEntity entity =
                load(helper, Blocks.DISPENSER, new ItemStack(Items.IRON_CHESTPLATE));
        List<Object> armor = new ArrayList<>();
        List<Object> plain = new ArrayList<>();
        List<Object> mod = new ArrayList<>();
        try (Subscription generic = blocks.dispense().subscribe(plain::add);
                Subscription worn = hooks.dispenseArmor().subscribe(armor::add)) {
            trigger(helper);
            require(helper, plain.size() == 1 && armor.isEmpty(), "no target: " + plain.size());
            require(helper, lying(helper, Items.IRON_CHESTPLATE) == 1, "no target: dropped");
            DefaultDispenseItemBehavior own =
                    new DefaultDispenseItemBehavior() {
                        @Override
                        protected ItemStack execute(BlockSource source, ItemStack stack) {
                            mod.add(stack);
                            stack.shrink(1);
                            return stack;
                        }
                    };
            var before = DispenserBlock.DISPENSER_REGISTRY.get(Items.NETHER_STAR);
            DispenserBlock.registerBehavior(Items.NETHER_STAR, own);
            try {
                entity.setItem(0, new ItemStack(Items.NETHER_STAR, 2));
                still(helper, EntityType.ARMOR_STAND);
                trigger(helper);
            } finally {
                DispenserBlock.registerBehavior(Items.NETHER_STAR, before);
            }
        }
        require(helper, mod.size() == 1 && armor.isEmpty(), "the mod's behaviour ran as it is");
        require(helper, plain.size() == 2, "plain events " + plain.size());
        require(helper, entity.getItem(0).getCount() == 1, "the mod's behaviour took one");
        sweep(helper);
        helper.succeed();
    }

    // ---- loot ------------------------------------------------------------------------------

    private static ResourceKey<LootTable> table(String path) {
        return ResourceKey.create(
                Registries.LOOT_TABLE, ResourceLocation.withDefaultNamespace(path));
    }

    @GameTest(template = "empty", batch = "eris_dispense_events")
    public static void aTrialSpawnerAsksAboutItsLoot(GameTestHelper helper) {
        MachineBlockHooks hooks = machines(helper);
        sweep(helper);
        BlockPos pos = helper.absolutePos(AT);
        var key = table("spawners/trial_chamber/key");
        Runnable eject =
                () ->
                        ((TrialSpawnerBlockEntity) helper.getBlockEntity(AT))
                                .getTrialSpawner()
                                .ejectReward(helper.getLevel(), pos, key);
        helper.setBlock(AT, Blocks.TRIAL_SPAWNER);
        List<DispenseLoot> asked = new ArrayList<>();
        try (Subscription s = hooks.dispenseLoot().subscribe(asked::add)) {
            eject.run();
        }
        require(helper, asked.size() == 1 && asked.get(0).player().isEmpty(), "asked once");
        require(helper, lying(helper, Items.TRIAL_KEY) == 1, "accept: the key");
        sweep(helper);
        try (Subscription s = hooks.dispenseLoot().subscribe(e -> e.cancelled(true))) {
            eject.run();
        }
        require(helper, lying(helper, Items.TRIAL_KEY) == 0, "cancel: nothing");
        try (Subscription s =
                hooks.dispenseLoot().subscribe(e -> e.items(List.of(snapshot(Items.DIAMOND, 3))))) {
            eject.run();
        }
        require(helper, lying(helper, Items.DIAMOND) == 3, "edit: the plugin's items");
        require(helper, lying(helper, Items.TRIAL_KEY) == 0, "edit: not the rolled ones");
        sweep(helper);
        try (Subscription s =
                hooks.dispenseLoot().subscribe(e -> helper.setBlock(AT, Blocks.AIR))) {
            eject.run();
        }
        require(helper, lying(helper, Items.TRIAL_KEY) == 0, "removed: nothing");
        helper.succeed();
    }

    private static CompoundTag vaultData(GameTestHelper helper) {
        VaultBlockEntity vault = helper.getBlockEntity(AT);
        return vault.saveWithoutMetadata(helper.getLevel().registryAccess())
                .getCompound("server_data");
    }

    /** A vault that takes a key, in a player's hand, with two keys. */
    private static Player keyHolder(GameTestHelper helper) {
        helper.setBlock(AT, Blocks.AIR);
        helper.setBlock(
                AT, Blocks.VAULT.defaultBlockState().setValue(VaultBlock.STATE, VaultState.ACTIVE));
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.TRIAL_KEY, 2));
        return player;
    }

    private static void insert(GameTestHelper helper, Player player) {
        BlockPos pos = helper.absolutePos(AT);
        helper.getLevel()
                .getBlockState(pos)
                .useItemOn(
                        player.getMainHandItem(),
                        helper.getLevel(),
                        player,
                        InteractionHand.MAIN_HAND,
                        new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false));
    }

    @GameTest(template = "empty", batch = "eris_dispense_events")
    public static void aVaultKeepsTheKeyWhenRefused(GameTestHelper helper) {
        MachineBlockHooks hooks = machines(helper);
        for (String answer :
                List.of("accept", "cancel", "edit", "huge", "empty", "removed", "stolen")) {
            Player player = keyHolder(helper);
            List<DispenseLoot> asked = new ArrayList<>();
            Consumer<DispenseLoot> handler =
                    e -> {
                        asked.add(e);
                        switch (answer) {
                            case "cancel" -> e.cancelled(true);
                            case "edit" -> e.items(List.of(snapshot(Items.DIAMOND, 3)));
                            case "huge" -> e.items(List.of(snapshot(Items.DIAMOND, 128)));
                            case "empty" -> e.items(List.of());
                            case "removed" -> helper.setBlock(AT, Blocks.AIR);
                            case "stolen" ->
                                    player.setItemInHand(
                                            InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                            default -> {}
                        }
                    };
            try (Subscription s = hooks.dispenseLoot().subscribe(handler)) {
                insert(helper, player);
            }
            require(helper, asked.size() == 1, answer + " asked " + asked.size());
            int keys = player.getMainHandItem().getCount();
            if (answer.equals("removed")) {
                require(helper, keys == 2, answer + " keys " + keys);
                helper.assertBlockPresent(Blocks.AIR, AT);
                continue;
            }
            CompoundTag data = vaultData(helper);
            ListTag items = data.getList("items_to_eject", 10);
            boolean rewarded = data.getList("rewarded_players", 11).size() == 1;
            String seen = answer + " keys " + keys + " items " + items + " rewarded " + rewarded;
            switch (answer) {
                case "accept" -> require(helper, keys == 1 && !items.isEmpty() && rewarded, seen);
                // Over 99 cannot be saved: split.
                case "huge" -> require(helper, keys == 1 && items.size() == 2, seen);
                case "edit" ->
                        require(
                                helper,
                                keys == 1
                                        && rewarded
                                        && items.size() == 1
                                        && items.getCompound(0)
                                                .getString("id")
                                                .equals("minecraft:diamond")
                                        && items.getCompound(0).getInt("count") == 3,
                                seen);
                // As on Paper, an emptied list still costs the key.
                case "empty" -> require(helper, keys == 1 && items.isEmpty() && rewarded, seen);
                case "stolen" -> require(helper, keys == 0 && items.isEmpty() && !rewarded, seen);
                default -> require(helper, keys == 2 && items.isEmpty() && !rewarded, seen);
            }
        }
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 200, batch = "eris_vault_display")
    public static void aVaultAsksAboutWhatItShows(GameTestHelper helper) {
        MachineBlockHooks hooks = machines(helper);
        BlockPos pos = helper.absolutePos(AT);
        var player = helper.makeMockServerPlayerInLevel();
        player.setGameMode(GameType.SURVIVAL);
        player.teleportTo(pos.getX() + 1.5, pos.getY(), pos.getZ() + 0.5);
        helper.setBlock(
                AT, Blocks.VAULT.defaultBlockState().setValue(VaultBlock.STATE, VaultState.ACTIVE));
        String[] answer = {"edit"};
        List<String> asked = new ArrayList<>();
        Subscription subscription =
                hooks.vaultDisplay()
                        .subscribe((VaultDisplay e) -> {
                            asked.add(answer[0]);
                            if (answer[0].equals("edit")) {
                                e.item(snapshot(Items.DIAMOND, 1));
                            } else {
                                e.cancelled(true);
                            }
                        });
        helper.startSequence()
                .thenWaitUntil(() -> require(helper, !asked.isEmpty(), "never asked"))
                .thenExecute(() -> {
                    require(helper, shown(helper).equals("minecraft:diamond"), shown(helper));
                    answer[0] = "cancel";
                })
                .thenWaitUntil(() -> require(helper, asked.contains("cancel"), "not asked again"))
                .thenExecute(() -> {
                    String now = shown(helper);
                    subscription.close();
                    helper.getLevel().getServer().getPlayerList().remove(player);
                    helper.setBlock(AT, Blocks.AIR);
                    require(helper, now.equals("minecraft:diamond"), "cancelled: " + now);
                })
                .thenSucceed();
    }

    private static String shown(GameTestHelper helper) {
        VaultBlockEntity vault = helper.getBlockEntity(AT);
        return vault.getUpdateTag(helper.getLevel().registryAccess())
                .getCompound("shared_data")
                .getCompound("display_item")
                .getString("id");
    }

    // ---- blocks broken by blocks ------------------------------------------------------------

    /** A piston that pushes into a pumpkin, powered now. */
    private static void push(GameTestHelper helper) {
        for (BlockPos pos : List.of(AT, FRONT, FRONT.east(), AT.west())) {
            helper.setBlock(pos, Blocks.AIR);
        }
        sweep(helper);
        helper.setBlock(FRONT, Blocks.PUMPKIN);
        helper.setBlock(
                AT,
                Blocks.PISTON.defaultBlockState().setValue(PistonBaseBlock.FACING, Direction.EAST));
        helper.setBlock(AT.west(), Blocks.REDSTONE_BLOCK);
        // The push is a block event of the next run of the level; run it now.
        BlockPos pos = helper.absolutePos(AT);
        var state = helper.getLevel().getBlockState(pos);
        state.triggerEvent(helper.getLevel(), pos, 0, Direction.EAST.get3DDataValue());
    }

    @GameTest(template = "empty", batch = "eris_dispense_events")
    public static void aBlockBrokenByAPistonAsksAboutItsDrops(GameTestHelper helper) {
        machines(helper);
        var blocks = PluginService.bridge().blocks().hooks();
        List<BlockBreakBlock> asked = new ArrayList<>();
        try (Subscription s = blocks.breakByBlock().subscribe(asked::add)) {
            push(helper);
        }
        require(helper, asked.size() == 1, "asked " + asked.size());
        require(
                helper,
                asked.get(0).source().pos().x() == helper.absolutePos(AT).getX()
                        && asked.get(0).block().pos().x() == helper.absolutePos(FRONT).getX(),
                "block and source");
        require(helper, lying(helper, Items.PUMPKIN) == 1, "accept: the pumpkin");
        try (Subscription s =
                blocks.breakByBlock()
                        .subscribe(e -> {
                            e.items(List.of(snapshot(Items.DIAMOND, 3)));
                            e.experience(5);
                        })) {
            push(helper);
        }
        require(helper, lying(helper, Items.PUMPKIN) == 0, "edit: not the pumpkin");
        require(helper, lying(helper, Items.DIAMOND) == 3, "edit: the plugin's items");
        int experience =
                helper.getLevel().getEntitiesOfClass(ExperienceOrb.class, area(helper)).stream()
                        .mapToInt(ExperienceOrbs::total)
                        .sum();
        require(helper, experience == 5, "experience " + experience);
        try (Subscription s = blocks.breakByBlock().subscribe(e -> e.items(List.of()))) {
            push(helper);
        }
        require(helper, lying(helper, Items.PUMPKIN) == 0, "emptied: nothing");
        try (Subscription s =
                blocks.breakByBlock()
                        .subscribe(e -> {
                            helper.setBlock(FRONT, Blocks.AIR);
                            helper.setBlock(AT, Blocks.AIR);
                        })) {
            push(helper);
        }
        require(helper, lying(helper, Items.PUMPKIN) == 1, "removed: the drop still once");
        sweep(helper);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "eris_dispense_events")
    public static void aBlockWashedAwayAsksAboutItsDrops(GameTestHelper helper) {
        machines(helper);
        var blocks = PluginService.bridge().blocks().hooks();
        sweep(helper);
        List<BlockBreakBlock> asked = new ArrayList<>();
        try (Subscription s =
                blocks.breakByBlock()
                        .subscribe(e -> {
                            asked.add(e);
                            e.items(List.of(snapshot(Items.DIAMOND, 2)));
                        })) {
            for (int x = 1; x <= 4; x++) {
                helper.setBlock(new BlockPos(x, 1, 2), Blocks.STONE);
                helper.setBlock(new BlockPos(x, 2, 1), Blocks.STONE);
                helper.setBlock(new BlockPos(x, 2, 3), Blocks.STONE);
            }
            helper.setBlock(new BlockPos(1, 2, 2), Blocks.STONE);
            // A flower pops off anything but soil.
            helper.setBlock(new BlockPos(3, 1, 2), Blocks.DIRT);
            helper.setBlock(new BlockPos(3, 2, 2), Blocks.DANDELION);
            helper.setBlock(new BlockPos(2, 2, 2), Blocks.WATER);
            BlockPos water = helper.absolutePos(new BlockPos(2, 2, 2));
            helper.getLevel().getFluidState(water).tick(helper.getLevel(), water);
        }
        require(helper, asked.size() == 1, "asked " + asked.size());
        require(
                helper,
                asked.get(0).source().pos().x() == helper.absolutePos(new BlockPos(2, 2, 2)).getX(),
                "the source is the water's side");
        require(helper, lying(helper, Items.DIAMOND) == 2, "the plugin's items");
        require(helper, lying(helper, Items.DANDELION) == 0, "not the flower");
        for (int x = 1; x <= 4; x++) {
            for (int z = 1; z <= 3; z++) {
                helper.setBlock(new BlockPos(x, 2, z), Blocks.AIR);
            }
        }
        sweep(helper);
        helper.succeed();
    }

    /**
     * The whole path of a rocket a plugin sets up: the block and the redstone written through the
     * bridge, the game's own neighbour update and scheduled tick, with every dispense hook heard.
     */
    @GameTest(template = "empty", batch = "eris_dispense_events", timeoutTicks = 60)
    public static void aPluginPoweredDispenserFiresARocket(GameTestHelper helper) {
        var machines = machines(helper);
        var blocks = PluginService.bridge().blocks().hooks();
        var world = PluginService.bridge().worlds().byKey("minecraft:overworld").orElseThrow();
        sweep(helper);
        helper.setBlock(AT, Blocks.AIR);
        BlockPos at = helper.absolutePos(AT);
        BlockPos power = at.east();
        require(
                helper,
                world.setBlockState(
                        at.getX(), at.getY(), at.getZ(), "minecraft:dispenser[facing=up]", true),
                "placed");
        DispenserBlockEntity entity = helper.getBlockEntity(AT);
        entity.setItem(0, new ItemStack(Items.FIREWORK_ROCKET));
        List<BlockDispense> asked = new ArrayList<>();
        Subscription generic = blocks.dispense().subscribe(asked::add);
        Subscription pre = machines.preDispense().subscribe(e -> {});
        world.setBlockState(
                power.getX(), power.getY(), power.getZ(), "minecraft:redstone_block", true);
        helper.runAfterDelay(
                8,
                () -> {
                    generic.close();
                    pre.close();
                    boolean fired =
                            !helper.getLevel()
                                    .getEntitiesOfClass(
                                            net.minecraft.world.entity.projectile
                                                    .FireworkRocketEntity.class,
                                            new AABB(at).inflate(40))
                                    .isEmpty();
                    String state =
                            "state "
                                    + helper.getBlockState(AT)
                                    + " holds "
                                    + entity.getItem(0)
                                    + " asked "
                                    + asked.size()
                                    + " rocket "
                                    + fired;
                    helper.setBlock(AT.east(), Blocks.AIR);
                    helper.setBlock(AT, Blocks.AIR);
                    require(helper, entity.getItem(0).isEmpty() && fired, state);
                    require(helper, asked.size() == 1, state);
                    helper.succeed();
                });
    }
}
