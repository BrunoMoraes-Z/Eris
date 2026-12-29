// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.LootFill;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.MixinAudit;
import dev.brms.eris.mc1211.platform.PluginService;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.vehicle.MinecartChest;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * In-game tests of the loot hook of ADR-070 track L. Every test subscribes and unsubscribes within
 * one tick, so that no test sees another's subscription.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings("try") // a subscription is held open, not called
public final class LootGameTests {

    private static final String BATCH = "eris_loot";
    private static final long SEED = 4711;
    // Three diamonds and an emerald.
    private static final ResourceKey<LootTable> BASIC = table("loot_basic");
    // A diamond; a global loot modifier adds a gold ingot.
    private static final ResourceKey<LootTable> MODIFIED = table("loot_modified");

    private static final BlockPos AT = new BlockPos(1, 2, 1);

    private LootGameTests() {}

    private static ResourceKey<LootTable> table(String name) {
        return ResourceKey.create(
                Registries.LOOT_TABLE,
                ResourceLocation.fromNamespaceAndPath("eris", "gametest/" + name));
    }

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    private static Subscription listen(GameTestHelper helper, Consumer<LootFill> handler) {
        ErisGameBridge bridge = PluginService.bridge();
        if (bridge == null) {
            helper.fail("The plugin service has no live bridge");
        }
        return bridge.worldHooks().loot().subscribe(handler);
    }

    private static ChestBlockEntity chest(
            GameTestHelper helper, BlockPos at, ResourceKey<LootTable> table) {
        helper.setBlock(at, Blocks.CHEST);
        ChestBlockEntity chest = helper.getBlockEntity(at);
        chest.setLootTable(table, SEED);
        return chest;
    }

    /** Item key to total count. */
    private static Map<String, Integer> content(Container container) {
        Map<String, Integer> found = new LinkedHashMap<>();
        for (int i = 0; i < container.getContainerSize(); i++) {
            add(found, container.getItem(i));
        }
        return found;
    }

    private static void add(Map<String, Integer> found, ItemStack stack) {
        if (!stack.isEmpty()) {
            found.merge(
                    BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath(),
                    stack.getCount(),
                    Integer::sum);
        }
    }

    private static final Map<String, Integer> BASIC_CONTENT = Map.of("diamond", 3, "emerald", 1);

    @GameTest(template = "empty", batch = BATCH)
    public static void anUntouchedFillIsTheGamesOwnAndAskedOnce(GameTestHelper helper) {
        ChestBlockEntity plain = chest(helper, AT, BASIC);
        plain.unpackLootTable(null);
        ChestBlockEntity heard = chest(helper, AT.east(2), BASIC);
        List<LootFill> seen = new ArrayList<>();
        try (Subscription loot = listen(helper, seen::add)) {
            heard.unpackLootTable(null);
            heard.unpackLootTable(null);
            heard.getItem(0);
        }
        require(helper, seen.size() == 1, "asked " + seen.size() + " times");
        LootFill fill = seen.get(0);
        require(helper, fill.tableKey().equals("eris:gametest/loot_basic"), fill.tableKey());
        require(helper, !fill.plugin() && fill.entity().isEmpty(), "plugin or entity");
        require(helper, fill.killer().isEmpty(), "killer");
        BlockPos pos = heard.getBlockPos();
        require(helper, fill.at().x() == pos.getX() + 0.5, "at " + fill.at());
        require(
                helper,
                fill.container().orElseThrow().holderBlock().orElseThrow().y() == pos.getY(),
                "holder block");
        for (int i = 0; i < heard.getContainerSize(); i++) {
            require(helper, ItemStack.matches(plain.getItem(i), heard.getItem(i)), "slot " + i);
        }
        require(helper, content(heard).equals(BASIC_CONTENT), "content " + content(heard));
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aCancelledFillLeavesTheChestEmptyForGood(GameTestHelper helper) {
        ChestBlockEntity chest = chest(helper, AT, BASIC);
        int[] asked = {0};
        try (Subscription loot =
                listen(
                        helper,
                        fill -> {
                            asked[0]++;
                            fill.cancelled(true);
                        })) {
            chest.unpackLootTable(null);
            chest.unpackLootTable(null);
        }
        require(helper, asked[0] == 1, "asked " + asked[0]);
        require(helper, chest.isEmpty() && chest.getLootTable() == null, "content left");
        helper.succeed();
    }

    /** A refused fill does not read the slots, which would roll the table put back without end. */
    @GameTest(template = "empty", batch = BATCH)
    public static void puttingTheTableBackInACancelledFillTerminates(GameTestHelper helper) {
        ChestBlockEntity chest = chest(helper, AT, BASIC);
        int[] asked = {0};
        try (Subscription loot =
                listen(
                        helper,
                        fill -> {
                            asked[0]++;
                            fill.cancelled(true);
                            chest.setLootTable(BASIC, SEED);
                        })) {
            chest.unpackLootTable(null);
        }
        require(helper, asked[0] == 1, "asked " + asked[0]);
        require(helper, chest.getLootTable() != null, "the handler's table is gone");
        chest.setLootTable(null);
        require(helper, chest.isEmpty(), "content " + content(chest));
        helper.succeed();
    }

    /** A handler that rolls the same chest again from inside is not asked twice. */
    @GameTest(template = "empty", batch = BATCH)
    public static void readingTheTablePutBackInsideDoesNotAskAgain(GameTestHelper helper) {
        ChestBlockEntity chest = chest(helper, AT, BASIC);
        int[] asked = {0};
        try (Subscription loot =
                listen(
                        helper,
                        fill -> {
                            asked[0]++;
                            chest.setLootTable(BASIC, SEED);
                            chest.getItem(0);
                        })) {
            chest.unpackLootTable(null);
        }
        require(helper, asked[0] == 1, "asked " + asked[0]);
        // The handler's own roll and the one it was asked about.
        require(
                helper,
                content(chest).equals(Map.of("diamond", 6, "emerald", 2)),
                "content " + content(chest));
        helper.succeed();
    }

    /** The slots are read after the handlers, and reading one rolls the table put back. */
    @GameTest(template = "empty", batch = BATCH)
    public static void puttingTheTableBackWithoutCancellingAsksOnce(GameTestHelper helper) {
        ChestBlockEntity chest = chest(helper, AT, BASIC);
        int[] asked = {0};
        try (Subscription loot =
                listen(
                        helper,
                        fill -> {
                            // Bounded, so that a failure is a count and not a stack overflow.
                            if (++asked[0] < 20) {
                                chest.setLootTable(BASIC, SEED);
                            }
                        })) {
            chest.unpackLootTable(null);
        }
        require(helper, asked[0] == 1, "asked " + asked[0]);
        require(helper, chest.getLootTable() == null, "the table is still pending");
        // The roll of the table put back, then the one that was asked about.
        require(
                helper,
                content(chest).equals(Map.of("diamond", 6, "emerald", 2)),
                "content " + content(chest));
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void anEditedListIsWhatTheChestGets(GameTestHelper helper) {
        ChestBlockEntity chest = chest(helper, AT, BASIC);
        try (Subscription loot =
                listen(
                        helper,
                        fill -> {
                            ItemSnapshot emerald =
                                    fill.items().stream()
                                            .filter(i -> i.typeKey().endsWith("emerald"))
                                            .findFirst()
                                            .orElseThrow();
                            fill.items().clear();
                            // The same entry twice gives two stacks, not one stack in two slots.
                            fill.items().add(emerald);
                            fill.items().add(emerald);
                            fill.items().add(ItemSnapshot.of("minecraft:stone", 200));
                        })) {
            chest.unpackLootTable(null);
        }
        require(
                helper,
                content(chest).equals(Map.of("emerald", 2, "stone", 200)),
                "content " + content(chest));
        List<ItemStack> stacks = new ArrayList<>();
        for (int i = 0; i < chest.getContainerSize(); i++) {
            ItemStack stack = chest.getItem(i);
            if (!stack.isEmpty()) {
                require(helper, stack.getCount() <= 99, "a stack of " + stack.getCount());
                require(helper, stacks.stream().noneMatch(s -> s == stack), "shared object");
                stacks.add(stack);
            }
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void anItemThatCannotBeBuiltLeavesTheRolledList(GameTestHelper helper) {
        ChestBlockEntity chest = chest(helper, AT, BASIC);
        try (Subscription loot =
                listen(
                        helper,
                        fill -> {
                            fill.items().remove(0);
                            fill.items().add(ItemSnapshot.of("eris:no_such_item", 1));
                        })) {
            chest.unpackLootTable(null);
        }
        require(helper, content(chest).equals(BASIC_CONTENT), "content " + content(chest));
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void whatTheHandlerPutInTheChestStays(GameTestHelper helper) {
        ChestBlockEntity chest = chest(helper, AT, BASIC);
        try (Subscription loot =
                listen(
                        helper,
                        fill -> {
                            for (int i = 0; i < 20; i++) {
                                chest.setItem(i, new ItemStack(Items.STICK));
                            }
                        })) {
            chest.unpackLootTable(null);
        }
        require(
                helper,
                content(chest).equals(Map.of("stick", 20, "diamond", 3, "emerald", 1)),
                "content " + content(chest));
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void breakingTheChestInsideCopiesNothing(GameTestHelper helper) {
        ChestBlockEntity chest = chest(helper, AT, BASIC);
        ServerLevel level = helper.getLevel();
        BlockPos pos = helper.absolutePos(AT);
        try (Subscription loot = listen(helper, fill -> level.destroyBlock(pos, true))) {
            chest.unpackLootTable(null);
        }
        Map<String, Integer> dropped = new LinkedHashMap<>();
        for (ItemEntity item :
                level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(3))) {
            add(dropped, item.getItem());
            item.discard();
        }
        require(helper, level.getBlockState(pos).isAir(), "the chest stands");
        require(helper, dropped.equals(Map.of("chest", 1)), "dropped " + dropped);
        helper.succeed();
    }

    private static Map<String, Integer> drops(ServerLevel level, BlockPos pos) {
        Map<String, Integer> dropped = new LinkedHashMap<>();
        for (ItemEntity item :
                level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(3))) {
            add(dropped, item.getItem());
            item.discard();
        }
        return dropped;
    }

    /** The roll of a broken chest comes after the block is gone, while it drops its contents. */
    @GameTest(template = "empty", batch = BATCH)
    public static void breakingAnUnopenedChestAsksOnce(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos pos = helper.absolutePos(AT);
        chest(helper, AT, BASIC);
        List<LootFill> seen = new ArrayList<>();
        try (Subscription loot = listen(helper, seen::add)) {
            level.destroyBlock(pos, true);
        }
        require(helper, seen.size() == 1, "asked " + seen.size());
        require(
                helper,
                seen.get(0).container().orElseThrow().holderBlock().isPresent(),
                "no position for the broken chest");
        Map<String, Integer> dropped = drops(level, pos);
        require(
                helper,
                dropped.equals(Map.of("diamond", 3, "emerald", 1, "chest", 1)),
                "dropped " + dropped);

        chest(helper, AT, BASIC);
        try (Subscription loot = listen(helper, fill -> fill.cancelled(true))) {
            level.destroyBlock(pos, true);
        }
        dropped = drops(level, pos);
        require(helper, dropped.equals(Map.of("chest", 1)), "after a refusal " + dropped);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aHopperPullingRollsOnce(GameTestHelper helper) {
        ChestBlockEntity chest = chest(helper, AT.above(), BASIC);
        helper.setBlock(AT, Blocks.HOPPER);
        HopperBlockEntity hopper = helper.getBlockEntity(AT);
        int[] asked = {0};
        try (Subscription loot = listen(helper, fill -> asked[0]++)) {
            HopperBlockEntity.suckInItems(helper.getLevel(), hopper);
        }
        require(helper, asked[0] == 1, "asked " + asked[0]);
        Map<String, Integer> both = content(chest);
        content(hopper).forEach((key, count) -> both.merge(key, count, Integer::sum));
        require(helper, both.equals(BASIC_CONTENT), "content " + both);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void eachHalfOfADoubleChestIsItsOwnQuestion(GameTestHelper helper) {
        helper.setBlock(
                AT, Blocks.CHEST.defaultBlockState().setValue(ChestBlock.TYPE, ChestType.LEFT));
        helper.setBlock(
                AT.west(),
                Blocks.CHEST.defaultBlockState().setValue(ChestBlock.TYPE, ChestType.RIGHT));
        ChestBlockEntity first = helper.getBlockEntity(AT);
        ChestBlockEntity second = helper.getBlockEntity(AT.west());
        first.setLootTable(BASIC, SEED);
        second.setLootTable(BASIC, SEED);
        List<Double> asked = new ArrayList<>();
        try (Subscription loot = listen(helper, fill -> asked.add(fill.at().x()))) {
            first.unpackLootTable(null);
            second.unpackLootTable(null);
        }
        require(
                helper,
                asked.equals(
                        List.of(
                                first.getBlockPos().getX() + 0.5,
                                second.getBlockPos().getX() + 0.5)),
                "asked " + asked);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aChestMinecartNamesItsEntityAndNoKiller(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecartChest cart = EntityType.CHEST_MINECART.create(level);
        Vec3 pos = Vec3.atCenterOf(helper.absolutePos(AT));
        cart.setPos(pos);
        level.addFreshEntity(cart);
        cart.setLootTable(BASIC, SEED);
        List<LootFill> seen = new ArrayList<>();
        try (Subscription loot = listen(helper, seen::add)) {
            cart.getItem(0);
            cart.getItem(1);
        }
        require(helper, seen.size() == 1, "asked " + seen.size());
        require(helper, seen.get(0).killer().isEmpty(), "the cart is no killer");
        require(
                helper,
                seen.get(0)
                        .container()
                        .orElseThrow()
                        .holderEntity()
                        .orElseThrow()
                        .uuid()
                        .equals(cart.getUUID()),
                "holder");
        require(helper, content(cart).equals(BASIC_CONTENT), "content " + content(cart));
        cart.clearContent();
        cart.discard();
        helper.succeed();
    }

    private static LootParams params(GameTestHelper helper) {
        return new LootParams.Builder(helper.getLevel())
                .withParameter(LootContextParams.ORIGIN, Vec3.atCenterOf(helper.absolutePos(AT)))
                .create(LootContextParamSets.CHEST);
    }

    private static LootTable loaded(GameTestHelper helper, ResourceKey<LootTable> key) {
        return helper.getLevel().getServer().reloadableRegistries().getLootTable(key);
    }

    /** A mod's container of its own, as a mod that fills per player uses. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aPlainContainerIsAskedWithoutAHolder(GameTestHelper helper) {
        SimpleContainer container = new SimpleContainer(27);
        List<LootFill> seen = new ArrayList<>();
        try (Subscription loot = listen(helper, seen::add)) {
            loaded(helper, BASIC).fill(container, params(helper), SEED);
        }
        require(helper, seen.size() == 1, "asked " + seen.size());
        var view = seen.get(0).container().orElseThrow();
        require(helper, view.holderBlock().isEmpty() && view.holderEntity().isEmpty(), "holder");
        require(helper, content(container).equals(BASIC_CONTENT), "content " + content(container));
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void theListHoldsWhatTheLootModifiersOfModsAdded(GameTestHelper helper) {
        ChestBlockEntity chest = chest(helper, AT, MODIFIED);
        List<String> seen = new ArrayList<>();
        try (Subscription loot =
                listen(helper, fill -> fill.items().forEach(i -> seen.add(i.typeKey())))) {
            chest.unpackLootTable(null);
        }
        require(
                helper,
                seen.equals(List.of("minecraft:diamond", "minecraft:gold_ingot")),
                "listed " + seen);
        require(
                helper,
                content(chest).equals(Map.of("diamond", 1, "gold_ingot", 1)),
                "content " + content(chest));
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aFillOffTheServerThreadAsksNobody(GameTestHelper helper) {
        SimpleContainer container = new SimpleContainer(27);
        LootTable table = loaded(helper, BASIC);
        LootParams params = params(helper);
        int[] asked = {0};
        try (Subscription loot = listen(helper, fill -> asked[0]++)) {
            Thread worker = new Thread(() -> table.fill(container, params, SEED), "eris-test-fill");
            worker.start();
            worker.join(5000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            helper.fail("interrupted");
        }
        require(helper, asked[0] == 0, "asked " + asked[0]);
        require(helper, content(container).equals(BASIC_CONTENT), "content " + content(container));
        helper.succeed();
    }

    /** A table a mod builds in code has no key, and no event. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aTableWithoutAKeyIsNotAsked(GameTestHelper helper) {
        int[] asked = {0};
        try (Subscription loot = listen(helper, fill -> asked[0]++)) {
            LootTable.lootTable().build().fill(new SimpleContainer(9), params(helper), SEED);
        }
        require(helper, asked[0] == 0, "asked " + asked[0]);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void lootTableMixinApplied(GameTestHelper helper) {
        require(helper, MixinAudit.isApplied("LootTableMixin"), "LootTableMixin was not applied");
        helper.succeed();
    }
}
