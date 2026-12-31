// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.CampfireCook;
import dev.brms.eris.bridge.Compost;
import dev.brms.eris.bridge.CookStart;
import dev.brms.eris.bridge.CrafterCraft;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.MachineBlockHooks;
import dev.brms.eris.bridge.RecipeInfo;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.MixinAudit;
import dev.brms.eris.mc1211.platform.PluginService;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.FrontAndTop;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ComposterBlock;
import net.minecraft.world.level.block.entity.BrewingStandBlockEntity;
import net.minecraft.world.level.block.entity.CampfireBlockEntity;
import net.minecraft.world.level.block.entity.CrafterBlockEntity;
import net.minecraft.world.level.block.entity.DropperBlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * ADR-071 track I7: the composter, brewing start, campfire and crafter hooks, with item counts for
 * accept, cancel, edit and a handler that changes or removes the block. Each test subscribes, acts
 * and closes in one tick, so no other test meets its handler.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings({"try", "removal"}) // held subscriptions; the only way to a player in the level
public final class CookingEventGameTests {

    private static final BlockPos AT = new BlockPos(2, 2, 2);

    private CookingEventGameTests() {}

    private static MachineBlockHooks machines(GameTestHelper helper) {
        ErisGameBridge bridge = PluginService.bridge();
        if (bridge == null) {
            helper.fail("The plugin service has no live bridge");
        }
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

    private static AABB area(GameTestHelper helper) {
        return new AABB(helper.absolutePos(AT)).inflate(3);
    }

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

    private static void reset(GameTestHelper helper, BlockState state) {
        helper.setBlock(AT, Blocks.AIR);
        helper.setBlock(AT.above(), Blocks.AIR);
        sweep(helper);
        helper.setBlock(AT, state);
    }

    private static int level(GameTestHelper helper) {
        return helper.getBlockState(AT).getValue(ComposterBlock.LEVEL);
    }

    private static Player player(GameTestHelper helper, ItemStack held) {
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        player.setItemInHand(InteractionHand.MAIN_HAND, held);
        return player;
    }

    private static void use(GameTestHelper helper, Player player) {
        BlockPos pos = helper.absolutePos(AT);
        helper.getBlockState(AT)
                .useItemOn(
                        player.getMainHandItem(),
                        helper.getLevel(),
                        player,
                        InteractionHand.MAIN_HAND,
                        new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false));
    }

    // Pumpkin pie always raises the level and cannot be placed.
    private static ItemStack pies(int count) {
        return new ItemStack(Items.PUMPKIN_PIE, count);
    }

    @GameTest(template = "empty", batch = "eris_cooking_events")
    public static void aPlayerIsAskedBeforeTheComposterTakesTheItem(GameTestHelper helper) {
        MachineBlockHooks hooks = machines(helper);
        BlockState empty = Blocks.COMPOSTER.defaultBlockState();

        reset(helper, empty);
        Player player = player(helper, pies(5));
        List<Compost> asked = new ArrayList<>();
        try (Subscription s = hooks.compost().subscribe(asked::add)) {
            use(helper, player);
        }
        require(helper, asked.size() == 1, "asked " + asked.size());
        require(helper, asked.get(0).entity().isPresent() && asked.get(0).cancellable(), "entity");
        require(helper, asked.get(0).raises(), "raises at level 0");
        require(helper, level(helper) == 1, "accept: level");
        require(helper, player.getMainHandItem().getCount() == 4, "accept: stack");

        reset(helper, empty);
        player = player(helper, pies(5));
        try (Subscription s = hooks.compost().subscribe(e -> e.cancelled(true))) {
            use(helper, player);
        }
        require(helper, level(helper) == 0, "cancel: level");
        require(helper, player.getMainHandItem().getCount() == 5, "cancel: stack");

        reset(helper, empty);
        player = player(helper, pies(5));
        try (Subscription s = hooks.compost().subscribe(e -> e.raises(false))) {
            use(helper, player);
        }
        require(helper, level(helper) == 0, "no raise: level");
        require(helper, player.getMainHandItem().getCount() == 4, "no raise: taken anyway");

        reset(helper, empty);
        player = player(helper, pies(5));
        Player changed = player;
        try (Subscription s =
                hooks.compost().subscribe(e -> changed.getMainHandItem().setCount(9))) {
            use(helper, player);
        }
        require(helper, level(helper) == 0, "changed stack: level");
        require(helper, player.getMainHandItem().getCount() == 9, "changed stack: kept");

        reset(helper, empty);
        player = player(helper, pies(5));
        try (Subscription s = hooks.compost().subscribe(e -> helper.setBlock(AT, Blocks.AIR))) {
            use(helper, player);
        }
        helper.assertBlockPresent(Blocks.AIR, AT);
        require(helper, player.getMainHandItem().getCount() == 5, "removed: stack");
        require(helper, MixinAudit.isApplied("ComposterBlockMixin"), "mixin not applied");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "eris_cooking_events")
    public static void anEntityThatInsertsIsAskedForEachItem(GameTestHelper helper) {
        MachineBlockHooks hooks = machines(helper);
        BlockPos pos = helper.absolutePos(AT);
        reset(helper, Blocks.COMPOSTER.defaultBlockState());
        var villager = helper.spawnWithNoFreeWill(EntityType.VILLAGER, AT.east(2));

        ItemStack seeds = pies(3);
        try (Subscription s = hooks.compost().subscribe(e -> e.cancelled(true))) {
            ComposterBlock.insertItem(
                    villager, helper.getBlockState(AT), helper.getLevel(), seeds, pos);
        }
        require(helper, seeds.getCount() == 3 && level(helper) == 0, "cancel");

        // The villager's loop keeps the state it was given: a removed composter stays removed.
        List<Compost> asked = new ArrayList<>();
        BlockState state = helper.getBlockState(AT);
        try (Subscription s =
                hooks.compost()
                        .subscribe(e -> {
                            asked.add(e);
                            helper.setBlock(AT, Blocks.AIR);
                        })) {
            for (int i = 0; i < 2; i++) {
                state = ComposterBlock.insertItem(villager, state, helper.getLevel(), seeds, pos);
            }
        }
        require(helper, asked.size() == 1, "asked " + asked.size());
        require(helper, seeds.getCount() == 3, "removed: stack " + seeds.getCount());
        helper.assertBlockPresent(Blocks.AIR, AT);
        helper.succeed();
    }

    private static HopperBlockEntity hopper(GameTestHelper helper, int count) {
        reset(helper, Blocks.COMPOSTER.defaultBlockState());
        helper.setBlock(AT.above(), Blocks.HOPPER);
        HopperBlockEntity hopper = helper.getBlockEntity(AT.above());
        hopper.setItem(0, pies(count));
        return hopper;
    }

    private static void push(GameTestHelper helper, HopperBlockEntity hopper) {
        BlockPos pos = helper.absolutePos(AT.above());
        HopperBlockEntity.pushItemsTick(
                helper.getLevel(), pos, helper.getLevel().getBlockState(pos), hopper);
    }

    @GameTest(template = "empty", batch = "eris_cooking_events")
    public static void aHopperIsReportedOnceAndCannotBeRefused(GameTestHelper helper) {
        MachineBlockHooks hooks = machines(helper);
        List<Compost> asked = new ArrayList<>();

        HopperBlockEntity hopper = hopper(helper, 5);
        try (Subscription s =
                hooks.compost()
                        .subscribe(e -> {
                            asked.add(e);
                            e.cancelled(true);
                        })) {
            push(helper, hopper);
        }
        require(helper, asked.size() == 1, "asked " + asked.size());
        require(helper, asked.get(0).entity().isEmpty(), "no entity");
        require(helper, !asked.get(0).cancellable(), "not cancellable");
        require(helper, level(helper) == 1, "level");
        require(helper, hopper.getItem(0).getCount() == 4, "one taken");

        hopper = hopper(helper, 5);
        try (Subscription s = hooks.compost().subscribe(e -> e.raises(false))) {
            push(helper, hopper);
        }
        require(helper, level(helper) == 0, "no raise: level");
        require(helper, hopper.getItem(0).getCount() == 4, "no raise: one taken");

        hopper = hopper(helper, 5);
        var drops = helper.getLevel().getGameRules().getRule(GameRules.RULE_DOBLOCKDROPS);
        boolean before = drops.get();
        drops.set(false, helper.getLevel().getServer());
        try (Subscription s = hooks.compost().subscribe(e -> helper.setBlock(AT, Blocks.AIR))) {
            push(helper, hopper);
        } finally {
            drops.set(before, helper.getLevel().getServer());
        }
        helper.assertBlockPresent(Blocks.AIR, AT);
        require(helper, hopper.getItem(0).getCount() == 4, "removed: hopper");
        require(helper, lying(helper, Items.PUMPKIN_PIE) == 1, "removed: the item lies there");
        sweep(helper);
        helper.succeed();
    }

    /**
     * A move listener alone, none of composting, removes the composter: NeoForge's item handler
     * then meets another block.
     */
    @GameTest(template = "empty", batch = "eris_cooking_events")
    public static void aMoveListenerMayRemoveTheComposter(GameTestHelper helper) {
        var moves = PluginService.bridge().inventoryHooks().moveItem();
        for (boolean cancel : new boolean[] {false, true}) {
            int[] asked = new int[1];
            HopperBlockEntity hopper = hopper(helper, 5);
            try (Subscription s =
                    moves.subscribe(e -> {
                        asked[0]++;
                        helper.setBlock(AT, Blocks.AIR);
                        e.cancelled(cancel);
                    })) {
                push(helper, hopper);
            }
            require(helper, asked[0] == 1, "push: asked " + asked[0]);
            require(helper, hopper.getItem(0).getCount() == 5, "push: the hopper keeps all");
            require(helper, lying(helper, Items.PUMPKIN_PIE) == 0, "push: none lying");

            reset(helper, Blocks.COMPOSTER.defaultBlockState());
            helper.setBlock(
                    AT.above(),
                    Blocks.DROPPER
                            .defaultBlockState()
                            .setValue(BlockStateProperties.FACING, Direction.DOWN));
            DropperBlockEntity dropper = helper.getBlockEntity(AT.above());
            dropper.setItem(0, pies(5));
            asked[0] = 0;
            try (Subscription s =
                    moves.subscribe(e -> {
                        asked[0]++;
                        helper.setBlock(AT, Blocks.AIR);
                        e.cancelled(cancel);
                    })) {
                BlockPos above = helper.absolutePos(AT.above());
                helper.getLevel()
                        .getBlockState(above)
                        .tick(helper.getLevel(), above, helper.getLevel().random);
            }
            require(helper, asked[0] == 1, "dropper: asked " + asked[0]);
            require(helper, dropper.getItem(0).getCount() == 5, "dropper: keeps all");
            require(helper, lying(helper, Items.PUMPKIN_PIE) == 0, "dropper: none lying");

            reset(helper, Blocks.HOPPER.defaultBlockState());
            helper.setBlock(
                    AT.above(),
                    Blocks.COMPOSTER
                            .defaultBlockState()
                            .setValue(ComposterBlock.LEVEL, ComposterBlock.READY));
            HopperBlockEntity below = helper.getBlockEntity(AT);
            asked[0] = 0;
            try (Subscription s =
                    moves.subscribe(e -> {
                        asked[0]++;
                        helper.setBlock(AT.above(), Blocks.AIR);
                        e.cancelled(cancel);
                    })) {
                HopperBlockEntity.suckInItems(helper.getLevel(), below);
            }
            require(helper, asked[0] == 1, "pull: asked " + asked[0]);
            helper.assertBlockPresent(Blocks.AIR, AT.above());
            require(helper, below.countItem(Items.BONE_MEAL) == 0, "pull: nothing taken");
            require(helper, lying(helper, Items.BONE_MEAL) == 0, "pull: nothing lying");
        }
        sweep(helper);
        helper.succeed();
    }

    private static BrewingStandBlockEntity stand(GameTestHelper helper) {
        reset(helper, Blocks.BREWING_STAND.defaultBlockState());
        BrewingStandBlockEntity stand = helper.getBlockEntity(AT);
        for (int i = 0; i < 3; i++) {
            stand.setItem(
                    i,
                    net.minecraft.world.item.alchemy.PotionContents.createItemStack(
                            Items.POTION, net.minecraft.world.item.alchemy.Potions.WATER));
        }
        stand.setItem(3, new ItemStack(Items.NETHER_WART, 2));
        stand.setItem(4, new ItemStack(Items.BLAZE_POWDER, 2));
        return stand;
    }

    private static int brewTime(GameTestHelper helper, BrewingStandBlockEntity stand) {
        CompoundTag tag = stand.saveWithoutMetadata(helper.getLevel().registryAccess());
        return tag.getShort("BrewTime");
    }

    private static void brewTick(GameTestHelper helper, BrewingStandBlockEntity stand) {
        BlockPos pos = helper.absolutePos(AT);
        BrewingStandBlockEntity.serverTick(
                helper.getLevel(), pos, helper.getLevel().getBlockState(pos), stand);
    }

    @GameTest(template = "empty", batch = "eris_cooking_events")
    public static void aBrewStartTakesTheTimeThePluginsSet(GameTestHelper helper) {
        MachineBlockHooks hooks = machines(helper);
        List<CookStart> asked = new ArrayList<>();

        BrewingStandBlockEntity stand = stand(helper);
        try (Subscription s = hooks.cookStart().subscribe(asked::add)) {
            brewTick(helper, stand);
        }
        require(helper, asked.size() == 1, "asked " + asked.size());
        require(helper, asked.get(0).kind() == CookStart.Kind.BREWING, "kind");
        require(helper, asked.get(0).total() == 400 && brewTime(helper, stand) == 400, "400");

        stand = stand(helper);
        try (Subscription s = hooks.cookStart().subscribe(e -> e.total(0))) {
            brewTick(helper, stand);
        }
        require(helper, brewTime(helper, stand) == 1, "at least 1: " + brewTime(helper, stand));
        require(helper, stand.getItem(3).getCount() == 2, "ingredient not taken yet");

        stand = stand(helper);
        try (Subscription s = hooks.cookStart().subscribe(e -> helper.setBlock(AT, Blocks.AIR))) {
            brewTick(helper, stand);
        }
        helper.assertBlockPresent(Blocks.AIR, AT);
        require(helper, lying(helper, Items.NETHER_WART) == 2, "removed: its own drops");
        require(helper, lying(helper, Items.POTION) == 3, "removed: bottles");
        require(helper, MixinAudit.isApplied("BrewingStandBlockEntityMixin"), "mixin");
        sweep(helper);
        helper.succeed();
    }

    private static int fuel(GameTestHelper helper, BrewingStandBlockEntity stand) {
        CompoundTag tag = stand.saveWithoutMetadata(helper.getLevel().registryAccess());
        return tag.getByte("Fuel");
    }

    @GameTest(template = "empty", batch = "eris_cooking_events")
    public static void aBrewStartThatLosesItsIngredientTakesNoFuel(GameTestHelper helper) {
        MachineBlockHooks hooks = machines(helper);
        for (ItemStack swapped : List.of(ItemStack.EMPTY, new ItemStack(Items.DIRT, 4))) {
            BrewingStandBlockEntity stand = stand(helper);
            try (Subscription s =
                    hooks.cookStart().subscribe(e -> stand.setItem(3, swapped.copy()))) {
                brewTick(helper, stand);
            }
            require(helper, fuel(helper, stand) == 20, "fuel " + fuel(helper, stand));
            require(helper, brewTime(helper, stand) == 0, "time " + brewTime(helper, stand));
        }
        BrewingStandBlockEntity stand = stand(helper);
        try (Subscription s = hooks.cookStart().subscribe(e -> {})) {
            brewTick(helper, stand);
        }
        require(helper, fuel(helper, stand) == 19, "accept: fuel " + fuel(helper, stand));
        sweep(helper);
        helper.succeed();
    }

    private static CampfireBlockEntity campfire(GameTestHelper helper) {
        reset(helper, Blocks.CAMPFIRE.defaultBlockState());
        return helper.getBlockEntity(AT);
    }

    private static int onFire(CampfireBlockEntity campfire) {
        return campfire.getItems().stream().mapToInt(ItemStack::getCount).sum();
    }

    private static void cookTick(GameTestHelper helper, CampfireBlockEntity campfire) {
        BlockPos pos = helper.absolutePos(AT);
        CampfireBlockEntity.cookTick(
                helper.getLevel(), pos, helper.getLevel().getBlockState(pos), campfire);
    }

    @GameTest(template = "empty", batch = "eris_cooking_events")
    public static void theCampfireAsksBeforeTheFoodLeavesTheHand(GameTestHelper helper) {
        MachineBlockHooks hooks = machines(helper);
        List<CookStart> asked = new ArrayList<>();

        CampfireBlockEntity campfire = campfire(helper);
        ItemStack beef = new ItemStack(Items.BEEF, 5);
        try (Subscription s = hooks.cookStart().subscribe(asked::add)) {
            campfire.placeFood(null, beef, 600);
        }
        require(helper, asked.size() == 1, "asked " + asked.size());
        require(helper, asked.get(0).recipe().isPresent(), "recipe");
        require(helper, beef.getCount() == 4 && onFire(campfire) == 1, "accept");

        campfire = campfire(helper);
        beef = new ItemStack(Items.BEEF, 5);
        try (Subscription s = hooks.cookStart().subscribe(e -> e.total(0))) {
            campfire.placeFood(null, beef, 600);
        }
        cookTick(helper, campfire);
        require(helper, lying(helper, Items.COOKED_BEEF) == 1, "a total of 1 cooks in one tick");

        campfire = campfire(helper);
        ItemStack changed = new ItemStack(Items.BEEF, 5);
        try (Subscription s = hooks.cookStart().subscribe(e -> changed.shrink(5))) {
            require(helper, !campfire.placeFood(null, changed, 600), "changed: refused");
        }
        require(helper, onFire(campfire) == 0, "changed: nothing placed");

        campfire = campfire(helper);
        beef = new ItemStack(Items.BEEF, 5);
        try (Subscription s = hooks.cookStart().subscribe(e -> helper.setBlock(AT, Blocks.AIR))) {
            campfire.placeFood(null, beef, 600);
        }
        require(helper, beef.getCount() == 5, "removed: the food stays in the hand");
        require(helper, MixinAudit.isApplied("CampfireBlockEntityMixin"), "mixin");
        sweep(helper);
        helper.succeed();
    }

    private static CampfireBlockEntity loaded(GameTestHelper helper, int count) {
        CampfireBlockEntity campfire = campfire(helper);
        for (int i = 0; i < count; i++) {
            campfire.placeFood(null, new ItemStack(Items.BEEF), 1);
        }
        return campfire;
    }

    @GameTest(template = "empty", batch = "eris_cooking_events")
    public static void aCampfireFinishKeepsOrDropsWhatThePluginsSay(GameTestHelper helper) {
        MachineBlockHooks hooks = machines(helper);
        List<CampfireCook> asked = new ArrayList<>();

        CampfireBlockEntity campfire = loaded(helper, 1);
        try (Subscription s = hooks.campfireCook().subscribe(asked::add)) {
            cookTick(helper, campfire);
        }
        require(helper, asked.size() == 1, "asked " + asked.size());
        require(helper, lying(helper, Items.COOKED_BEEF) == 1, "accept: out");
        require(helper, onFire(campfire) == 0, "accept: gone from the fire");

        // Each of four slots is asked about; a refusal keeps only its own input.
        campfire = loaded(helper, 4);
        int[] slot = new int[1];
        try (Subscription s = hooks.campfireCook().subscribe(e -> e.cancelled(slot[0]++ == 1))) {
            cookTick(helper, campfire);
        }
        require(helper, slot[0] == 4, "asked " + slot[0]);
        require(helper, onFire(campfire) == 1, "cancel: one stays");
        require(helper, lying(helper, Items.COOKED_BEEF) == 3, "cancel: three out");

        campfire = loaded(helper, 1);
        try (Subscription s =
                hooks.campfireCook().subscribe(e -> e.result(snapshot(Items.DIAMOND, 3)))) {
            cookTick(helper, campfire);
        }
        require(helper, lying(helper, Items.DIAMOND) == 3, "edit: diamonds");
        require(helper, lying(helper, Items.COOKED_BEEF) == 0, "edit: no beef");

        campfire = loaded(helper, 2);
        try (Subscription s =
                hooks.campfireCook().subscribe(e -> helper.setBlock(AT, Blocks.AIR))) {
            cookTick(helper, campfire);
        }
        require(helper, lying(helper, Items.COOKED_BEEF) == 0, "removed: nothing cooked");
        require(helper, lying(helper, Items.BEEF) == 2, "removed: its own drops");
        sweep(helper);
        helper.succeed();
    }

    private static CrafterBlockEntity crafter(GameTestHelper helper) {
        reset(
                helper,
                Blocks.CRAFTER
                        .defaultBlockState()
                        .setValue(BlockStateProperties.ORIENTATION, FrontAndTop.EAST_UP));
        CrafterBlockEntity crafter = helper.getBlockEntity(AT);
        crafter.setItem(0, new ItemStack(Items.OAK_PLANKS, 3));
        crafter.setItem(3, new ItemStack(Items.OAK_PLANKS, 3));
        return crafter;
    }

    private static void craft(GameTestHelper helper) {
        BlockPos pos = helper.absolutePos(AT);
        helper.getLevel().getBlockState(pos).tick(helper.getLevel(), pos, helper.getLevel().random);
    }

    private static int planks(CrafterBlockEntity crafter) {
        return crafter.getItems().stream()
                .filter(stack -> stack.is(Items.OAK_PLANKS))
                .mapToInt(ItemStack::getCount)
                .sum();
    }

    @GameTest(template = "empty", batch = "eris_cooking_events")
    public static void theCrafterAsksBeforeItTakesItsIngredients(GameTestHelper helper) {
        MachineBlockHooks hooks = machines(helper);
        List<CrafterCraft> asked = new ArrayList<>();

        CrafterBlockEntity crafter = crafter(helper);
        try (Subscription s = hooks.crafter().subscribe(asked::add)) {
            craft(helper);
        }
        require(helper, asked.size() == 1, "asked " + asked.size());
        require(helper, asked.get(0).result().count() == 4, "result");
        require(
                helper,
                PluginService.bridge().recipes().byKey(asked.get(0).recipeKey()).orElse(null)
                        instanceof RecipeInfo.Shaped,
                "the recipe by key: " + asked.get(0).recipeKey());
        require(helper, planks(crafter) == 4, "accept: one of each taken");
        require(helper, lying(helper, Items.STICK) == 4, "accept: sticks");

        crafter = crafter(helper);
        try (Subscription s = hooks.crafter().subscribe(e -> e.cancelled(true))) {
            craft(helper);
        }
        require(helper, planks(crafter) == 6, "cancel: planks");
        require(helper, lying(helper, Items.STICK) == 0, "cancel: nothing out");

        crafter = crafter(helper);
        try (Subscription s =
                hooks.crafter().subscribe(e -> e.result(snapshot(Items.DIAMOND, 2)))) {
            craft(helper);
        }
        require(helper, planks(crafter) == 4, "edit: taken");
        require(helper, lying(helper, Items.DIAMOND) == 2, "edit: diamonds");
        require(helper, lying(helper, Items.STICK) == 0, "edit: no sticks");

        crafter = crafter(helper);
        CrafterBlockEntity changed = crafter;
        try (Subscription s =
                hooks.crafter().subscribe(e -> changed.setItem(0, new ItemStack(Items.DIRT, 7)))) {
            craft(helper);
        }
        require(helper, changed.getItem(0).getCount() == 7, "swapped: the dirt is whole");
        require(helper, planks(crafter) == 3, "swapped: the other planks too");
        require(helper, lying(helper, Items.STICK) == 0, "swapped: nothing out");

        crafter(helper);
        try (Subscription s = hooks.crafter().subscribe(e -> helper.setBlock(AT, Blocks.AIR))) {
            craft(helper);
        }
        require(helper, lying(helper, Items.STICK) == 0, "removed: nothing crafted");
        require(helper, lying(helper, Items.OAK_PLANKS) == 6, "removed: its own drops");
        require(helper, MixinAudit.isApplied("CrafterBlockMixin"), "mixin");
        sweep(helper);
        helper.succeed();
    }
}
