// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.DeathDrops;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.PlayerDeath;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.MixinAudit;
import dev.brms.eris.mc1211.platform.PluginService;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.util.Unit;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The death of a real player (ADR-044 section 4a). Every test names its stacks and counts them
 * everywhere they can be: on the ground, in the inventory and in the plugin's store. Each name must
 * come out exactly as often as Paper would have it.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings("try") // a subscription is held open, not called
public final class PlayerDeathGameTests {

    private static final String BATCH = "eris_player_death";

    private PlayerDeathGameTests() {}

    // --- fixture -----------------------------------------------------------------------------

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    private static ErisGameBridge bridge(GameTestHelper helper) {
        ErisGameBridge bridge = PluginService.bridge();
        if (bridge == null) {
            helper.fail("The plugin service has no live bridge");
        }
        return bridge;
    }

    private static Vec3 spot(GameTestHelper helper) {
        return Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(2, 3, 2)));
    }

    private static ItemStack named(String name, Item item, int count) {
        ItemStack stack = new ItemStack(item, count);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(name));
        return stack;
    }

    private static ItemSnapshot snapshot(GameTestHelper helper, ItemStack stack) {
        return bridge(helper).itemCodec().snapshot(stack);
    }

    private static String describe(ItemStack stack) {
        return stack.getHoverName().getString() + " x" + stack.getCount();
    }

    /** One test's player and everything that holds an item of it. */
    private static final class Victim {
        final GameTestHelper helper;
        final ServerPlayer player;
        final String tag;
        final List<ItemStack> store = new ArrayList<>();
        final List<PlayerDeath> deaths = new ArrayList<>();

        Victim(GameTestHelper helper, String tag) {
            this.helper = helper;
            this.tag = tag;
            UUID id = UUID.randomUUID();
            CommonListenerCookie cookie =
                    CommonListenerCookie.createInitial(
                            new GameProfile(id, "eris-p-" + id.toString().substring(0, 8)), false);
            player =
                    new ServerPlayer(
                            helper.getLevel().getServer(),
                            helper.getLevel(),
                            cookie.gameProfile(),
                            cookie.clientInformation());
            Connection connection = new Connection(PacketFlow.SERVERBOUND);
            new EmbeddedChannel(connection);
            helper.getLevel()
                    .getServer()
                    .getPlayerList()
                    .placeNewPlayer(connection, player, cookie);
            player.setGameMode(GameType.SURVIVAL);
            Vec3 at = spot(helper);
            player.moveTo(at.x, at.y, at.z);
        }

        Inventory inventory() {
            return player.getInventory();
        }

        ItemStack give(int slot, String name, Item item, int count) {
            ItemStack stack = named(tag + name, item, count);
            inventory().setItem(slot, stack);
            return stack;
        }

        /** Listens for this player's death only; nothing is asserted inside the handler. */
        Subscription listen(Consumer<PlayerDeath> act) {
            UUID id = player.getUUID();
            return bridge(helper)
                    .entityHooks()
                    .playerDeath()
                    .subscribe(event -> {
                        if (event.player().uuid().equals(id)) {
                            deaths.add(event);
                            act.accept(event);
                        }
                    });
        }

        void die(Consumer<PlayerDeath> act) {
            try (var subscription = listen(act)) {
                player.kill();
            }
        }

        List<ItemEntity> lying() {
            return helper
                    .getLevel()
                    .getEntitiesOfClass(
                            ItemEntity.class, new AABB(spot(helper), spot(helper)).inflate(3))
                    .stream()
                    .filter(e -> e.getItem().getHoverName().getString().startsWith(tag))
                    .toList();
        }

        /** Every stack of the test, wherever it is, in one sorted list. */
        List<String> everywhere() {
            List<String> all = new ArrayList<>();
            lying().forEach(e -> all.add("ground " + describe(e.getItem())));
            for (int slot = 0; slot < inventory().getContainerSize(); slot++) {
                if (!inventory().getItem(slot).isEmpty()) {
                    all.add("inventory " + describe(inventory().getItem(slot)));
                }
            }
            store.forEach(stack -> all.add("store " + describe(stack)));
            return all.stream().sorted().toList();
        }

        /** Asserts where every stack is; {@code expected} without the tag, in any order. */
        void expect(String what, String... expected) {
            List<String> wanted = new ArrayList<>();
            for (String entry : expected) {
                int space = entry.indexOf(' ');
                wanted.add(entry.substring(0, space + 1) + tag + entry.substring(space + 1));
            }
            wanted.sort(null);
            require(
                    helper,
                    everywhere().equals(wanted),
                    what + ": expected " + wanted + " got " + everywhere());
        }

        void leave() {
            lying().forEach(ItemEntity::discard);
            player.server.getPlayerList().remove(player);
        }

        /** A grave plugin's copy of the whole inventory. */
        void storeContents() {
            for (int slot = 0; slot < inventory().getContainerSize(); slot++) {
                if (!inventory().getItem(slot).isEmpty()) {
                    store.add(inventory().getItem(slot).copy());
                }
            }
        }
    }

    private static void removeAll(DeathDrops drops) {
        for (int i = 0; i < drops.size(); i++) {
            drops.remove(i);
        }
    }

    /** Six stacks over the three compartments of the inventory. */
    private static Victim six(GameTestHelper helper, String tag) {
        Victim victim = new Victim(helper, tag);
        victim.give(0, "a", Items.STONE, 1);
        victim.give(1, "b", Items.DIRT, 2);
        victim.give(9, "c", Items.SAND, 3);
        victim.give(35, "d", Items.GLASS, 4);
        victim.give(36, "e", Items.IRON_BOOTS, 1);
        victim.give(40, "f", Items.SHIELD, 1);
        return victim;
    }

    private static final String[] STORED = {
        "store a x1", "store b x2", "store c x3", "store d x4", "store e x1", "store f x1"
    };

    private static final String[] FALLEN = {
        "ground a x1", "ground b x2", "ground c x3", "ground d x4", "ground e x1", "ground f x1"
    };

    @GameTest(template = "empty", batch = BATCH)
    public static void livingDeathMixinIsApplied(GameTestHelper helper) {
        require(helper, MixinAudit.isApplied("LivingDeathMixin"), "LivingDeathMixin");
        helper.succeed();
    }

    // --- the list ----------------------------------------------------------------------------

    @GameTest(template = "empty", batch = BATCH)
    public static void fortyOneStacksAreListedAndDropped(GameTestHelper helper) {
        Victim victim = new Victim(helper, "p41-");
        require(helper, victim.inventory().getContainerSize() == 41, "inventory size");
        String[] expected = new String[41];
        for (int i = 0; i < 41; i++) {
            victim.give(i, "s" + i, Items.STONE, i + 1);
            expected[i] = "ground s" + i + " x" + (i + 1);
        }
        List<Integer> sizes = new ArrayList<>();
        victim.die(event -> sizes.add(event.drops().size()));
        require(helper, sizes.equals(List.of(41)), "sizes " + sizes);
        victim.expect("41 stacks", expected);
        victim.leave();
        helper.succeed();
    }

    /** Without an edit nothing is written and the game drops its own objects. */
    @GameTest(template = "empty", batch = BATCH)
    public static void withoutAnEditTheGameDropsItsOwnStacks(GameTestHelper helper) {
        Victim victim = six(helper, "n-");
        List<ItemStack> own = new ArrayList<>();
        for (int slot = 0; slot < 41; slot++) {
            if (!victim.inventory().getItem(slot).isEmpty()) {
                own.add(victim.inventory().getItem(slot));
            }
        }
        victim.die(event -> event.drops().original(0));
        victim.expect("unedited", FALLEN);
        List<ItemEntity> lying = victim.lying();
        for (ItemStack stack : own) {
            require(
                    helper,
                    lying.stream().anyMatch(e -> e.getItem() == stack),
                    "not the game's own stack: " + describe(stack));
        }
        victim.leave();
        helper.succeed();
    }

    // --- grave plugins -----------------------------------------------------------------------

    @GameTest(template = "empty", batch = BATCH)
    public static void graveThatStoresAndClearsBoth(GameTestHelper helper) {
        Victim victim = six(helper, "g1-");
        victim.die(event -> {
            victim.storeContents();
            victim.inventory().clearContent();
            removeAll(event.drops());
        });
        victim.expect("grave 1", STORED);
        victim.leave();
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void graveThatClearsAndKeepsTheInventory(GameTestHelper helper) {
        Victim victim = six(helper, "g2-");
        victim.die(event -> {
            victim.storeContents();
            victim.inventory().clearContent();
            event.keepInventory(true);
            removeAll(event.drops());
        });
        victim.expect("grave 2", STORED);
        victim.leave();
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void fullGraveLeavesTheRestToDrop(GameTestHelper helper) {
        Victim victim = six(helper, "g3-");
        victim.die(event -> {
            victim.storeContents();
            ItemStack e = victim.store.remove(4);
            ItemStack f = victim.store.remove(4);
            victim.inventory().clearContent();
            event.keepInventory(true);
            removeAll(event.drops());
            event.drops().add(snapshot(helper, e));
            event.drops().add(snapshot(helper, f));
        });
        victim.expect(
                "full grave",
                "store a x1",
                "store b x2",
                "store c x3",
                "store d x4",
                "ground e x1",
                "ground f x1");
        victim.leave();
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void storingAndClearingOnlyTheDrops(GameTestHelper helper) {
        Victim victim = six(helper, "g4-");
        victim.die(event -> {
            victim.storeContents();
            event.drops().size();
            removeAll(event.drops());
        });
        victim.expect("only the drops cleared", STORED);
        victim.leave();
        helper.succeed();
    }

    /** The list was never read before the inventory was emptied, and is still complete. */
    @GameTest(template = "empty", batch = BATCH)
    public static void clearingOnlyTheInventoryStillDropsTheList(GameTestHelper helper) {
        Victim victim = six(helper, "g5-");
        List<String> read = new ArrayList<>();
        victim.die(event -> {
            victim.inventory().clearContent();
            for (int i = 0; i < event.drops().size(); i++) {
                read.add(describe((ItemStack) event.drops().original(i).origin().nativeHandle()));
            }
        });
        require(helper, read.size() == 6, "read " + read);
        victim.expect("only the inventory cleared", FALLEN);
        victim.leave();
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aListedStackMovedToAnotherSlotFallsOnce(GameTestHelper helper) {
        Victim victim = six(helper, "mv-");
        victim.die(event -> {
            Inventory inventory = victim.inventory();
            // The same object, and a copy.
            inventory.setItem(20, inventory.getItem(0));
            inventory.setItem(0, ItemStack.EMPTY);
            inventory.setItem(21, inventory.getItem(1).copy());
            inventory.setItem(1, ItemStack.EMPTY);
        });
        victim.expect("moved", FALLEN);
        victim.leave();
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aStackChangedInPlaceIsNotRestored(GameTestHelper helper) {
        Victim victim = six(helper, "ip-");
        victim.die(event -> {
            ItemStack glass = victim.inventory().getItem(35);
            victim.store.add(glass.split(3));
        });
        victim.expect(
                "changed in place",
                "ground a x1",
                "ground b x2",
                "ground c x3",
                "ground d x1",
                "ground e x1",
                "ground f x1",
                "store d x3");
        victim.leave();
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void removeReplaceAndAdd(GameTestHelper helper) {
        Victim victim = six(helper, "e-");
        victim.die(event -> {
            event.drops().remove(0);
            event.drops().replace(1, snapshot(helper, named("e-new", Items.GOLD_INGOT, 7)));
            event.drops().add(snapshot(helper, named("e-add", Items.EMERALD, 2)));
        });
        victim.expect(
                "edited",
                "ground new x7",
                "ground add x2",
                "ground c x3",
                "ground d x4",
                "ground e x1",
                "ground f x1");
        victim.leave();
        helper.succeed();
    }

    // --- the other rows of the table ---------------------------------------------------------

    @GameTest(template = "empty", batch = BATCH)
    public static void keepingAgainstTheRuleDropsEveryItemOnce(GameTestHelper helper) {
        Victim untouched = six(helper, "k1-");
        untouched.die(event -> event.keepInventory(true));
        untouched.expect("kept, untouched", FALLEN);
        untouched.leave();

        Victim cleared = six(helper, "k2-");
        cleared.die(event -> {
            cleared.inventory().clearContent();
            event.keepInventory(true);
        });
        cleared.expect("kept, cleared, list untouched", FALLEN);
        cleared.leave();

        Victim twins = new Victim(helper, "k3-");
        twins.give(0, "t", Items.STONE, 3);
        twins.give(1, "t", Items.STONE, 3);
        twins.give(2, "r", Items.DIRT, 3);
        twins.die(event -> {
            twins.inventory().setItem(1, ItemStack.EMPTY);
            event.drops().replace(2, snapshot(helper, named("k3-n", Items.GOLD_INGOT, 1)));
            event.keepInventory(true);
        });
        twins.expect(
                "kept, one twin gone and a replacement",
                "ground t x3",
                "ground t x3",
                "ground r x3",
                "ground n x1");
        twins.leave();
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aCancelledDeathDiscardsEveryEdit(GameTestHelper helper) {
        Victim victim = six(helper, "c-");
        victim.die(event -> {
            removeAll(event.drops());
            event.drops().add(snapshot(helper, named("c-add", Items.EMERALD, 2)));
            event.cancelled(true);
        });
        victim.expect("cancelled", FALLEN);
        victim.leave();
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void itemsToKeepFallOnce(GameTestHelper helper) {
        Victim victim = new Victim(helper, "ik-");
        victim.give(0, "t", Items.STONE, 3);
        victim.give(1, "t", Items.STONE, 3);
        victim.die(event ->
                event.itemsToKeep(
                        List.of(
                                snapshot(helper, named("ik-t", Items.STONE, 3)),
                                snapshot(helper, named("ik-none", Items.DIRT, 9)))));
        victim.expect("one match, one without", "ground t x3", "ground t x3", "ground none x9");
        victim.leave();

        // The soulbound form: out of the drops, into the items to keep.
        Victim soul = six(helper, "so-");
        soul.die(event -> {
            event.drops().remove(0);
            event.itemsToKeep(List.of(snapshot(helper, soul.inventory().getItem(0).copy())));
        });
        soul.expect("soulbound", FALLEN);
        soul.leave();

        // A kept stack in the slot of a different listed one: both exist.
        Victim taken = new Victim(helper, "tk-");
        taken.give(0, "a", Items.STONE, 3);
        taken.die(event -> {
            ItemStack other = named("tk-o", Items.DIRT, 1);
            taken.inventory().setItem(0, other);
            event.itemsToKeep(List.of(snapshot(helper, other)));
        });
        taken.expect("slot taken", "ground a x3", "ground o x1");
        taken.leave();
        helper.succeed();
    }

    /**
     * Two equal stacks, one of them taken from the drops or replaced there and asked to be kept:
     * Paper keeps one and drops what is listed, so nothing may be taken for the other.
     */
    @GameTest(template = "empty", batch = BATCH)
    public static void aKeptTwinDoesNotTakeTheOtherOne(GameTestHelper helper) {
        for (int removed = 0; removed < 2; removed++) {
            Victim twins = new Victim(helper, "tw" + removed + "-");
            twins.give(0, "t", Items.STONE, 3);
            twins.give(1, "t", Items.STONE, 3);
            int index = removed;
            twins.die(event -> {
                event.drops().remove(index);
                event.itemsToKeep(
                        List.of(snapshot(helper, twins.inventory().getItem(index).copy())));
            });
            twins.expect("twin " + removed + " removed", "ground t x3", "ground t x3");
            twins.leave();
        }
        for (int replaced = 0; replaced < 2; replaced++) {
            String tag = "tr" + replaced + "-";
            Victim twins = new Victim(helper, tag);
            twins.give(0, "t", Items.STONE, 3);
            twins.give(1, "t", Items.STONE, 3);
            int index = replaced;
            twins.die(event -> {
                event.itemsToKeep(List.of(snapshot(helper, twins.inventory().getItem(0).copy())));
                event.drops().replace(index, snapshot(helper, named(tag + "r", Items.DIRT, 1)));
            });
            twins.expect(
                    "twin " + replaced + " replaced", "ground t x3", "ground t x3", "ground r x1");
            twins.leave();
        }
        Victim single = new Victim(helper, "on-");
        single.give(0, "t", Items.STONE, 3);
        single.die(event ->
                event.itemsToKeep(List.of(snapshot(helper, single.inventory().getItem(0).copy()))));
        single.expect("listed and kept", "ground t x3");
        single.leave();
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void theKeepInventoryRule(GameTestHelper helper) {
        GameRules.BooleanValue rule =
                helper.getLevel().getGameRules().getRule(GameRules.RULE_KEEPINVENTORY);
        boolean before = rule.get();
        rule.set(true, helper.getLevel().getServer());
        try {
            Victim silent = six(helper, "r1-");
            silent.die(event -> {});
            require(helper, silent.deaths.size() == 1, "events " + silent.deaths.size());
            require(helper, silent.deaths.get(0).gameKeepsInventory(), "gameKeepsInventory");
            require(helper, silent.deaths.get(0).drops().size() == 0, "drops listed");
            silent.expect(
                    "rule, no answer",
                    "inventory a x1",
                    "inventory b x2",
                    "inventory c x3",
                    "inventory d x4",
                    "inventory e x1",
                    "inventory f x1");
            silent.leave();

            Victim grave = six(helper, "r2-");
            grave.die(event -> {
                grave.storeContents();
                event.keepInventory(false);
                event.drops().add(snapshot(helper, named("r2-add", Items.EMERALD, 2)));
            });
            List<String> expected = new ArrayList<>(List.of(STORED));
            expected.add("ground add x2");
            grave.expect("rule, keepInventory(false)", expected.toArray(String[]::new));
            grave.leave();
        } finally {
            rule.set(before, helper.getLevel().getServer());
        }
        helper.succeed();
    }

    /** The table itself, without a world: slots written, stacks that fall and the WARN. */
    @GameTest(template = "empty", batch = BATCH)
    public static void thePlanWarnsOnlyWhereItCannotObey(GameTestHelper helper) {
        ItemStack a = new ItemStack(Items.STONE, 3);
        ItemStack b = a.copy();
        ItemStack[] full = {a, ItemStack.EMPTY};
        ItemStack[] empty = {ItemStack.EMPTY, ItemStack.EMPTY};
        int[] slots = {0};
        ItemStack[] wants = {a};
        ItemStack[] none = {null};
        record Case(
                String name,
                ItemStack[] current,
                PlayerDeathPlan.Answer answer,
                boolean gameKeeps,
                boolean unsupported,
                int falls,
                int writes) {}
        List<Case> cases =
                List.of(
                        new Case(
                                "no edit",
                                full,
                                answer(slots, wants, List.of(), false, false),
                                false,
                                false,
                                0,
                                0),
                        new Case(
                                "removed",
                                full,
                                answer(slots, none, List.of(), false, false),
                                false,
                                false,
                                0,
                                1),
                        new Case(
                                "cleared",
                                empty,
                                answer(slots, wants, List.of(), false, false),
                                false,
                                false,
                                0,
                                1),
                        new Case(
                                "cancelled",
                                full,
                                answer(slots, wants, List.of(), true, false),
                                false,
                                true,
                                0,
                                0),
                        new Case(
                                "kept by the rule",
                                full,
                                answer(new int[0], new ItemStack[0], List.of(), false, true),
                                true,
                                false,
                                0,
                                0),
                        new Case(
                                "kept against it",
                                full,
                                answer(slots, wants, List.of(), false, true),
                                false,
                                true,
                                0,
                                0),
                        new Case(
                                "kept, already emptied",
                                empty,
                                answer(slots, none, List.of(), false, true),
                                false,
                                false,
                                0,
                                0),
                        new Case(
                                "items to keep",
                                full,
                                answer(slots, wants, List.of(a.copy()), false, false),
                                false,
                                true,
                                0,
                                0),
                        new Case(
                                "kept twin, first removed",
                                new ItemStack[] {a, b},
                                answer(
                                        new int[] {0, 1},
                                        new ItemStack[] {null, b},
                                        List.of(a.copy()),
                                        false,
                                        false),
                                false,
                                true,
                                0,
                                0),
                        new Case(
                                "kept twin, second removed",
                                new ItemStack[] {a, b},
                                answer(
                                        new int[] {0, 1},
                                        new ItemStack[] {a, null},
                                        List.of(a.copy()),
                                        false,
                                        false),
                                false,
                                true,
                                0,
                                0));
        for (Case each : cases) {
            PlayerDeathPlan plan =
                    PlayerDeathPlan.of(
                            each.current(),
                            each.answer(),
                            each.gameKeeps(),
                            each.gameKeeps(),
                            ErisPlayerDeathHook::vanishes);
            int writes = 0;
            for (ItemStack write : plan.writes()) {
                writes += write == null ? 0 : 1;
            }
            require(
                    helper,
                    plan.unsupported() == each.unsupported()
                            && plan.falls().size() == each.falls()
                            && writes == each.writes(),
                    each.name() + ": " + plan.unsupported() + " " + plan.falls() + " " + writes);
        }
        helper.succeed();
    }

    private static PlayerDeathPlan.Answer answer(
            int[] slots, ItemStack[] wants, List<ItemStack> keep, boolean cancelled, boolean kept) {
        return new PlayerDeathPlan.Answer(slots, wants, List.of(), keep, cancelled, kept);
    }

    // --- mods, special stacks and special players --------------------------------------------

    @GameTest(template = "empty", batch = BATCH)
    public static void aLateModCanStillPreventTheDeath(GameTestHelper helper) {
        Victim victim = six(helper, "lm-");
        Consumer<LivingDeathEvent> late =
                event -> {
                    if (event.getEntity() == victim.player) {
                        event.setCanceled(true);
                    }
                };
        try (var subscription =
                victim.listen(event -> {
                    removeAll(event.drops());
                    victim.inventory().clearContent();
                })) {
            NeoForge.EVENT_BUS.addListener(
                    EventPriority.LOWEST, false, LivingDeathEvent.class, late);
            victim.player.kill();
        } finally {
            NeoForge.EVENT_BUS.unregister(late);
        }
        require(helper, victim.deaths.isEmpty(), "events " + victim.deaths.size());
        victim.expect(
                "prevented",
                "inventory a x1",
                "inventory b x2",
                "inventory c x3",
                "inventory d x4",
                "inventory e x1",
                "inventory f x1");
        victim.leave();
        helper.succeed();
    }

    /** A mod sees the drops after the plugins' edits, and keeps the last word on them. */
    @GameTest(template = "empty", batch = BATCH)
    public static void modsDecideAfterThePlugins(GameTestHelper helper) {
        Victim victim = six(helper, "md-");
        List<String> seen = new ArrayList<>();
        Consumer<LivingDropsEvent> mod =
                event -> {
                    if (event.getEntity() != victim.player) {
                        return;
                    }
                    event.getDrops().forEach(e -> seen.add(e.getItem().getHoverName().getString()));
                    event.getDrops().removeIf(e -> e.getItem().is(Items.SAND));
                    Vec3 at = spot(helper);
                    event.getDrops()
                            .add(
                                    new ItemEntity(
                                            helper.getLevel(),
                                            at.x,
                                            at.y,
                                            at.z,
                                            named("md-mod", Items.EMERALD, 1),
                                            0,
                                            0,
                                            0));
                };
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, LivingDropsEvent.class, mod);
        try {
            victim.die(event -> {
                victim.store.add(victim.inventory().getItem(0).copy());
                event.drops().remove(0);
            });
        } finally {
            NeoForge.EVENT_BUS.unregister(mod);
        }
        require(helper, !seen.contains("md-a") && seen.size() == 5, "the mod saw " + seen);
        victim.expect(
                "a mod takes and adds",
                "store a x1",
                "ground b x2",
                "ground d x4",
                "ground e x1",
                "ground f x1",
                "ground mod x1");
        victim.leave();

        Victim cancelled = six(helper, "mc-");
        Consumer<LivingDropsEvent> takes =
                event -> {
                    if (event.getEntity() == cancelled.player) {
                        event.setCanceled(true);
                    }
                };
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, LivingDropsEvent.class, takes);
        try {
            cancelled.die(event -> {});
        } finally {
            NeoForge.EVENT_BUS.unregister(takes);
        }
        // The mod has them: neither on the ground nor left in the inventory.
        cancelled.expect("a mod cancels the drops");
        cancelled.leave();
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aComponentWithoutACodecSurvives(GameTestHelper helper) {
        Victim victim = new Victim(helper, "nc-");
        victim.give(0, "a", Items.STONE, 3).set(DataComponents.CREATIVE_SLOT_LOCK, Unit.INSTANCE);
        victim.give(1, "b", Items.STONE, 4).set(DataComponents.CREATIVE_SLOT_LOCK, Unit.INSTANCE);
        victim.die(event -> {
            ItemSnapshot first = event.drops().original(0);
            event.drops()
                    .replace(
                            0,
                            new ItemSnapshot(
                                    first.typeKey(),
                                    2,
                                    first.set(),
                                    first.removed(),
                                    first.origin()));
        });
        victim.expect("no codec", "ground a x2", "ground b x4");
        require(
                helper,
                victim.lying().stream()
                        .allMatch(e -> e.getItem().has(DataComponents.CREATIVE_SLOT_LOCK)),
                "the component was lost");
        victim.leave();
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void vanishingStacks(GameTestHelper helper) {
        var curse =
                helper.getLevel()
                        .registryAccess()
                        .lookupOrThrow(Registries.ENCHANTMENT)
                        .getOrThrow(Enchantments.VANISHING_CURSE);
        Victim victim = new Victim(helper, "vc-");
        victim.give(0, "v", Items.IRON_SWORD, 1).enchant(curse, 1);
        victim.give(1, "a", Items.STONE, 3);
        List<Integer> sizes = new ArrayList<>();
        victim.die(event -> {
            sizes.add(event.drops().size());
            ItemStack cursed = named("vc-c", Items.IRON_AXE, 1);
            cursed.enchant(curse, 1);
            // A drop the plugin curses still falls, as on Paper.
            event.drops().replace(0, snapshot(helper, cursed));
        });
        require(helper, sizes.equals(List.of(1)), "sizes " + sizes);
        victim.expect("vanishing", "ground c x1");
        victim.leave();
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aSpectatorKeepsEverything(GameTestHelper helper) {
        Victim victim = new Victim(helper, "sp-");
        victim.give(0, "a", Items.STONE, 3);
        victim.player.setGameMode(GameType.SPECTATOR);
        try (var subscription = victim.listen(event -> {})) {
            victim.player.die(victim.player.damageSources().generic());
        }
        require(helper, victim.deaths.size() == 1, "events " + victim.deaths.size());
        require(helper, victim.deaths.get(0).gameKeepsInventory(), "gameKeepsInventory");
        require(helper, victim.deaths.get(0).drops().size() == 0, "drops listed");
        victim.expect("spectator", "inventory a x3");
        victim.leave();
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aFakePlayerIsNotAPlayerDeath(GameTestHelper helper) {
        var fake = FakePlayerFactory.getMinecraft(helper.getLevel());
        List<PlayerDeath> seen = new ArrayList<>();
        try (var subscription =
                bridge(helper)
                        .entityHooks()
                        .playerDeath()
                        .subscribe(event -> {
                            if (event.player().uuid().equals(fake.getUUID())) {
                                seen.add(event);
                            }
                        })) {
            CommonHooks.onLivingDeath(fake, fake.damageSources().generic());
        }
        require(helper, seen.isEmpty(), "events " + seen.size());
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aDeathOffTheServerThreadFiresNothing(GameTestHelper helper) {
        Victim victim = six(helper, "ot-");
        try (var subscription = victim.listen(event -> {})) {
            Thread thread =
                    new Thread(() ->
                            CommonHooks.onLivingDeath(
                                    victim.player, victim.player.damageSources().generic()));
            thread.start();
            thread.join();
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
        require(helper, victim.deaths.isEmpty(), "events " + victim.deaths.size());
        victim.leave();
        helper.succeed();
    }

    // --- listeners that misbehave ------------------------------------------------------------

    @GameTest(template = "empty", batch = BATCH)
    public static void aKillInsideAListener(GameTestHelper helper) {
        Victim victim = six(helper, "in-");
        Victim other = new Victim(helper, "in2-");
        other.give(0, "z", Items.STONE, 5);
        try (var second = other.listen(event -> event.drops().remove(0))) {
            victim.die(event -> other.player.kill());
        }
        require(helper, victim.deaths.size() == 1, "events " + victim.deaths.size());
        require(helper, other.deaths.size() == 1, "events " + other.deaths.size());
        victim.expect("the outer death", FALLEN);
        other.expect("the inner death");
        victim.leave();
        other.leave();
        helper.succeed();
    }

    /** The same player dies again while the first death is being asked about. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aSecondDeathInsideTheListenerCopiesNothing(GameTestHelper helper) {
        Victim victim = six(helper, "re-");
        victim.die(event -> victim.player.die(victim.player.damageSources().generic()));
        require(helper, victim.deaths.size() == 1, "events " + victim.deaths.size());
        victim.expect("died twice", FALLEN);
        victim.leave();
        helper.succeed();
    }

    /**
     * The handler loads a chunk, and a mod kills the same player again from its {@code
     * ChunkEvent.Load} listener: nothing is asked there, and the items still fall once (ADR-071).
     */
    @GameTest(template = "empty", batch = BATCH)
    public static void aSecondDeathInsideAChunkPromotionCopiesNothing(GameTestHelper helper) {
        diesAgainInAPromotion(
                helper, "cp-", player -> player.die(player.damageSources().generic()));
        helper.succeed();
    }

    /** The same with a hit that kills, on a player a mod has revived. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aKillingHitInsideAChunkPromotionCopiesNothing(GameTestHelper helper) {
        diesAgainInAPromotion(
                helper,
                "ch-",
                player -> {
                    player.setHealth(20);
                    player.invulnerableTime = 0;
                    player.hurt(player.damageSources().genericKill(), 1000);
                });
        helper.succeed();
    }

    private static void diesAgainInAPromotion(
            GameTestHelper helper, String tag, Consumer<ServerPlayer> kill) {
        Victim victim = six(helper, tag);
        boolean[] dropped = new boolean[1];
        victim.die(event ->
                ChunkPromotionHookGameTests.duringPromotion(
                        helper,
                        () -> {
                            kill.accept(victim.player);
                            dropped[0] = victim.inventory().isEmpty();
                        }));
        require(helper, dropped[0], "the second death dropped nothing");
        require(helper, victim.deaths.size() == 1, "events " + victim.deaths.size());
        victim.expect("died twice", FALLEN);
        victim.leave();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aThrowingListenerDropsEverythingOnce(GameTestHelper helper) {
        Victim victim = six(helper, "th-");
        victim.die(event -> {
            victim.inventory().setItem(0, ItemStack.EMPTY);
            throw new IllegalStateException("eris-test listener failed");
        });
        victim.expect("threw", FALLEN);
        victim.leave();
        helper.succeed();
    }

    /** One bad entry is skipped alone: nothing the rest of the answer covers may be lost. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aStackThatCannotBeBuiltIsSkippedAlone(GameTestHelper helper) {
        ItemSnapshot bad = ItemSnapshot.of("erisnot:anitem", 1);
        Victim cleared = six(helper, "ub-");
        cleared.die(event -> {
            cleared.inventory().clearContent();
            event.drops().add(bad);
        });
        cleared.expect("inventory cleared, list left, one bad addition", FALLEN);
        cleared.leave();
        Victim edited = six(helper, "uc-");
        edited.die(event -> {
            event.drops().replace(0, bad);
            event.drops().remove(1);
            event.drops().add(bad);
            event.drops().add(snapshot(helper, named("uc-g", Items.BRICK, 7)));
            event.itemsToKeep(List.of(bad));
        });
        edited.expect(
                "a bad replacement leaves the stack, the other edits apply",
                "ground a x1",
                "ground c x3",
                "ground d x4",
                "ground e x1",
                "ground f x1",
                "ground g x7");
        edited.leave();
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void mobsDoNotComeThisWay(GameTestHelper helper) {
        Pig pig = EntityType.PIG.create(helper.getLevel());
        pig.moveTo(spot(helper));
        helper.getLevel().addFreshEntity(pig);
        List<PlayerDeath> seen = new ArrayList<>();
        try (var subscription =
                bridge(helper)
                        .entityHooks()
                        .playerDeath()
                        .subscribe(event -> {
                            if (event.player().uuid().equals(pig.getUUID())) {
                                seen.add(event);
                            }
                        })) {
            pig.kill();
        }
        require(helper, seen.isEmpty(), "events " + seen.size());
        helper.succeed();
    }
}
