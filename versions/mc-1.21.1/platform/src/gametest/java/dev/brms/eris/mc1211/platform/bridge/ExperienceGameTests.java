// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.BlockExperience;
import dev.brms.eris.bridge.ExperienceHooks;
import dev.brms.eris.bridge.ExperienceOrbBridge;
import dev.brms.eris.bridge.FurnaceExtract;
import dev.brms.eris.bridge.ItemMend;
import dev.brms.eris.bridge.LevelChange;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.MixinAudit;
import dev.brms.eris.mc1211.platform.PluginService;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.FurnaceResultSlot;
import net.minecraft.world.inventory.GrindstoneMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * ADR-071 track X1: the experience hooks. Each case counts the experience of the player and of the
 * orbs, and the damage of the mended item, before and after. A test subscribes, acts and closes in
 * one tick, so no other test meets its handler.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings({"try", "removal"}) // held subscriptions; the only way to a player in the level
public final class ExperienceGameTests {

    private static final String BATCH = "eris_experience";

    private static final BlockPos AT = new BlockPos(2, 2, 2);

    private ExperienceGameTests() {}

    private static ErisGameBridge bridge(GameTestHelper helper) {
        ErisGameBridge bridge = PluginService.bridge();
        if (bridge == null) {
            helper.fail("The plugin service has no live bridge");
        }
        return bridge;
    }

    private static ExperienceHooks hooks(GameTestHelper helper) {
        return bridge(helper).hooks().experience();
    }

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    private static <T> void equal(GameTestHelper helper, T actual, T expected, String what) {
        require(helper, expected.equals(actual), what + ": " + actual + " instead of " + expected);
    }

    private static ServerPlayer player(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.takeXpDelay = 0;
        player.teleportTo(
                helper.absolutePos(AT).getX() + 0.5,
                helper.absolutePos(AT).getY(),
                helper.absolutePos(AT).getZ() + 0.5);
        return player;
    }

    private static void leave(GameTestHelper helper, ServerPlayer player) {
        helper.getLevel().getServer().getPlayerList().remove(player);
    }

    private static List<ExperienceOrb> orbs(GameTestHelper helper) {
        return helper.getLevel()
                .getEntitiesOfClass(
                        ExperienceOrb.class, new AABB(helper.absolutePos(AT)).inflate(3));
    }

    private static int lying(GameTestHelper helper) {
        return orbs(helper).stream().mapToInt(ExperienceOrbs::total).sum();
    }

    private static void sweep(GameTestHelper helper) {
        orbs(helper).forEach(ExperienceOrb::discard);
    }

    private static ExperienceOrb orb(GameTestHelper helper, int value) {
        ServerLevel level = helper.getLevel();
        BlockPos pos = helper.absolutePos(AT);
        ExperienceOrb orb =
                new ExperienceOrb(
                        level, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, value);
        orb.setDeltaMovement(0, 0, 0);
        level.addFreshEntity(orb);
        return orb;
    }

    private static ItemStack pickaxe(GameTestHelper helper, int damage) {
        ItemStack stack = new ItemStack(Items.DIAMOND_PICKAXE);
        stack.enchant(
                helper.getLevel()
                        .registryAccess()
                        .lookupOrThrow(Registries.ENCHANTMENT)
                        .getOrThrow(Enchantments.MENDING),
                1);
        stack.setDamageValue(damage);
        return stack;
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void theExperienceMixinsAreApplied(GameTestHelper helper) {
        for (String mixin :
                List.of(
                        "ExperienceOrbTouchMixin",
                        "ExperienceLevelMixin",
                        "ExperienceFurnaceMixin",
                        "ExperienceGrindstoneMixin")) {
            require(helper, MixinAudit.isApplied(mixin), mixin + " was not applied");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aPickupIsAskedRefusedAndEdited(GameTestHelper helper) {
        ExperienceHooks hooks = hooks(helper);
        ServerPlayer player = player(helper);
        sweep(helper);
        try {
            ExperienceOrb orb = orb(helper, 7);
            try (Subscription s = hooks.pickup().subscribe(e -> e.cancelled(true))) {
                orb.playerTouch(player);
            }
            require(helper, orb.isAlive(), "the refused orb is gone");
            equal(helper, player.totalExperience + lying(helper), 7, "refused pickup");
            equal(helper, player.takeXpDelay, 0, "delay of a refused pickup");

            List<Integer> gains = new ArrayList<>();
            try (Subscription cooldown = hooks.cooldown().subscribe(e -> e.ticks(9));
                    Subscription gain =
                            hooks.gain()
                                    .subscribe(e -> {
                                        gains.add(e.amount());
                                        e.amount(20);
                                    })) {
                orb.playerTouch(player);
            }
            equal(helper, gains, List.of(7), "asked amounts");
            equal(helper, player.totalExperience, 20, "edited gain");
            equal(helper, player.takeXpDelay, 9, "edited delay");
            equal(helper, lying(helper), 0, "orbs left");

            player.takeXpDelay = 0;
            orb(helper, 3).playerTouch(player);
            equal(helper, player.totalExperience, 23, "gain without a listener");
            equal(helper, player.takeXpDelay, 2, "the game's delay");
        } finally {
            sweep(helper);
            leave(helper, player);
        }
        helper.succeed();
    }

    /** Orb of 10, pickaxe with 8 damage: the game repairs 8 for 4 and gives 6. */
    @GameTest(template = "empty", batch = BATCH)
    public static void mendingNeitherLosesNorDoublesExperience(GameTestHelper helper) {
        ExperienceHooks hooks = hooks(helper);
        ServerPlayer player = player(helper);
        sweep(helper);
        try {
            record Case(String name, Consumer<ItemMend> handler, int damage, int experience) {}
            List<Case> cases =
                    List.of(
                            new Case("accept", e -> {}, 0, 6),
                            new Case("cancel", e -> e.cancelled(true), 8, 10),
                            new Case("edit to 0", e -> e.repair(0), 8, 10),
                            new Case("edit huge", e -> e.repair(Integer.MAX_VALUE), 0, 6),
                            new Case("swapped item", e -> e.item().setCount(0), -1, 10));
            for (Case test : cases) {
                ItemStack stack = pickaxe(helper, 8);
                player.setItemInHand(InteractionHand.MAIN_HAND, stack);
                player.takeXpDelay = 0;
                int before = player.totalExperience;
                List<String> seen = new ArrayList<>();
                List<Integer> gains = new ArrayList<>();
                try (Subscription mend =
                                hooks.mend()
                                        .subscribe(e -> {
                                            seen.add(e.repair() + "/" + e.consumedExperience());
                                            test.handler().accept(e);
                                        });
                        Subscription gain = hooks.gain().subscribe(e -> gains.add(e.amount()))) {
                    orb(helper, 10).playerTouch(player);
                }
                equal(helper, seen, List.of("8/4"), test.name() + " asked");
                equal(helper, gains, List.of(test.experience()), test.name() + " gain amount");
                equal(
                        helper,
                        player.totalExperience - before,
                        test.experience(),
                        test.name() + " experience");
                if (test.damage() >= 0) {
                    equal(helper, stack.getDamageValue(), test.damage(), test.name() + " damage");
                }
                sweep(helper);
            }

            // A smaller repair is paid for in part, and the game asks again for what is left.
            ItemStack stack = pickaxe(helper, 8);
            player.setItemInHand(InteractionHand.MAIN_HAND, stack);
            player.takeXpDelay = 0;
            int before = player.totalExperience;
            List<Integer> asked = new ArrayList<>();
            try (Subscription mend =
                    hooks.mend()
                            .subscribe(e -> {
                                asked.add(e.repair());
                                if (asked.size() == 1) {
                                    e.repair(2);
                                }
                            })) {
                orb(helper, 10).playerTouch(player);
            }
            equal(helper, asked, List.of(8, 6), "asked repairs");
            equal(helper, stack.getDamageValue(), 0, "damage after a partial edit");
            // 1 paid for the edited 2, 3 for the 6 that were left.
            equal(helper, player.totalExperience - before, 6, "experience after a partial edit");

            // Without a listener the game is untouched.
            ItemStack plain = pickaxe(helper, 8);
            player.setItemInHand(InteractionHand.MAIN_HAND, plain);
            player.takeXpDelay = 0;
            before = player.totalExperience;
            orb(helper, 10).playerTouch(player);
            equal(helper, plain.getDamageValue(), 0, "vanilla damage");
            equal(helper, player.totalExperience - before, 6, "vanilla experience");
        } finally {
            sweep(helper);
            leave(helper, player);
        }
        helper.succeed();
    }

    /** {@code Player#giveExp} with mending, from a plugin. */
    @GameTest(template = "empty", batch = BATCH)
    public static void mendingFromPointsFiresTheSameEvent(GameTestHelper helper) {
        ExperienceHooks hooks = hooks(helper);
        ServerPlayer player = player(helper);
        sweep(helper);
        try {
            var wrapper = bridge(helper).wrap(player);
            ItemStack stack = pickaxe(helper, 8);
            player.setItemInHand(InteractionHand.MAIN_HAND, stack);
            try (Subscription s = hooks.mend().subscribe(e -> e.cancelled(true))) {
                equal(helper, wrapper.applyMending(10), 10, "left after a refusal");
            }
            equal(helper, stack.getDamageValue(), 8, "damage after a refusal");
            try (Subscription s = hooks.mend().subscribe(e -> e.repair(2))) {
                equal(helper, wrapper.applyMending(10), 9, "left after an edit");
            }
            equal(helper, stack.getDamageValue(), 6, "damage after an edit");
            try (Subscription s = hooks.mend().subscribe(e -> {})) {
                equal(helper, wrapper.applyMending(10), 7, "left after an allow");
            }
            equal(helper, stack.getDamageValue(), 0, "damage after an allow");
            equal(helper, orbs(helper).size(), 0, "orbs in the world");
        } finally {
            leave(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void orbsMergeOnlyWhenBothAreStillThere(GameTestHelper helper) {
        ExperienceHooks hooks = hooks(helper);
        sweep(helper);
        try {
            record Case(
                    String name,
                    Consumer<dev.brms.eris.bridge.OrbMerge> handler,
                    int orbs,
                    int experience) {}
            List<Case> cases =
                    List.of(
                            new Case("accept", e -> {}, 1, 10),
                            new Case("cancel", e -> e.cancelled(true), 2, 10),
                            new Case(
                                    "source removed",
                                    e -> ((McEntity) e.source()).handle().discard(),
                                    1,
                                    5));
            for (Case test : cases) {
                ExperienceOrb target = orb(helper, 5);
                ExperienceOrb source =
                        new ExperienceOrb(
                                helper.getLevel(), target.getX(), target.getY(), target.getZ(), 5);
                // Orbs merge only when their ids are equal modulo 40.
                source.setId(target.getId() + 40_000);
                helper.getLevel().addFreshEntity(source);
                target.tickCount = 1;
                List<String> asked = new ArrayList<>();
                try (Subscription s =
                        hooks.orbMerge()
                                .subscribe(e -> {
                                    asked.add("asked");
                                    test.handler().accept(e);
                                })) {
                    target.tick();
                }
                equal(helper, asked.size(), 1, test.name() + " asked");
                equal(helper, orbs(helper).size(), test.orbs(), test.name() + " orbs");
                equal(helper, lying(helper), test.experience(), test.name() + " experience");
                sweep(helper);
            }
        } finally {
            sweep(helper);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void anOrbIsReadAndWrittenAndKeepsALargeValueOverASave(GameTestHelper helper) {
        sweep(helper);
        try {
            ExperienceOrb orb = orb(helper, 7);
            ExperienceOrbBridge view = bridge(helper).entity(orb).experienceOrb().orElseThrow();
            ServerPlayer other = player(helper);
            boolean none = bridge(helper).entity(other).experienceOrb().isEmpty();
            leave(helper, other);
            require(helper, none, "a player is no orb");
            equal(helper, view.value(), 7, "value");
            equal(helper, view.count(), 1, "count");
            view.setCount(0);
            equal(helper, view.count(), 1, "a count below 1");
            view.setValue(-4);
            equal(helper, view.value(), 0, "a value below 0");
            view.setCount(3);
            view.setValue(40_000);
            CompoundTag saved = orb.saveWithoutId(new CompoundTag());
            equal(helper, saved.getShort("Value"), Short.MAX_VALUE, "the short beside it");
            ExperienceOrb loaded = new ExperienceOrb(EntityType.EXPERIENCE_ORB, helper.getLevel());
            loaded.load(saved);
            equal(helper, loaded.value, 40_000, "after a load");
            CompoundTag again = loaded.saveWithoutId(new CompoundTag());
            ExperienceOrb twice = new ExperienceOrb(EntityType.EXPERIENCE_ORB, helper.getLevel());
            twice.load(again);
            equal(helper, twice.value, 40_000, "after a second save");
            ExperienceOrb copy = new ExperienceOrb(EntityType.EXPERIENCE_ORB, helper.getLevel());
            copy.restoreFrom(orb);
            equal(helper, copy.value, 40_000, "the copy of a dimension change");
            // What /data merge writes wins over what was kept.
            saved.putShort("Value", (short) 5);
            loaded.load(saved);
            equal(helper, loaded.value, 5, "merged data");
            equal(
                    helper,
                    loaded.value == 5
                            && loaded.saveWithoutId(new CompoundTag()).contains("ErisValue"),
                    false,
                    "a key left behind");
            // An orb no plugin wrote saves as the game does, whatever a mod set.
            ExperienceOrb modded = orb(helper, 1);
            modded.value = 40_000;
            CompoundTag plain = modded.saveWithoutId(new CompoundTag());
            equal(helper, plain.contains("ErisValue"), false, "a key without a plugin");
            equal(helper, plain.getShort("Value"), (short) 40_000, "the game's own value");
            orb.discard();
            equal(helper, view.value(), 40_000, "a read after removal");
            view.setValue(1);
            view.setCount(9);
            equal(helper, orb.value, 40_000, "a write after removal");
            require(
                    helper,
                    MixinAudit.isApplied("ExperienceOrbDataMixin"),
                    "ExperienceOrbDataMixin was not applied");
        } finally {
            sweep(helper);
        }
        helper.succeed();
    }

    /** The orb that stays after a merge was a mod's; the one that went was a plugin's. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aLargeValueStaysKeptOverAMerge(GameTestHelper helper) {
        sweep(helper);
        try {
            ExperienceOrb target = orb(helper, 1);
            target.value = 40_000;
            ExperienceOrb source =
                    new ExperienceOrb(
                            helper.getLevel(), target.getX(), target.getY(), target.getZ(), 1);
            source.setId(target.getId() + 40_000);
            helper.getLevel().addFreshEntity(source);
            bridge(helper).entity(source).experienceOrb().orElseThrow().setValue(40_000);
            target.tickCount = 1;
            target.tick();
            equal(helper, orbs(helper).size(), 1, "merged");
            ExperienceOrb kept = new ExperienceOrb(EntityType.EXPERIENCE_ORB, helper.getLevel());
            kept.load(orbs(helper).get(0).saveWithoutId(new CompoundTag()));
            equal(helper, kept.value, 40_000, "after the merge and a load");
        } finally {
            sweep(helper);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void anOrbPaysWhatThePluginWrotePickupByPickup(GameTestHelper helper) {
        ExperienceHooks hooks = hooks(helper);
        ServerPlayer player = player(helper);
        sweep(helper);
        try {
            ExperienceOrb orb = orb(helper, 7);
            try (Subscription s =
                    hooks.pickup()
                            .subscribe(e -> {
                                ExperienceOrbBridge view = e.orb().experienceOrb().orElseThrow();
                                if (view.value() == 7) {
                                    view.setValue(5);
                                    view.setCount(2);
                                }
                            })) {
                orb.playerTouch(player);
                player.takeXpDelay = 0;
                equal(helper, player.totalExperience, 5, "the first pickup");
                require(helper, orb.isAlive(), "a pickup is left");
                orb.playerTouch(player);
            }
            equal(helper, player.totalExperience, 10, "both pickups");
            require(helper, !orb.isAlive(), "the orb stayed");
        } finally {
            sweep(helper);
            leave(helper, player);
        }
        helper.succeed();
    }

    /** A handler that changes one of the two values: a merge would make or destroy experience. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aMergeThatWouldChangeTheSumIsNotMade(GameTestHelper helper) {
        ExperienceHooks hooks = hooks(helper);
        sweep(helper);
        try {
            ExperienceOrb target = orb(helper, 5);
            ExperienceOrb source =
                    new ExperienceOrb(
                            helper.getLevel(), target.getX(), target.getY(), target.getZ(), 5);
            source.setId(target.getId() + 40_000);
            helper.getLevel().addFreshEntity(source);
            target.tickCount = 1;
            try (Subscription s =
                    hooks.orbMerge()
                            .subscribe(
                                    e -> e.source().experienceOrb().orElseThrow().setValue(11))) {
                target.tick();
            }
            equal(helper, orbs(helper).size(), 2, "orbs");
            equal(helper, lying(helper), 16, "experience");
        } finally {
            sweep(helper);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aCooldownAPluginSetsIsAskedAsItsOwn(GameTestHelper helper) {
        ExperienceHooks hooks = hooks(helper);
        ServerPlayer player = player(helper);
        try {
            PlayerBridge wrapped = bridge(helper).wrap(player);
            wrapped.setExperienceCooldown(6);
            equal(helper, player.takeXpDelay, 6, "without a listener");
            equal(helper, wrapped.experienceCooldown(), 6, "read");
            wrapped.setExperienceCooldown(-3);
            equal(helper, player.takeXpDelay, 0, "below 0");
            List<String> seen = new ArrayList<>();
            try (Subscription s =
                    hooks.cooldown()
                            .subscribe(e -> {
                                seen.add(e.reason() + " " + e.ticks());
                                e.ticks(e.ticks() == 8 ? 9 : -5);
                            })) {
                wrapped.setExperienceCooldown(8);
                equal(helper, player.takeXpDelay, 9, "the answer");
                wrapped.setExperienceCooldown(4);
                equal(helper, player.takeXpDelay, 0, "a negative answer");
            }
            equal(helper, seen, List.of("PLUGIN 8", "PLUGIN 4"), "asked");
        } finally {
            leave(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aLevelIsReportedOnceATick(GameTestHelper helper) {
        ExperienceHooks hooks = hooks(helper);
        ServerPlayer player = player(helper);
        try {
            List<String> seen = new ArrayList<>();
            Consumer<LevelChange> handler =
                    e -> {
                        seen.add(e.oldLevel() + ">" + e.newLevel());
                        if (e.newLevel() == 3) {
                            player.giveExperienceLevels(4);
                        }
                    };
            try (Subscription s = hooks.level().subscribe(handler)) {
                player.doTick();
                equal(helper, seen, List.of(), "the first tick");
                player.giveExperienceLevels(1);
                player.giveExperienceLevels(2);
                player.doTick();
                player.doTick();
            }
            // As on Paper, the level the handler set is not reported again.
            equal(helper, seen, List.of("0>3"), "reports");
            equal(helper, player.experienceLevel, 7, "level");
        } finally {
            leave(helper, player);
        }
        helper.succeed();
    }

    private static AbstractFurnaceBlockEntity furnace(GameTestHelper helper) {
        helper.setBlock(AT, Blocks.AIR);
        helper.setBlock(AT, Blocks.FURNACE);
        AbstractFurnaceBlockEntity furnace = helper.getBlockEntity(AT);
        // 1.0 experience each: ten are exactly 10, with no random rest.
        var recipe =
                helper.getLevel()
                        .getRecipeManager()
                        .byKey(
                                ResourceLocation.withDefaultNamespace(
                                        "gold_ingot_from_smelting_raw_gold"))
                        .orElseThrow();
        for (int i = 0; i < 10; i++) {
            furnace.setRecipeUsed(recipe);
        }
        return furnace;
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aBrokenFurnacePaysWhatThePluginSays(GameTestHelper helper) {
        var hook = bridge(helper).blocks().hooks().experience();
        sweep(helper);
        try {
            for (int[] test : new int[][] {{10, 10}, {3, 3}, {0, 0}, {25, 25}}) {
                furnace(helper);
                List<Integer> asked = new ArrayList<>();
                try (Subscription s =
                        hook.subscribe(e -> {
                            asked.add(e.amount());
                            e.amount(test[0]);
                        })) {
                    helper.setBlock(AT, Blocks.AIR);
                }
                equal(helper, asked, List.of(10), "asked for " + test[0]);
                equal(helper, lying(helper), test[1], "orbs for " + test[0]);
                sweep(helper);
            }
            furnace(helper);
            helper.setBlock(AT, Blocks.AIR);
            equal(helper, lying(helper), 10, "without a listener");
        } finally {
            sweep(helper);
        }
        helper.succeed();
    }

    /** A take raises the extract event alone, with or without a listener for it. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aTakeIsNeverReportedAsBlockExperience(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerPlayer player = player(helper);
        sweep(helper);
        try {
            for (boolean extract : new boolean[] {true, false}) {
                AbstractFurnaceBlockEntity furnace = furnace(helper);
                furnace.setItem(2, new ItemStack(Items.GOLD_INGOT, 10));
                List<BlockExperience> asked = new ArrayList<>();
                List<FurnaceExtract> takes = new ArrayList<>();
                Subscription taking =
                        extract
                                ? bridge.inventoryHooks().furnaces().extract().subscribe(takes::add)
                                : null;
                try (Subscription s = bridge.blocks().hooks().experience().subscribe(asked::add)) {
                    FurnaceResultSlot slot = new FurnaceResultSlot(player, furnace, 2, 0, 0);
                    ItemStack taken = slot.remove(10);
                    slot.onTake(player, taken);
                } finally {
                    if (taking != null) {
                        taking.close();
                    }
                }
                equal(helper, asked.size(), 0, "block experience of a take " + extract);
                equal(helper, takes.size(), extract ? 1 : 0, "extracts " + extract);
                equal(helper, lying(helper), 10, "orbs of a take " + extract);
                sweep(helper);
            }
        } finally {
            sweep(helper);
            leave(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aGrindstonePaysWhatThePluginSays(GameTestHelper helper) {
        var hook = bridge(helper).blocks().hooks().experience();
        ServerPlayer player = player(helper);
        sweep(helper);
        try {
            helper.setBlock(AT, Blocks.GRINDSTONE);
            GrindstoneMenu menu =
                    new GrindstoneMenu(
                            1,
                            player.getInventory(),
                            ContainerLevelAccess.create(helper.getLevel(), helper.absolutePos(AT)));
            for (int edit : new int[] {-1, 4, 0}) {
                menu.getSlot(0).set(pickaxe(helper, 0));
                ItemStack result = menu.getSlot(2).getItem().copy();
                require(helper, !result.isEmpty(), "the grindstone has no result");
                List<Integer> asked = new ArrayList<>();
                try (Subscription s =
                        hook.subscribe(e -> {
                            asked.add(e.amount());
                            if (edit >= 0) {
                                e.amount(edit);
                            }
                        })) {
                    menu.getSlot(2).onTake(player, result);
                }
                equal(helper, asked.size(), 1, "asked, edit " + edit);
                require(helper, asked.get(0) > 0, "no experience for a curse-free enchantment");
                equal(helper, lying(helper), edit < 0 ? asked.get(0) : edit, "orbs, edit " + edit);
                require(helper, menu.getSlot(0).getItem().isEmpty(), "the input stayed");
                sweep(helper);
            }
        } finally {
            sweep(helper);
            leave(helper, player);
        }
        helper.succeed();
    }

    /** A block break carries its experience in {@code BlockBreakEvent}, never this hook. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aBrokenOreIsNotAskedAsBlockExperience(GameTestHelper helper) {
        var hook = bridge(helper).blocks().hooks().experience();
        ServerPlayer player = player(helper);
        sweep(helper);
        try {
            player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_PICKAXE));
            helper.setBlock(AT, Blocks.DIAMOND_ORE);
            List<BlockExperience> asked = new ArrayList<>();
            try (Subscription s = hook.subscribe(asked::add)) {
                require(
                        helper,
                        player.gameMode.destroyBlock(helper.absolutePos(AT)),
                        "the ore was not broken");
            }
            equal(helper, asked.size(), 0, "asked for a broken ore");
            require(helper, lying(helper) > 0, "the ore dropped no experience");
        } finally {
            sweep(helper);
            leave(helper, player);
        }
        helper.succeed();
    }

    /** Paper keeps the player object over a respawn, so a lost level is reported. */
    @GameTest(template = "empty", batch = BATCH)
    public static void theLevelLostByDyingIsReported(GameTestHelper helper) {
        ExperienceHooks hooks = hooks(helper);
        ServerPlayer player = player(helper);
        ServerPlayer next = player;
        try {
            List<String> seen = new ArrayList<>();
            try (Subscription s =
                    hooks.level().subscribe(e -> seen.add(e.oldLevel() + ">" + e.newLevel()))) {
                player.giveExperienceLevels(5);
                player.doTick();
                next =
                        helper.getLevel()
                                .getServer()
                                .getPlayerList()
                                .respawn(
                                        player,
                                        false,
                                        net.minecraft.world.entity.Entity.RemovalReason.KILLED);
                next.doTick();
                next.doTick();
            }
            equal(helper, seen, List.of("5>0"), "reports");
        } finally {
            leave(helper, next);
        }
        helper.succeed();
    }

    /** An edit that costs nothing, or little, must not recurse once per point of damage. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aSmallerRepairCannotRecurseDeep(GameTestHelper helper) {
        ExperienceHooks hooks = hooks(helper);
        ServerPlayer player = player(helper);
        sweep(helper);
        try {
            // {edited repair, questions, repaired, experience for the player} for an orb of 2477.
            for (int[] test : new int[][] {{1, 1, 1, 2477}, {2, 64, 128, 2477 - 64}}) {
                ItemStack stack = pickaxe(helper, 0);
                stack.set(net.minecraft.core.component.DataComponents.MAX_DAMAGE, 100_000);
                stack.setDamageValue(50_000);
                player.setItemInHand(InteractionHand.MAIN_HAND, stack);
                player.takeXpDelay = 0;
                int before = player.totalExperience;
                List<Integer> asked = new ArrayList<>();
                try (Subscription s =
                        hooks.mend()
                                .subscribe(e -> {
                                    asked.add(e.repair());
                                    e.repair(test[0]);
                                })) {
                    orb(helper, 2477).playerTouch(player);
                }
                equal(helper, asked.size(), test[1], "questions for " + test[0]);
                equal(helper, 50_000 - stack.getDamageValue(), test[2], "repair " + test[0]);
                equal(helper, player.totalExperience - before, test[3], "experience " + test[0]);
                sweep(helper);
            }
        } finally {
            sweep(helper);
            leave(helper, player);
        }
        helper.succeed();
    }

    /** Closing the window in the event gives neither the input back nor a second item. */
    @GameTest(template = "empty", batch = BATCH)
    public static void closingTheGrindstoneInItsEventDuplicatesNothing(GameTestHelper helper) {
        var hook = bridge(helper).blocks().hooks().experience();
        ServerPlayer player = player(helper);
        sweep(helper);
        try {
            helper.setBlock(AT, Blocks.GRINDSTONE);
            for (var click :
                    List.of(
                            net.minecraft.world.inventory.ClickType.PICKUP,
                            net.minecraft.world.inventory.ClickType.QUICK_MOVE)) {
                player.getInventory().clearContent();
                GrindstoneMenu menu =
                        new GrindstoneMenu(
                                1,
                                player.getInventory(),
                                ContainerLevelAccess.create(
                                        helper.getLevel(), helper.absolutePos(AT)));
                player.containerMenu = menu;
                menu.getSlot(0).set(pickaxe(helper, 0));
                List<String> asked = new ArrayList<>();
                try (Subscription s =
                        hook.subscribe(e -> {
                            asked.add("asked");
                            player.closeContainer();
                        })) {
                    menu.clicked(2, 0, click, player);
                }
                equal(helper, asked.size(), 1, "asked on " + click);
                require(helper, player.containerMenu == player.inventoryMenu, "still open");
                int pickaxes =
                        player.getInventory().countItem(Items.DIAMOND_PICKAXE)
                                + menu.getCarried().getCount()
                                + menu.getSlot(0).getItem().getCount()
                                + menu.getSlot(1).getItem().getCount();
                equal(helper, pickaxes, 1, "pickaxes after " + click);
                sweep(helper);
            }
        } finally {
            sweep(helper);
            leave(helper, player);
        }
        helper.succeed();
    }
}
