// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.Brew;
import dev.brms.eris.bridge.BrewFuel;
import dev.brms.eris.bridge.CookingKind;
import dev.brms.eris.bridge.FurnaceBurn;
import dev.brms.eris.bridge.FurnaceExtract;
import dev.brms.eris.bridge.FurnaceHooks;
import dev.brms.eris.bridge.FurnaceSmelt;
import dev.brms.eris.bridge.FurnaceStart;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.FurnaceMixinSupport;
import dev.brms.eris.mc1211.platform.MixinAudit;
import dev.brms.eris.mc1211.platform.PluginService;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.item.crafting.CookingBookCategory;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.SmeltingRecipe;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BrewingStandBlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.brewing.PotionBrewEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The furnace and brewing stand hooks of ADR-070 track B. The blocks are ticked by hand, so each
 * test sees a known number of ticks, and every refusal and edit is checked by counting items.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings("try") // a subscription is held open, not called
public final class FurnaceGameTests {

    private static final String BATCH = "eris_furnace";

    private FurnaceGameTests() {}

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    private static FurnaceHooks hooks(GameTestHelper helper) {
        ErisGameBridge bridge = PluginService.bridge();
        if (bridge == null) {
            helper.fail("The plugin service has no live bridge");
        }
        return bridge.inventoryHooks().furnaces();
    }

    // --- the world -----------------------------------------------------------------------

    private static BlockPos origin(GameTestHelper helper) {
        BlockPos base = helper.absolutePos(new BlockPos(2, 30, 2));
        ServerLevel level = helper.getLevel();
        for (BlockPos pos : BlockPos.betweenClosed(base.offset(-2, -2, -2), base.offset(3, 3, 2))) {
            if (level.getBlockEntity(pos) instanceof Container container) {
                container.clearContent();
            }
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), 2 | 16);
        }
        clearEntities(level, base);
        return base;
    }

    private static void clearEntities(ServerLevel level, BlockPos base) {
        for (var entity :
                level.getEntitiesOfClass(
                        net.minecraft.world.entity.Entity.class,
                        new AABB(base).inflate(8),
                        e -> !(e instanceof net.minecraft.world.entity.player.Player))) {
            entity.discard();
        }
    }

    private static <T> T place(ServerLevel level, BlockPos pos, Block block, Class<T> type) {
        level.setBlock(pos, block.defaultBlockState(), 2 | 16);
        return type.cast(level.getBlockEntity(pos));
    }

    private static AbstractFurnaceBlockEntity furnace(ServerLevel level, BlockPos pos) {
        return place(level, pos, Blocks.FURNACE, AbstractFurnaceBlockEntity.class);
    }

    private static void tick(ServerLevel level, AbstractFurnaceBlockEntity furnace) {
        BlockPos pos = furnace.getBlockPos();
        AbstractFurnaceBlockEntity.serverTick(level, pos, level.getBlockState(pos), furnace);
    }

    private static BrewingStandBlockEntity stand(ServerLevel level, BlockPos pos) {
        return place(level, pos, Blocks.BREWING_STAND, BrewingStandBlockEntity.class);
    }

    private static void tick(ServerLevel level, BrewingStandBlockEntity stand, int times) {
        BlockPos pos = stand.getBlockPos();
        for (int i = 0; i < times && !stand.isRemoved(); i++) {
            BrewingStandBlockEntity.serverTick(level, pos, level.getBlockState(pos), stand);
        }
    }

    private static int saved(ServerLevel level, BlockEntityHolder entity, String key) {
        return entity.entity().saveWithoutMetadata(level.registryAccess()).getInt(key);
    }

    private interface BlockEntityHolder {
        net.minecraft.world.level.block.entity.BlockEntity entity();
    }

    private static int burnTime(ServerLevel level, AbstractFurnaceBlockEntity furnace) {
        return saved(level, () -> furnace, "BurnTime");
    }

    private static int standFuel(ServerLevel level, BrewingStandBlockEntity stand) {
        return saved(level, () -> stand, "Fuel");
    }

    private static int lying(ServerLevel level, BlockPos base, Item item) {
        int total = 0;
        for (ItemEntity entity :
                level.getEntitiesOfClass(
                        ItemEntity.class, new AABB(base).inflate(8), e -> e.isAlive())) {
            if (entity.getItem().is(item)) {
                total += entity.getItem().getCount();
            }
        }
        return total;
    }

    private static ItemStack water() {
        return PotionContents.createItemStack(Items.POTION, Potions.WATER);
    }

    private static boolean isPotion(ItemStack stack, Object potion) {
        PotionContents contents = stack.get(DataComponents.POTION_CONTENTS);
        return contents != null && contents.potion().map(potion::equals).orElse(false);
    }

    /** A stand with three water bottles, nether wart and fuel already inside: ticks brew. */
    private static BrewingStandBlockEntity brewing(ServerLevel level, BlockPos pos) {
        BrewingStandBlockEntity stand = stand(level, pos);
        for (int i = 0; i < 3; i++) {
            stand.setItem(i, water());
        }
        stand.setItem(3, new ItemStack(Items.NETHER_WART, 4));
        stand.setItem(4, new ItemStack(Items.BLAZE_POWDER, 2));
        return stand;
    }

    // --- burn ----------------------------------------------------------------------------

    private static AbstractFurnaceBlockEntity loaded(
            ServerLevel level, BlockPos pos, ItemStack fuel) {
        AbstractFurnaceBlockEntity furnace = furnace(level, pos);
        furnace.setItem(0, new ItemStack(Items.RAW_IRON, 8));
        furnace.setItem(1, fuel);
        return furnace;
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void theFurnaceMixinsAreApplied(GameTestHelper helper) {
        for (String mixin :
                List.of(
                        "AbstractFurnaceBlockEntityMixin",
                        "BrewingStandBlockEntityMixin",
                        "BrewingStandAccess",
                        "FurnaceResultSlotMixin")) {
            require(helper, MixinAudit.isApplied(mixin), mixin + " was not applied");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aRefusedBurnConsumesNothing(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = origin(helper);
        for (boolean byZero : new boolean[] {false, true}) {
            AbstractFurnaceBlockEntity furnace = loaded(level, base, new ItemStack(Items.COAL, 3));
            List<FurnaceBurn> asked = new ArrayList<>();
            try (Subscription ignored =
                    hooks(helper)
                            .burn()
                            .subscribe(burn -> {
                                asked.add(burn);
                                if (byZero) {
                                    burn.ticks(0);
                                } else {
                                    burn.cancelled(true);
                                }
                            })) {
                tick(level, furnace);
                tick(level, furnace);
            }
            require(helper, asked.size() == 2, "asked on each tick, got " + asked.size());
            require(helper, asked.get(0).ticks() == (byZero ? 0 : 1600), "coal burns 1600");
            require(helper, furnace.getItem(1).getCount() == 3, "coal was consumed");
            require(helper, furnace.getItem(0).getCount() == 8, "input was consumed");
            require(helper, burnTime(level, furnace) == 0, "the furnace lit");
            furnace.clearContent();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aBurnMayLightAndKeepItsFuel(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = origin(helper);
        for (boolean byBurning : new boolean[] {false, true}) {
            AbstractFurnaceBlockEntity furnace =
                    loaded(level, base, new ItemStack(Items.LAVA_BUCKET));
            try (Subscription ignored =
                    hooks(helper)
                            .burn()
                            .subscribe(burn -> {
                                burn.ticks(50);
                                if (byBurning) {
                                    burn.burning(false);
                                } else {
                                    burn.consume(false);
                                }
                            })) {
                tick(level, furnace);
            }
            require(helper, burnTime(level, furnace) == 50, "lit for 50 ticks");
            require(helper, furnace.getItem(1).is(Items.LAVA_BUCKET), "the lava was used");
            furnace.clearContent();
            level.setBlock(base, Blocks.AIR.defaultBlockState(), 2 | 16);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void anAllowedBurnIsTheGamesBurn(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = origin(helper);
        AbstractFurnaceBlockEntity furnace = loaded(level, base, new ItemStack(Items.LAVA_BUCKET));
        try (Subscription ignored = hooks(helper).burn().subscribe(burn -> {})) {
            tick(level, furnace);
        }
        require(helper, furnace.getItem(1).is(Items.BUCKET), "the bucket stays");
        require(helper, burnTime(level, furnace) == 20000, "lava burns 20000");
        furnace.clearContent();

        AbstractFurnaceBlockEntity plain =
                loaded(level, base.east(2), new ItemStack(Items.COAL, 3));
        tick(level, plain);
        require(helper, plain.getItem(1).getCount() == 2, "one coal without any listener");
        require(helper, burnTime(level, plain) == 1600, "1600 without any listener");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aFuelOrInputReplacedByTheHandlerIsNotConsumed(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = origin(helper);
        record Case(int slot, ItemStack put) {}
        for (Case change :
                List.of(
                        new Case(1, new ItemStack(Items.DIAMOND, 5)),
                        new Case(1, ItemStack.EMPTY),
                        new Case(0, new ItemStack(Items.RAW_GOLD, 2)))) {
            AbstractFurnaceBlockEntity furnace =
                    loaded(level, base, new ItemStack(Items.LAVA_BUCKET));
            try (Subscription ignored =
                    hooks(helper)
                            .burn()
                            .subscribe(
                                    burn -> furnace.setItem(change.slot(), change.put().copy()))) {
                tick(level, furnace);
            }
            require(
                    helper,
                    ItemStack.matches(furnace.getItem(change.slot()), change.put()),
                    "slot " + change.slot() + " became " + furnace.getItem(change.slot()));
            require(helper, burnTime(level, furnace) == 0, "lit from a stack that was replaced");
            if (change.slot() == 0) {
                require(helper, furnace.getItem(1).is(Items.LAVA_BUCKET), "the lava was used");
            }
            furnace.clearContent();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aFurnaceBrokenByTheHandlerStaysBroken(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = origin(helper);
        AbstractFurnaceBlockEntity furnace = loaded(level, base, new ItemStack(Items.COAL, 3));
        // Lit before, so that the refused tick would write the unlit state back.
        tick(level, furnace);
        furnace.setItem(1, new ItemStack(Items.COAL, 3));
        furnace.loadWithComponents(litOnce(level, furnace), level.registryAccess());
        try (Subscription ignored =
                hooks(helper).burn().subscribe(burn -> level.destroyBlock(base, false))) {
            tick(level, furnace);
        }
        require(helper, level.getBlockState(base).isAir(), "the furnace is back");
        require(
                helper,
                lying(level, base, Items.COAL) == 3,
                "coal " + lying(level, base, Items.COAL));
        require(helper, lying(level, base, Items.RAW_IRON) == 8, "iron was lost or copied");
        helper.succeed();
    }

    private static net.minecraft.nbt.CompoundTag litOnce(
            ServerLevel level, AbstractFurnaceBlockEntity furnace) {
        var tag = furnace.saveWithoutMetadata(level.registryAccess());
        tag.putInt("BurnTime", 1);
        return tag;
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void hoppersMoveOnWithoutLossWhileBurnsAreRefused(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = origin(helper);
        AbstractFurnaceBlockEntity furnace = furnace(level, base);
        HopperBlockEntity top = place(level, base.above(), Blocks.HOPPER, HopperBlockEntity.class);
        BlockPos side = base.west();
        level.setBlock(
                side,
                Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, Direction.EAST),
                2 | 16);
        HopperBlockEntity fuel = (HopperBlockEntity) level.getBlockEntity(side);
        HopperBlockEntity bottom =
                place(level, base.below(), Blocks.HOPPER, HopperBlockEntity.class);
        top.setItem(0, new ItemStack(Items.RAW_IRON, 6));
        fuel.setItem(0, new ItemStack(Items.STICK, 16));
        int[] asked = {0};
        try (Subscription ignored =
                hooks(helper).burn().subscribe(burn -> burn.cancelled(asked[0]++ % 5 == 4))) {
            for (int i = 0; i < 2000; i++) {
                for (HopperBlockEntity hopper : List.of(top, fuel, bottom)) {
                    hopper.setCooldown(0);
                    HopperBlockEntity.pushItemsTick(
                            level, hopper.getBlockPos(), hopper.getBlockState(), hopper);
                }
                tick(level, furnace);
            }
        }
        int iron =
                top.countItem(Items.RAW_IRON)
                        + furnace.countItem(Items.RAW_IRON)
                        + furnace.countItem(Items.IRON_INGOT)
                        + bottom.countItem(Items.IRON_INGOT);
        require(helper, iron == 6, "raw iron and ingots: " + iron);
        require(helper, furnace.countItem(Items.RAW_IRON) == 0, "it never cooked");
        require(helper, asked[0] > 3, "refused " + asked[0]);
        helper.succeed();
    }

    // --- smelting ------------------------------------------------------------------------

    /** A lit furnace with eight raw iron and three coal, one of them burning after a tick. */
    private static AbstractFurnaceBlockEntity cooking(ServerLevel level, BlockPos pos) {
        return loaded(level, pos, new ItemStack(Items.COAL, 3));
    }

    private static void ticks(ServerLevel level, AbstractFurnaceBlockEntity furnace, int times) {
        for (int i = 0; i < times && !furnace.isRemoved(); i++) {
            tick(level, furnace);
        }
    }

    private static void slots(
            GameTestHelper helper,
            AbstractFurnaceBlockEntity furnace,
            String what,
            ItemStack input,
            ItemStack output) {
        require(
                helper,
                ItemStack.matches(furnace.getItem(0), input),
                what + ": input " + furnace.getItem(0));
        require(
                helper,
                ItemStack.matches(furnace.getItem(2), output),
                what + ": output " + furnace.getItem(2));
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void theStartSetsTheCookingTime(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = origin(helper);
        for (int total : new int[] {10, 0}) {
            AbstractFurnaceBlockEntity furnace = cooking(level, base);
            List<FurnaceStart> seen = new ArrayList<>();
            try (Subscription ignored =
                    hooks(helper)
                            .startSmelt()
                            .subscribe(start -> {
                                seen.add(start);
                                start.totalTicks(total);
                            })) {
                ticks(level, furnace, total == 0 ? 2 : 20);
            }
            int made = 2;
            require(helper, seen.size() == made, "asked " + seen.size());
            require(helper, seen.get(0).totalTicks() == Math.max(1, total), "clamp");
            require(helper, seen.get(0).recipe().ticks() == 200, "the recipe's time");
            slots(
                    helper,
                    furnace,
                    "total " + total,
                    new ItemStack(Items.RAW_IRON, 8 - made),
                    new ItemStack(Items.IRON_INGOT, made));
            furnace.clearContent();
            level.setBlock(base, Blocks.AIR.defaultBlockState(), 2 | 16);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void anInputReplacedAtTheStartIsNotCooked(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = origin(helper);
        AbstractFurnaceBlockEntity furnace = cooking(level, base);
        try (Subscription ignored =
                hooks(helper)
                        .startSmelt()
                        .subscribe(start -> {
                            start.totalTicks(1);
                            furnace.setItem(0, new ItemStack(Items.DIAMOND, 2));
                        })) {
            tick(level, furnace);
        }
        slots(helper, furnace, "replaced", new ItemStack(Items.DIAMOND, 2), ItemStack.EMPTY);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void theSmeltFollowsTheEvent(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = origin(helper);
        ItemStack iron = new ItemStack(Items.RAW_IRON, 8);
        ItemStack spent = new ItemStack(Items.RAW_IRON, 7);
        ItemStack none = ItemStack.EMPTY;
        record Case(
                String name,
                ItemStack before,
                Consumer<FurnaceSmelt> edit,
                ItemStack input,
                ItemStack output) {}
        for (Case one :
                List.of(
                        new Case("untouched", none, s -> {}, spent, ingots(1)),
                        new Case("cancel", none, s -> s.cancelled(true), iron, none),
                        new Case(
                                "diamonds",
                                none,
                                s -> s.result(ItemSnapshot.of("minecraft:diamond", 3)),
                                spent,
                                new ItemStack(Items.DIAMOND, 3)),
                        new Case(
                                "nothing",
                                none,
                                s -> s.result(ItemSnapshot.of(ItemSnapshot.EMPTY_KEY, 0)),
                                spent,
                                none),
                        new Case(
                                "does not stack",
                                ingots(1),
                                s -> s.result(ItemSnapshot.of("minecraft:diamond", 1)),
                                iron,
                                ingots(1)),
                        new Case(
                                "does not fit",
                                ingots(63),
                                s -> s.result(ItemSnapshot.of("minecraft:iron_ingot", 2)),
                                iron,
                                ingots(63)),
                        new Case(
                                "over the limit",
                                none,
                                s -> s.result(ItemSnapshot.of("minecraft:iron_ingot", 65)),
                                iron,
                                none))) {
            AbstractFurnaceBlockEntity furnace = cooking(level, base);
            furnace.setItem(2, one.before().copy());
            List<FurnaceSmelt> seen = new ArrayList<>();
            try (Subscription ignored =
                    hooks(helper)
                            .smelt()
                            .subscribe(smelt -> {
                                seen.add(smelt);
                                one.edit().accept(smelt);
                            })) {
                ticks(level, furnace, 200);
            }
            require(helper, seen.size() == 1, one.name() + " asked " + seen.size());
            slots(helper, furnace, one.name(), one.input(), one.output());
            // The input stays in every refused case, and then no experience may be owed.
            require(
                    helper,
                    recipesUsed(level, furnace) == (one.input() == spent ? 1 : 0),
                    one.name() + ": recipes " + recipesUsed(level, furnace));
            furnace.clearContent();
            level.setBlock(base, Blocks.AIR.defaultBlockState(), 2 | 16);
        }
        helper.succeed();
    }

    private static int recipesUsed(ServerLevel level, AbstractFurnaceBlockEntity furnace) {
        return furnace.saveWithoutMetadata(level.registryAccess())
                .getCompound("RecipesUsed")
                .size();
    }

    private static ItemStack ingots(int count) {
        return new ItemStack(Items.IRON_INGOT, count);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void slotsChangedByTheSmeltHandlerLoseNothing(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = origin(helper);
        record Case(
                String name,
                Consumer<AbstractFurnaceBlockEntity> change,
                ItemStack input,
                ItemStack output) {}
        ItemStack iron = new ItemStack(Items.RAW_IRON, 8);
        for (Case one :
                List.of(
                        new Case(
                                "output filled",
                                f -> f.setItem(2, new ItemStack(Items.DIRT, 4)),
                                iron,
                                new ItemStack(Items.DIRT, 4)),
                        new Case(
                                "input replaced",
                                f -> f.setItem(0, new ItemStack(Items.DIAMOND, 5)),
                                new ItemStack(Items.DIAMOND, 5),
                                ItemStack.EMPTY),
                        new Case(
                                "input removed",
                                f -> f.setItem(0, ItemStack.EMPTY),
                                ItemStack.EMPTY,
                                ItemStack.EMPTY),
                        new Case(
                                "reloaded",
                                f ->
                                        f.loadWithComponents(
                                                f.saveWithoutMetadata(level.registryAccess()),
                                                level.registryAccess()),
                                iron,
                                ItemStack.EMPTY),
                        new Case(
                                "reloaded with a result",
                                f ->
                                        f.loadWithComponents(
                                                f.saveWithoutMetadata(level.registryAccess()),
                                                level.registryAccess()),
                                iron,
                                ItemStack.EMPTY))) {
            AbstractFurnaceBlockEntity furnace = cooking(level, base);
            try (Subscription ignored =
                    hooks(helper)
                            .smelt()
                            .subscribe(s -> {
                                one.change().accept(furnace);
                                if (one.name().endsWith("with a result")) {
                                    s.result(ItemSnapshot.of("minecraft:diamond", 1));
                                }
                            })) {
                ticks(level, furnace, 200);
            }
            slots(helper, furnace, one.name(), one.input(), one.output());
            require(helper, recipesUsed(level, furnace) == 0, one.name() + ": experience owed");
            require(helper, ItemStack.EMPTY.getCount() == 0, "the empty stack was shrunk");
            furnace.clearContent();
            level.setBlock(base, Blocks.AIR.defaultBlockState(), 2 | 16);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aFurnaceBrokenWhileSmeltingStaysBroken(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = origin(helper);
        for (boolean atStart : new boolean[] {true, false}) {
            AbstractFurnaceBlockEntity furnace = cooking(level, base);
            Subscription[] held = new Subscription[1];
            Runnable destroy =
                    () -> {
                        held[0].close();
                        level.destroyBlock(base, false);
                    };
            held[0] =
                    atStart
                            ? hooks(helper).startSmelt().subscribe(start -> destroy.run())
                            : hooks(helper).smelt().subscribe(smelt -> destroy.run());
            ticks(level, furnace, 200);
            require(helper, level.getBlockState(base).isAir(), "the furnace is back " + atStart);
            require(helper, lying(level, base, Items.RAW_IRON) == 8, "iron " + atStart);
            require(helper, lying(level, base, Items.COAL) == 2, "coal " + atStart);
            require(helper, lying(level, base, Items.IRON_INGOT) == 0, "ingot " + atStart);
            clearEntities(level, base);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aModsCookingRecipeIsDescribed(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        SmeltingRecipe mods =
                new SmeltingRecipe(
                        "mods",
                        CookingBookCategory.MISC,
                        Ingredient.of(Items.DIRT),
                        new ItemStack(Items.DIAMOND, 2),
                        1.5f,
                        5) {};
        var id = ResourceLocation.fromNamespaceAndPath("erismod", "dirt");
        var info =
                McCookingRecipes.info(
                        PluginService.bridge(),
                        level,
                        new RecipeHolder<>(id, mods),
                        new ItemStack(Items.DIRT));
        require(helper, info != null && info.key().equals("erismod:dirt"), "key");
        require(helper, info.kind() == CookingKind.FURNACE, "kind " + info.kind());
        require(helper, info.result().count() == 2 && info.ticks() == 5, "result and time");
        require(helper, info.input().choices().size() == 1 && !info.input().exact(), "input");
        helper.succeed();
    }

    /** A result the game refuses to build: its codec takes no level above 255. */
    private static ItemSnapshot unbuildable() {
        return new ItemSnapshot(
                "minecraft:diamond_sword",
                1,
                java.util.Map.of(
                        "minecraft:enchantments", "{levels:{\"minecraft:sharpness\":1000}}"),
                java.util.Set.of(),
                null);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aResultThatCannotBeBuiltRefusesTheSmelt(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = origin(helper);
        for (String change : List.of("output filled", "reloaded")) {
            AbstractFurnaceBlockEntity furnace = cooking(level, base);
            try (Subscription ignored =
                    hooks(helper)
                            .smelt()
                            .subscribe(s -> {
                                s.result(unbuildable());
                                if (change.equals("output filled")) {
                                    furnace.setItem(2, new ItemStack(Items.DIRT, 4));
                                } else {
                                    furnace.loadWithComponents(
                                            furnace.saveWithoutMetadata(level.registryAccess()),
                                            level.registryAccess());
                                }
                            })) {
                ticks(level, furnace, 200);
            }
            slots(
                    helper,
                    furnace,
                    change,
                    new ItemStack(Items.RAW_IRON, 8),
                    change.equals("reloaded") ? ItemStack.EMPTY : new ItemStack(Items.DIRT, 4));
            require(helper, recipesUsed(level, furnace) == 0, change + ": experience owed");
            furnace.clearContent();
            level.setBlock(base, Blocks.AIR.defaultBlockState(), 2 | 16);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aResultThatCannotBeBuiltRefusesTheBrew(GameTestHelper helper) {
        brewWith(
                helper,
                brew -> brew.results().set(0, unbuildable()),
                stand -> {
                    for (int i = 0; i < 3; i++) {
                        require(
                                helper,
                                isPotion(stand.getItem(i), Potions.WATER),
                                "bottle " + stand.getItem(i));
                    }
                    require(helper, stand.getItem(3).getCount() == 4, "wart " + stand.getItem(3));
                });
    }

    // --- extract -------------------------------------------------------------------------

    private static AbstractFurnaceBlockEntity cooked(
            GameTestHelper helper, BlockPos pos, int times) {
        ServerLevel level = helper.getLevel();
        AbstractFurnaceBlockEntity furnace = furnace(level, pos);
        furnace.setItem(2, new ItemStack(Items.IRON_INGOT, 8));
        var recipe =
                level.getRecipeManager()
                        .byKey(
                                ResourceLocation.withDefaultNamespace(
                                        "iron_ingot_from_smelting_raw_iron"))
                        .orElseThrow();
        for (int i = 0; i < times; i++) {
            furnace.setRecipeUsed(recipe);
        }
        return furnace;
    }

    private static int orbs(ServerLevel level, BlockPos base) {
        int total = 0;
        for (ExperienceOrb orb :
                level.getEntitiesOfClass(ExperienceOrb.class, new AABB(base).inflate(12))) {
            total += ExperienceOrbs.total(orb);
        }
        return total;
    }

    private static void eachTake(
            GameTestHelper helper, Consumer<FurnaceExtract> handler, ExtractCheck check) {
        ServerLevel level = helper.getLevel();
        BlockPos base = origin(helper);
        record Take(String name, int button, ClickType type, int amount) {}
        for (Take take :
                List.of(
                        new Take("click", 0, ClickType.PICKUP, 8),
                        new Take("right click", 1, ClickType.PICKUP, 4),
                        new Take("shift click", 0, ClickType.QUICK_MOVE, 8),
                        new Take("number key", 0, ClickType.SWAP, 0),
                        new Take("drop one", 0, ClickType.THROW, 1),
                        new Take("drop all", 1, ClickType.THROW, 8))) {
            AbstractFurnaceBlockEntity furnace = cooked(helper, base, 10);
            ServerPlayer player = InventoryViewGameTests.mockPlayer(helper);
            var at = base.south().getBottomCenter();
            player.moveTo(at.x, at.y, at.z);
            List<FurnaceExtract> seen = new ArrayList<>();
            try (Subscription ignored =
                    hooks(helper)
                            .extract()
                            .subscribe(extract -> {
                                seen.add(extract);
                                handler.accept(extract);
                            })) {
                player.openMenu(furnace);
                player.containerMenu.clicked(2, take.button(), take.type(), player);
                player.closeContainer();
                check.check(take.name(), take.amount(), seen, orbs(level, base));
            } finally {
                InventoryViewGameTests.removePlayer(helper, player);
                furnace.clearContent();
                level.setBlock(base, Blocks.AIR.defaultBlockState(), 2 | 16);
                clearEntities(level, base);
            }
        }
    }

    private interface ExtractCheck {
        void check(String name, int amount, List<FurnaceExtract> seen, int orbs);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void theExtractNamesTheTakeAndItsExperienceIsAwarded(GameTestHelper helper) {
        eachTake(
                helper,
                extract -> extract.experience(3),
                (name, amount, seen, orbs) -> {
                    if (amount == 0) {
                        // As Paper: a take of no items is no FurnaceExtractEvent.
                        require(helper, seen.isEmpty(), name + " fired");
                        require(helper, orbs == 7, name + " orbs " + orbs);
                        return;
                    }
                    require(helper, seen.size() == 1, name + " fired " + seen.size());
                    FurnaceExtract extract = seen.get(0);
                    require(helper, extract.amount() == amount, name + " " + extract.amount());
                    require(helper, orbs == 3, name + " orbs " + orbs);
                });
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aBrokenFurnaceIsNoExtract(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = origin(helper);
        cooked(helper, base, 10);
        List<FurnaceExtract> seen = new ArrayList<>();
        try (Subscription ignored = hooks(helper).extract().subscribe(seen::add)) {
            level.destroyBlock(base, false);
        }
        require(helper, seen.isEmpty(), "fired for a broken furnace");
        require(helper, orbs(level, base) == 7, "orbs " + orbs(level, base));
        require(helper, lying(level, base, Items.IRON_INGOT) == 8, "ingots");
        clearEntities(level, base);
        helper.succeed();
    }

    // --- brewing fuel --------------------------------------------------------------------

    @GameTest(template = "empty", batch = BATCH)
    public static void theBrewingFuelFollowsTheEvent(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = origin(helper);
        record Case(String name, Consumer<BrewFuel> edit, int fuel, int powder) {}
        for (Case one :
                List.of(
                        new Case("untouched", f -> {}, 20, 2),
                        new Case("cancel", f -> f.cancelled(true), 0, 3),
                        new Case("power 0", f -> f.power(0), 0, 3),
                        new Case("power 5", f -> f.power(5), 5, 2),
                        new Case("kept", f -> f.consume(false), 20, 3))) {
            BrewingStandBlockEntity stand = stand(level, base);
            stand.setItem(4, new ItemStack(Items.BLAZE_POWDER, 3));
            try (Subscription ignored = hooks(helper).brewFuel().subscribe(one.edit())) {
                tick(level, stand, 1);
            }
            require(
                    helper,
                    standFuel(level, stand) == one.fuel(),
                    one.name() + " fuel " + standFuel(level, stand));
            require(
                    helper,
                    stand.getItem(4).getCount() == one.powder(),
                    one.name() + " powder " + stand.getItem(4));
            stand.clearContent();
            level.setBlock(base, Blocks.AIR.defaultBlockState(), 2 | 16);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aPowderReplacedOrAStandBrokenByTheHandler(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = origin(helper);
        BrewingStandBlockEntity stand = stand(level, base);
        stand.setItem(4, new ItemStack(Items.BLAZE_POWDER, 3));
        try (Subscription ignored =
                hooks(helper)
                        .brewFuel()
                        .subscribe(f -> stand.setItem(4, new ItemStack(Items.DIAMOND, 2)))) {
            tick(level, stand, 1);
        }
        require(helper, standFuel(level, stand) == 0, "fuel from a replaced stack");
        require(helper, stand.getItem(4).getCount() == 2, "the new stack was shrunk");
        stand.setItem(4, new ItemStack(Items.BLAZE_POWDER, 3));
        stand.setItem(0, water());
        // One bottle in the block state, so that the tick after the break would write it.
        try (Subscription ignored =
                hooks(helper).brewFuel().subscribe(f -> level.destroyBlock(base, false))) {
            tick(level, stand, 1);
        }
        require(helper, level.getBlockState(base).isAir(), "the stand is back");
        require(helper, lying(level, base, Items.BLAZE_POWDER) == 3, "powder");
        require(helper, lying(level, base, Items.POTION) == 1, "bottle");
        clearEntities(level, base);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void theFuelLevelIsTheGamesUnlessAPluginChangesIt(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BrewingStandBlockEntity stand = stand(level, origin(helper));
        ItemStack powder = new ItemStack(Items.BLAZE_POWDER);
        stand.setItem(4, powder);
        FurnaceMixinSupport.takeFuel(stand, powder);
        require(helper, FurnaceMixinSupport.fuelPower(40) == 40, "a mod's level, no plugin");
        try (Subscription ignored = hooks(helper).brewFuel().subscribe(f -> {})) {
            FurnaceMixinSupport.takeFuel(stand, powder);
            require(helper, FurnaceMixinSupport.fuelPower(40) == 40, "a mod's level, untouched");
        }
        try (Subscription ignored = hooks(helper).brewFuel().subscribe(f -> f.power(5))) {
            FurnaceMixinSupport.takeFuel(stand, powder);
            require(helper, FurnaceMixinSupport.fuelPower(40) == 5, "the plugin's level");
        }
        stand.clearContent();
        helper.succeed();
    }

    // --- brew ----------------------------------------------------------------------------

    private static void brewWith(GameTestHelper helper, Consumer<Brew> handler, BrewCheck check) {
        ServerLevel level = helper.getLevel();
        BlockPos base = origin(helper);
        BrewingStandBlockEntity stand = brewing(level, base);
        List<Brew> seen = new ArrayList<>();
        try (Subscription ignored =
                hooks(helper)
                        .brew()
                        .subscribe(brew -> {
                            seen.add(brew);
                            handler.accept(brew);
                        })) {
            // One tick takes the fuel and starts, 400 count down.
            tick(level, stand, 401);
        }
        require(helper, seen.size() == 1, "brewed " + seen.size() + " times");
        require(helper, seen.get(0).fuel() == 19, "fuel level " + seen.get(0).fuel());
        check.check(stand);
        stand.clearContent();
        level.setBlock(base, Blocks.AIR.defaultBlockState(), 2 | 16);
        clearEntities(level, base);
        helper.succeed();
    }

    private interface BrewCheck {
        void check(BrewingStandBlockEntity stand);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aCancelledBrewTakesNothing(GameTestHelper helper) {
        brewWith(
                helper,
                brew -> brew.cancelled(true),
                stand -> {
                    for (int i = 0; i < 3; i++) {
                        require(
                                helper,
                                isPotion(stand.getItem(i), Potions.WATER),
                                "bottle " + stand.getItem(i));
                    }
                    require(helper, stand.getItem(3).getCount() == 4, "wart " + stand.getItem(3));
                });
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void anEditedResultReplacesOnlyItsPlace(GameTestHelper helper) {
        brewWith(
                helper,
                brew -> {
                    ItemSnapshot was = brew.results().get(1);
                    brew.results().set(1, ItemSnapshot.of("minecraft:diamond", 3));
                    brew.results().set(2, ItemSnapshot.of(ItemSnapshot.EMPTY_KEY, 0));
                    require(helper, was.typeKey().equals("minecraft:potion"), was.typeKey());
                },
                stand -> {
                    require(helper, isPotion(stand.getItem(0), Potions.AWKWARD), "awkward");
                    require(helper, stand.getItem(1).is(Items.DIAMOND), "diamond");
                    require(helper, stand.getItem(1).getCount() == 3, "three");
                    require(helper, stand.getItem(2).isEmpty(), "emptied");
                    require(helper, stand.getItem(3).getCount() == 3, "one wart");
                });
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aBottleTakenByTheHandlerIsNotBrewedBack(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        brewWith(
                helper,
                brew -> {
                    var stand =
                            (BrewingStandBlockEntity)
                                    level.getBlockEntity(
                                            new BlockPos(
                                                    brew.block().pos().x(),
                                                    brew.block().pos().y(),
                                                    brew.block().pos().z()));
                    stand.setItem(0, ItemStack.EMPTY);
                    ItemStack named = new ItemStack(Items.EMERALD);
                    named.set(DataComponents.CUSTOM_NAME, Component.literal("kept"));
                    stand.setItem(1, named);
                },
                stand -> {
                    require(helper, stand.getItem(0).isEmpty(), "copied " + stand.getItem(0));
                    require(helper, stand.getItem(1).is(Items.EMERALD), "lost the new stack");
                    require(helper, isPotion(stand.getItem(2), Potions.AWKWARD), "third");
                });
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void anIngredientReplacedOrRemovedRefusesTheBrew(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = origin(helper);
        for (ItemStack put : List.of(new ItemStack(Items.DIAMOND, 5), ItemStack.EMPTY)) {
            BrewingStandBlockEntity stand = brewing(level, base);
            try (Subscription ignored =
                    hooks(helper)
                            .brew()
                            .subscribe(brew -> {
                                stand.setItem(3, put.copy());
                                brew.results().set(0, ItemSnapshot.of("minecraft:emerald", 1));
                            })) {
                tick(level, stand, 401);
            }
            require(helper, ItemStack.matches(stand.getItem(3), put), "slot " + stand.getItem(3));
            for (int i = 0; i < 3; i++) {
                require(
                        helper,
                        isPotion(stand.getItem(i), Potions.WATER),
                        "bottle " + stand.getItem(i));
            }
            require(helper, ItemStack.EMPTY.getCount() == 0, "the empty stack was shrunk");
            stand.clearContent();
            level.setBlock(base, Blocks.AIR.defaultBlockState(), 2 | 16);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aBrokenBlockStaysBrokenWhenItsLastListenerLeaves(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = origin(helper);
        AbstractFurnaceBlockEntity furnace = loaded(level, base, new ItemStack(Items.COAL, 3));
        furnace.loadWithComponents(litOnce(level, furnace), level.registryAccess());
        Subscription[] burn = new Subscription[1];
        burn[0] =
                hooks(helper)
                        .burn()
                        .subscribe(event -> {
                            burn[0].close();
                            level.destroyBlock(base, false);
                        });
        tick(level, furnace);
        require(helper, level.getBlockState(base).isAir(), "the furnace is back");
        require(helper, lying(level, base, Items.COAL) == 3, "coal");
        clearEntities(level, base);

        BrewingStandBlockEntity stand = stand(level, base);
        stand.setItem(4, new ItemStack(Items.BLAZE_POWDER, 3));
        stand.setItem(0, water());
        Subscription[] fuel = new Subscription[1];
        fuel[0] =
                hooks(helper)
                        .brewFuel()
                        .subscribe(event -> {
                            fuel[0].close();
                            level.destroyBlock(base, false);
                        });
        tick(level, stand, 1);
        require(helper, level.getBlockState(base).isAir(), "the stand is back after its fuel");
        require(helper, lying(level, base, Items.BLAZE_POWDER) == 3, "powder");
        clearEntities(level, base);

        BrewingStandBlockEntity brewing = brewing(level, base);
        Subscription[] brew = new Subscription[1];
        brew[0] =
                hooks(helper)
                        .brew()
                        .subscribe(event -> {
                            brew[0].close();
                            level.destroyBlock(base, false);
                        });
        tick(level, brewing, 401);
        require(helper, level.getBlockState(base).isAir(), "the stand is back after its brew");
        require(helper, lying(level, base, Items.POTION) == 3, "bottles");
        clearEntities(level, base);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aStandReloadedByTheBrewHandlerDropsNothing(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = origin(helper);
        BrewingStandBlockEntity stand = stand(level, base);
        for (int i = 0; i < 3; i++) {
            stand.setItem(i, PotionContents.createItemStack(Items.SPLASH_POTION, Potions.WATER));
        }
        // Dragon breath leaves a bottle behind, which a brew from an orphaned list would drop.
        stand.setItem(3, new ItemStack(Items.DRAGON_BREATH, 4));
        stand.setItem(4, new ItemStack(Items.BLAZE_POWDER, 1));
        int[] asked = {0};
        try (Subscription ignored =
                hooks(helper)
                        .brew()
                        .subscribe(brew -> {
                            asked[0]++;
                            stand.loadWithComponents(
                                    stand.saveWithoutMetadata(level.registryAccess()),
                                    level.registryAccess());
                        })) {
            tick(level, stand, 401);
        }
        require(helper, asked[0] == 1, "brewed " + asked[0]);
        require(helper, lying(level, base, Items.GLASS_BOTTLE) == 0, "a free bottle dropped");
        require(helper, stand.getItem(3).getCount() == 4, "breath " + stand.getItem(3));
        for (int i = 0; i < 3; i++) {
            require(helper, stand.getItem(i).is(Items.SPLASH_POTION), "bottle " + stand.getItem(i));
        }
        stand.clearContent();
        clearEntities(level, base);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aStandBrokenByTheBrewHandlerStaysBroken(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = origin(helper);
        BrewingStandBlockEntity stand = brewing(level, base);
        try (Subscription ignored =
                hooks(helper).brew().subscribe(brew -> level.destroyBlock(base, false))) {
            tick(level, stand, 401);
        }
        require(helper, level.getBlockState(base).isAir(), "the stand is back");
        require(helper, lying(level, base, Items.POTION) == 3, "bottles");
        require(helper, lying(level, base, Items.NETHER_WART) == 4, "wart");
        clearEntities(level, base);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aModsCancelledBrewIsNotAsked(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = origin(helper);
        BrewingStandBlockEntity stand = brewing(level, base);
        Consumer<PotionBrewEvent.Pre> mod = event -> event.setCanceled(true);
        List<Brew> seen = new ArrayList<>();
        NeoForge.EVENT_BUS.addListener(PotionBrewEvent.Pre.class, mod);
        try (Subscription ignored = hooks(helper).brew().subscribe(seen::add)) {
            tick(level, stand, 401);
        } finally {
            NeoForge.EVENT_BUS.unregister(mod);
        }
        require(helper, seen.isEmpty(), "asked about a mod's refusal");
        require(helper, stand.getItem(3).getCount() == 4, "wart");
        helper.succeed();
    }
}
