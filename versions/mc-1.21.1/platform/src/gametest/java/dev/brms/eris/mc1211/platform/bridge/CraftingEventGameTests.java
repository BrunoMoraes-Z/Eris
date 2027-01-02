// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.MenuResult;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.MenuMixinSupport;
import dev.brms.eris.mc1211.platform.PluginService;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ServerboundPlaceRecipePacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The crafting results (ADR-070, track X). Every case counts the items of its own player wherever
 * they are: inventory, cursor, grid and the ground around him.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings("try") // a subscription is held open, not called
public final class CraftingEventGameTests {

    private static final List<ServerPlayer> JOINED = new ArrayList<>();
    private static final String BATCH = "eris_crafting_events";
    private static final ItemSnapshot NONE = ItemSnapshot.of(ItemSnapshot.EMPTY_KEY, 0);

    private CraftingEventGameTests() {}

    /** A grid's content and the result the plugin gives over it, or null for the game's own. */
    private record Craft(String name, String recipe, Map<Integer, ItemStack> grid) {}

    private enum Take {
        CLICK(0, ClickType.PICKUP),
        SHIFT(0, ClickType.QUICK_MOVE),
        NUMBER_KEY(2, ClickType.SWAP),
        DROP(0, ClickType.THROW),
        DROP_STACK(1, ClickType.THROW),
        CLOSE(-1, null),
        DISCONNECT(-1, null),
        DEATH(-1, null);

        final int button;
        final ClickType type;

        Take(int button, ClickType type) {
            this.button = button;
            this.type = type;
        }
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void bothGridsAskWithTheRecipeThatMatchesNow(GameTestHelper helper) {
        try {
            ServerPlayer player = join(helper);
            for (boolean own : new boolean[] {false, true}) {
                List<String> seen = new ArrayList<>();
                try (Subscription listening =
                        listen(
                                helper,
                                player,
                                r -> {
                                    require(helper, r.kind() == MenuResult.Kind.CRAFTING, "kind");
                                    require(helper, r.resultSlot() == 0, "slot " + r.resultSlot());
                                    require(
                                            helper,
                                            r.station().size() == (own ? 5 : 10),
                                            "size " + r.station().size());
                                    require(helper, r.view().top().isEmpty() == own, "top");
                                    seen.add(
                                            r.recipeKey().orElse("-")
                                                    + " "
                                                    + r.repair()
                                                    + " "
                                                    + r.station().get(0).count());
                                })) {
                    open(player, own);
                    player.containerMenu.getSlot(1).set(new ItemStack(Items.OAK_LOG));
                    MenuMixinSupport.settle();
                    require(
                            helper,
                            seen.equals(List.of("minecraft:oak_planks false 4")),
                            own + " asked " + seen);
                    seen.clear();
                    player.containerMenu.getSlot(1).set(damaged(Items.WOODEN_PICKAXE));
                    player.containerMenu.getSlot(2).set(damaged(Items.WOODEN_PICKAXE));
                    MenuMixinSupport.settle();
                    require(helper, seen.getLast().contains(" true 1"), own + " repair " + seen);
                    seen.clear();
                    player.containerMenu.getSlot(1).set(ItemStack.EMPTY);
                    player.containerMenu.getSlot(2).set(ItemStack.EMPTY);
                    MenuMixinSupport.settle();
                    require(helper, seen.getLast().equals("- false 0"), own + " empty " + seen);
                }
                reset(helper, player);
            }
        } finally {
            leaveAll(helper);
        }
        helper.succeed();
    }

    /** Listening changes nothing: every way out gives the same items as without a listener. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aListenerThatEditsNothingChangesNoCount(GameTestHelper helper) {
        try {
            ServerPlayer player = join(helper);
            for (Craft craft : crafts()) {
                for (boolean own : new boolean[] {false, true}) {
                    if (own && !craft.name().equals("planks") && !craft.name().equals("honey")) {
                        continue;
                    }
                    for (Take take : Take.values()) {
                        String where = craft.name() + " own=" + own + " " + take;
                        Map<String, Integer> without = run(helper, player, craft, own, take);
                        player = rejoinIfGone(helper, player);
                        int[] asked = {0};
                        Map<String, Integer> with;
                        try (Subscription listening = listen(helper, player, r -> asked[0]++)) {
                            with = run(helper, player, craft, own, take);
                        }
                        player = rejoinIfGone(helper, player);
                        require(helper, asked[0] > 0, where + " was not asked");
                        require(
                                helper,
                                without.equals(with),
                                where + ": " + without + " / " + with);
                    }
                }
            }
        } finally {
            leaveAll(helper);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aRefusedCraftCannotBeTakenAnyWay(GameTestHelper helper) {
        try {
            ServerPlayer player = join(helper);
            for (boolean own : new boolean[] {false, true}) {
                try (Subscription listening =
                        listen(helper, player, r -> r.station().set(0, NONE))) {
                    for (Take take : Take.values()) {
                        if (take.type == null) {
                            continue;
                        }
                        Craft craft = crafts().get(0);
                        Map<String, Integer> got = run(helper, player, craft, own, take);
                        require(
                                helper,
                                got.equals(Map.of("minecraft:oak_log", 5)),
                                own + " " + take + " " + got);
                    }
                }
            }
        } finally {
            leaveAll(helper);
        }
        helper.succeed();
    }

    /**
     * A plugin's result over a grid no recipe matches, the plugin's own custom recipe: each take
     * uses one item of each place and copies nothing.
     */
    @GameTest(template = "empty", batch = BATCH)
    public static void aPluginResultWithoutARecipeIsPaidFromTheGrid(GameTestHelper helper) {
        try {
            ServerPlayer player = join(helper);
            ItemSnapshot emerald = snapshot(helper, new ItemStack(Items.EMERALD));
            Craft dirt = new Craft("dirt", null, Map.of(1, new ItemStack(Items.DIRT, 16)));
            for (boolean own : new boolean[] {false, true}) {
                try (Subscription listening =
                        listen(
                                helper,
                                player,
                                r -> {
                                    if (!r.station().get(1).isEmpty()) {
                                        r.station().set(0, emerald);
                                    }
                                })) {
                    for (Take take : new Take[] {Take.CLICK, Take.NUMBER_KEY, Take.DROP}) {
                        Map<String, Integer> got = run(helper, player, dirt, own, take);
                        require(
                                helper,
                                got.equals(Map.of("minecraft:dirt", 15, "minecraft:emerald", 1)),
                                own + " " + take + " " + got);
                    }
                    Map<String, Integer> all = run(helper, player, dirt, own, Take.SHIFT);
                    require(
                            helper,
                            all.equals(Map.of("minecraft:emerald", 16)),
                            own + " shift " + all);
                }
            }
        } finally {
            leaveAll(helper);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aResultOverAnEmptyGridIsDropped(GameTestHelper helper) {
        try {
            ServerPlayer player = join(helper);
            ItemSnapshot emerald = snapshot(helper, new ItemStack(Items.EMERALD));
            try (Subscription listening =
                    listen(helper, player, r -> r.station().set(0, emerald))) {
                for (boolean own : new boolean[] {false, true}) {
                    open(player, own);
                    player.containerMenu.getSlot(1).set(new ItemStack(Items.DIRT));
                    MenuMixinSupport.settle();
                    require(helper, player.containerMenu.getSlot(0).hasItem(), "no result");
                    player.containerMenu.getSlot(1).set(ItemStack.EMPTY);
                    MenuMixinSupport.settle();
                    require(
                            helper,
                            !player.containerMenu.getSlot(0).hasItem(),
                            own + " free result");
                    reset(helper, player);
                }
            }
        } finally {
            leaveAll(helper);
        }
        helper.succeed();
    }

    /** A handler that closes the window at any moment of a take or a placement. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aCloseFromTheHandlerLosesAndCopiesNothing(GameTestHelper helper) {
        try {
            ServerPlayer player = join(helper);
            for (Take take : new Take[] {Take.CLICK, Take.SHIFT, Take.NUMBER_KEY, Take.DROP}) {
                boolean[] armed = {false};
                try (Subscription listening =
                        listen(
                                helper,
                                player,
                                r -> {
                                    if (armed[0]) {
                                        player.closeContainer();
                                    }
                                })) {
                    open(player, false);
                    player.containerMenu.getSlot(1).set(new ItemStack(Items.OAK_LOG, 5));
                    MenuMixinSupport.settle();
                    armed[0] = true;
                    click(player, 0, take.button, take.type);
                    Map<String, Integer> got = count(helper, player);
                    require(
                            helper,
                            got.equals(Map.of("minecraft:oak_log", 4, "minecraft:oak_planks", 4)),
                            take + " " + got);
                    armed[0] = false;
                    reset(helper, player);
                }
            }
            // A recipe book placement: the handler is asked when the items are placed.
            int[] asked = {0};
            try (Subscription listening =
                    listen(
                            helper,
                            player,
                            r -> {
                                asked[0]++;
                                player.closeContainer();
                            })) {
                open(player, false);
                player.getInventory().setItem(9, new ItemStack(Items.OAK_LOG, 3));
                RecipeHolder<?> planks =
                        helper.getLevel()
                                .getRecipeManager()
                                .byKey(ResourceLocation.parse("minecraft:oak_planks"))
                                .orElseThrow();
                player.getRecipeBook().add(planks);
                player.connection.handlePlaceRecipe(
                        new ServerboundPlaceRecipePacket(
                                player.containerMenu.containerId, planks, false));
                Map<String, Integer> got = count(helper, player);
                require(helper, got.equals(Map.of("minecraft:oak_log", 3)), "placement " + got);
                require(helper, asked[0] == 1, "placement asked " + asked[0]);
            }
            reset(helper, player);
        } finally {
            leaveAll(helper);
        }
        helper.succeed();
    }

    /** A result the plugin made up stays with the grid: no way out of the window hands it out. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aMadeUpResultIsNotHandedOutByLeaving(GameTestHelper helper) {
        try {
            ServerPlayer player = join(helper);
            ItemSnapshot emerald = snapshot(helper, new ItemStack(Items.EMERALD));
            Craft dirt = new Craft("dirt", null, Map.of(1, new ItemStack(Items.DIRT, 16)));
            for (Take take : new Take[] {Take.CLOSE, Take.DISCONNECT, Take.DEATH}) {
                try (Subscription listening =
                        listen(
                                helper,
                                player,
                                r -> {
                                    if (!r.station().get(1).isEmpty()) {
                                        r.station().set(0, emerald);
                                    }
                                })) {
                    Map<String, Integer> got = run(helper, player, dirt, false, take);
                    require(helper, got.equals(Map.of("minecraft:dirt", 16)), take + " " + got);
                }
                player = rejoinIfGone(helper, player);
            }
        } finally {
            leaveAll(helper);
        }
        helper.succeed();
    }

    /**
     * A handler that closes the player's own screen, which stays the open menu: the game gives the
     * grid back in the middle of the take.
     */
    @GameTest(template = "empty", batch = BATCH)
    public static void aCloseOfTheOwnScreenFromTheHandlerCopiesNothing(GameTestHelper helper) {
        try {
            ServerPlayer player = join(helper);
            for (Take take : new Take[] {Take.CLICK, Take.SHIFT, Take.NUMBER_KEY, Take.DROP}) {
                boolean[] armed = {false};
                try (Subscription listening =
                        listen(
                                helper,
                                player,
                                r -> {
                                    if (armed[0]) {
                                        player.doCloseContainer();
                                    }
                                })) {
                    player.inventoryMenu.getSlot(1).set(new ItemStack(Items.OAK_LOG, 5));
                    MenuMixinSupport.settle();
                    armed[0] = true;
                    click(player, 0, take.button, take.type);
                    Map<String, Integer> got = count(helper, player);
                    require(
                            helper,
                            got.equals(Map.of("minecraft:oak_log", 4, "minecraft:oak_planks", 4)),
                            take + " " + got);
                    armed[0] = false;
                    reset(helper, player);
                }
            }
            try (Subscription listening = listen(helper, player, r -> player.doCloseContainer())) {
                player.getInventory().setItem(9, new ItemStack(Items.OAK_LOG, 3));
                RecipeHolder<?> planks =
                        helper.getLevel()
                                .getRecipeManager()
                                .byKey(ResourceLocation.parse("minecraft:oak_planks"))
                                .orElseThrow();
                player.getRecipeBook().add(planks);
                player.connection.handlePlaceRecipe(
                        new ServerboundPlaceRecipePacket(
                                player.inventoryMenu.containerId, planks, false));
                Map<String, Integer> got = count(helper, player);
                require(helper, got.equals(Map.of("minecraft:oak_log", 3)), "placement " + got);
            }
            reset(helper, player);
        } finally {
            leaveAll(helper);
        }
        helper.succeed();
    }

    /**
     * A mod's transfer takes the ingredients first and inserts them slot by slot: nothing is asked
     * until it is done, and until then the result cannot be picked up.
     */
    @GameTest(template = "empty", batch = BATCH)
    public static void aRecipeViewersTransferIsAskedAboutWhenItIsDone(GameTestHelper helper) {
        try {
            ServerPlayer player = join(helper);
            for (boolean own : new boolean[] {false, true}) {
                for (boolean reopen : new boolean[] {false, true}) {
                    open(player, own);
                    var menu = player.containerMenu;
                    int[] asked = {0};
                    try (Subscription listening =
                            listen(
                                    helper,
                                    player,
                                    r -> {
                                        asked[0]++;
                                        if (own) {
                                            player.doCloseContainer();
                                        } else {
                                            player.closeContainer();
                                        }
                                        if (reopen) {
                                            open(player, own);
                                        }
                                    })) {
                        ItemStack held = new ItemStack(Items.WHEAT, 3);
                        for (int slot = 1; slot <= (own ? 2 : 3); slot++) {
                            menu.getSlot(slot).safeInsert(held.split(1));
                        }
                        require(helper, asked[0] == 0, "asked during the transfer");
                        require(
                                helper,
                                !menu.getSlot(0).mayPickup(player),
                                "a result nobody was asked about can be picked up");
                        MenuMixinSupport.settle();
                        require(helper, asked[0] == 1, "asked " + asked[0]);
                        Map<String, Integer> got = count(helper, player);
                        int wheat = got.getOrDefault("minecraft:wheat", 0) + held.getCount();
                        require(helper, wheat == 3, own + " reopen=" + reopen + ": " + wheat);
                    }
                    reset(helper, player);
                }
            }
        } finally {
            leaveAll(helper);
        }
        helper.succeed();
    }

    /** A click that comes before the server task asks first, so a refusal holds. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aClickAsksWhatIsStillOwed(GameTestHelper helper) {
        try {
            ServerPlayer player = join(helper);
            for (boolean own : new boolean[] {false, true}) {
                try (Subscription listening =
                        listen(helper, player, r -> r.station().set(0, NONE))) {
                    open(player, own);
                    player.containerMenu.getSlot(1).set(new ItemStack(Items.OAK_LOG, 2));
                    require(helper, player.containerMenu.getSlot(0).hasItem(), "no result yet");
                    click(player, 0, 0, ClickType.PICKUP);
                    Map<String, Integer> got = count(helper, player);
                    require(helper, got.equals(Map.of("minecraft:oak_log", 2)), own + " " + got);
                }
                reset(helper, player);
            }
        } finally {
            leaveAll(helper);
        }
        helper.succeed();
    }

    /** Without a click, the server asks when the task that changed the grid is done. */
    @GameTest(template = "empty", batch = BATCH)
    public static void theServerAsksWhatIsOwed(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        int[] asked = {0};
        Subscription listening = listen(helper, player, r -> asked[0]++);
        open(player, false);
        player.containerMenu.getSlot(1).set(new ItemStack(Items.OAK_LOG));
        int atOnce = asked[0];
        helper.runAfterDelay(
                5,
                () -> {
                    try {
                        require(helper, atOnce == 0 && asked[0] == 1, atOnce + " " + asked[0]);
                        helper.succeed();
                    } finally {
                        listening.close();
                        leave(helper, player);
                    }
                });
    }

    /** With little or no room, every way out gives the same items as without a listener. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aFullInventoryCraftsTheSameWithAListener(GameTestHelper helper) {
        try {
            ServerPlayer player = join(helper);
            for (Craft craft : crafts()) {
                for (int free = 0; free <= 1; free++) {
                    for (Take take : Take.values()) {
                        if (take.type == null) {
                            continue;
                        }
                        String where = craft.name() + " free=" + free + " " + take;
                        fill(player, free);
                        Map<String, Integer> without = run(helper, player, craft, false, take);
                        Map<String, Integer> with;
                        try (Subscription listening = listen(helper, player, r -> {})) {
                            fill(player, free);
                            with = run(helper, player, craft, false, take);
                        }
                        require(helper, without.equals(with), where + ": " + without + " " + with);
                    }
                }
            }
        } finally {
            leaveAll(helper);
        }
        helper.succeed();
    }

    /** A handler that writes into the grid while a shift-click repeats ends it after one craft. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aHandlerThatEditsTheGridEndsTheShiftClick(GameTestHelper helper) {
        try {
            ServerPlayer player = join(helper);
            ItemSnapshot dirt = snapshot(helper, new ItemStack(Items.DIRT, 7));
            for (boolean own : new boolean[] {false, true}) {
                boolean[] armed = {false};
                open(player, own);
                player.containerMenu.getSlot(1).set(new ItemStack(Items.OAK_LOG, 5));
                try (Subscription listening =
                        listen(
                                helper,
                                player,
                                r -> {
                                    if (armed[0]) {
                                        armed[0] = false;
                                        r.station().set(1, dirt);
                                    }
                                })) {
                    MenuMixinSupport.settle();
                    armed[0] = true;
                    click(player, 0, 0, ClickType.QUICK_MOVE);
                }
                Map<String, Integer> got = count(helper, player);
                require(
                        helper,
                        got.equals(Map.of("minecraft:oak_planks", 4, "minecraft:dirt", 7)),
                        own + " " + got);
                reset(helper, player);
            }
        } finally {
            leaveAll(helper);
        }
        helper.succeed();
    }

    /**
     * With a close listener the table closes at the death itself: a grid a handler wrote into, and
     * one a mod filled and nobody was asked about yet, fall once and are not asked about again.
     */
    @GameTest(template = "empty", batch = BATCH)
    public static void aTableClosedAtADeathDropsItsGridOnce(GameTestHelper helper) {
        try {
            ItemSnapshot seven = snapshot(helper, new ItemStack(Items.OAK_LOG, 7));
            for (Death death : Death.values()) {
                ServerPlayer player = join(helper);
                boolean[] armed = {false};
                int[] asked = {0};
                int[] closes = {0};
                try (Subscription closing =
                                bridge(helper)
                                        .inventoryHooks()
                                        .close()
                                        .subscribe(e -> {
                                            if (e.player().uuid().equals(player.getUUID())) {
                                                closes[0]++;
                                            }
                                        });
                        Subscription listening =
                                listen(
                                        helper,
                                        player,
                                        r -> {
                                            if (armed[0]) {
                                                asked[0]++;
                                                if (death == Death.IN_A_SHIFT_CLICK) {
                                                    r.station().set(1, seven);
                                                }
                                                player.kill();
                                            }
                                        })) {
                    open(player, false);
                    var menu = player.containerMenu;
                    if (death == Death.IN_A_SHIFT_CLICK) {
                        menu.getSlot(1).set(new ItemStack(Items.OAK_LOG, 5));
                        MenuMixinSupport.settle();
                        armed[0] = true;
                        click(player, 0, 0, ClickType.QUICK_MOVE);
                    } else {
                        armed[0] = true;
                        menu.getSlot(1).safeInsert(new ItemStack(Items.OAK_LOG, 5));
                        if (death == Death.BEFORE_THE_ASK) {
                            player.kill();
                        }
                        MenuMixinSupport.settle();
                    }
                }
                int logs = death == Death.IN_A_SHIFT_CLICK ? 7 : 5;
                Map<String, Integer> expected = new TreeMap<>(Map.of("minecraft:oak_log", logs));
                if (death == Death.IN_A_SHIFT_CLICK) {
                    expected.put("minecraft:oak_planks", 4);
                }
                Map<String, Integer> lying = new TreeMap<>();
                ground(helper, player)
                        .forEach(e ->
                                lying.merge(
                                        BuiltInRegistries.ITEM
                                                .getKey(e.getItem().getItem())
                                                .toString(),
                                        e.getItem().getCount(),
                                        Integer::sum));
                require(helper, lying.equals(expected), death + " lying " + lying);
                require(helper, player.getInventory().isEmpty(), death + " kept items");
                require(helper, closes[0] == 1, death + " closes " + closes[0]);
                int asks = death == Death.BEFORE_THE_ASK ? 0 : 1;
                require(helper, asked[0] == asks, death + " asked " + asked[0]);
                clear(helper, player);
                leave(helper, player);
            }
        } finally {
            leaveAll(helper);
        }
        helper.succeed();
    }

    private enum Death {
        IN_A_SHIFT_CLICK,
        IN_THE_OWED_ASK,
        BEFORE_THE_ASK
    }

    /** Stone in every slot of the inventory except {@code free} of them. */
    private static void fill(ServerPlayer player, int free) {
        for (int slot = free; slot < 36; slot++) {
            player.getInventory().setItem(slot, new ItemStack(Items.STONE, 64));
        }
    }

    /** A handler that kills the player on the first ask ends the shift-click. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aDeadPlayerCraftsNothingMore(GameTestHelper helper) {
        try {
            for (boolean own : new boolean[] {false, true}) {
                ServerPlayer player = join(helper);
                boolean[] armed = {false};
                int[] asked = {0};
                try (Subscription listening =
                        listen(
                                helper,
                                player,
                                r -> {
                                    if (armed[0] && asked[0]++ == 0) {
                                        player.kill();
                                    }
                                })) {
                    open(player, own);
                    player.containerMenu.getSlot(1).set(new ItemStack(Items.OAK_LOG, 20));
                    MenuMixinSupport.settle();
                    armed[0] = true;
                    click(player, 0, 0, ClickType.QUICK_MOVE);
                }
                require(helper, asked[0] == 1, own + " asked " + asked[0]);
                require(
                        helper,
                        player.getInventory().isEmpty(),
                        own + ": the dead player got " + count(helper, player));
                int planks =
                        ground(helper, player).stream()
                                .filter(e -> e.getItem().is(Items.OAK_PLANKS))
                                .mapToInt(e -> e.getItem().getCount())
                                .sum();
                require(helper, planks == 4, own + ": " + planks + " planks dropped");
                player.containerMenu.setCarried(ItemStack.EMPTY);
                clear(helper, player);
                leave(helper, player);
            }
        } finally {
            leaveAll(helper);
        }
        helper.succeed();
    }

    /**
     * A menu no plugin would be asked about, not open or a fake player's, is not held: a mod takes
     * from it at once, listener or not.
     */
    @GameTest(template = "empty", batch = BATCH)
    public static void aMenuThatIsNotOpenIsNotHeld(GameTestHelper helper) {
        try {
            ServerPlayer player = join(helper);
            int[] asked = {0};
            try (Subscription listening = listen(helper, player, r -> asked[0]++)) {
                CraftingMenu menu = detached(helper, player);
                menu.getSlot(1).set(new ItemStack(Items.OAK_LOG, 2));
                ItemStack taken = menu.getSlot(0).safeTake(4, 4, player);
                require(helper, taken.is(Items.OAK_PLANKS) && taken.getCount() == 4, "" + taken);
                require(helper, menu.getSlot(1).getItem().getCount() == 1, "logs");
                MenuMixinSupport.settle();
                require(helper, asked[0] == 0, "asked " + asked[0]);
            }
            reset(helper, player);
        } finally {
            leaveAll(helper);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aFakePlayersMenuIsNotHeld(GameTestHelper helper) {
        var fake = FakePlayerFactory.getMinecraft(helper.getLevel());
        var before = fake.containerMenu;
        // Counted: a failure thrown inside a handler is only logged.
        int[] asked = {0};
        try (Subscription listening = listen(helper, fake, r -> asked[0]++)) {
            CraftingMenu open = detached(helper, fake);
            fake.containerMenu = open;
            for (var menu : List.of(open, fake.inventoryMenu)) {
                menu.getSlot(1).set(new ItemStack(Items.OAK_LOG, 2));
                ItemStack taken = menu.getSlot(0).safeTake(4, 4, fake);
                require(helper, taken.is(Items.OAK_PLANKS) && taken.getCount() == 4, "" + taken);
                require(helper, menu.getSlot(1).getItem().getCount() == 1, "logs");
                menu.getSlot(1).set(ItemStack.EMPTY);
            }
            MenuMixinSupport.settle();
            require(helper, asked[0] == 0, "asked " + asked[0]);
        } finally {
            fake.containerMenu = before;
            fake.getInventory().clearContent();
        }
        helper.succeed();
    }

    /** A grid filled before its window is opened is still asked, and held until then. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aGridFilledBeforeOpeningIsAskedAbout(GameTestHelper helper) {
        try {
            ServerPlayer player = join(helper);
            int[] asked = {0};
            try (Subscription listening =
                    listen(
                            helper,
                            player,
                            r -> {
                                asked[0]++;
                                r.station().set(0, NONE);
                            })) {
                player.openMenu(
                        new SimpleMenuProvider(
                                (id, inventory, who) -> {
                                    CraftingMenu menu =
                                            new CraftingMenu(id, inventory, access(helper));
                                    menu.getSlot(1).set(new ItemStack(Items.OAK_LOG, 2));
                                    return menu;
                                },
                                Component.literal("Filled")));
                var menu = player.containerMenu;
                require(helper, menu.getSlot(0).hasItem(), "no result");
                require(helper, !menu.getSlot(0).mayPickup(player), "not held");
                MenuMixinSupport.settle();
                require(helper, asked[0] == 1, "asked " + asked[0]);
                require(helper, !menu.getSlot(0).hasItem(), "refusal lost");
            }
            reset(helper, player);
        } finally {
            leaveAll(helper);
        }
        helper.succeed();
    }

    /** A mod's window that forwards its clicks to a vanilla table it never opens. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aForwardingWindowShiftClicksTheWholeGrid(GameTestHelper helper) {
        try {
            ServerPlayer player = join(helper);
            try (Subscription listening = listen(helper, player, r -> {})) {
                CraftingMenu inner = detached(helper, player);
                player.openMenu(
                        new SimpleMenuProvider(
                                (id, inventory, who) ->
                                        new ChestMenu(
                                                MenuType.GENERIC_9x1,
                                                id,
                                                inventory,
                                                new SimpleContainer(9),
                                                1) {
                                            @Override
                                            public void clicked(
                                                    int slot,
                                                    int button,
                                                    ClickType type,
                                                    Player by) {
                                                inner.clicked(slot, button, type, by);
                                            }
                                        },
                                Component.literal("Mod")));
                inner.getSlot(1).set(new ItemStack(Items.OAK_LOG, 5));
                click(player, 0, 0, ClickType.QUICK_MOVE);
                int planks = player.getInventory().countItem(Items.OAK_PLANKS);
                int logs =
                        inner.getSlot(1).getItem().getCount()
                                + player.getInventory().countItem(Items.OAK_LOG);
                require(helper, planks == 20 && logs == 0, planks + " planks, " + logs + " logs");
            }
            reset(helper, player);
        } finally {
            leaveAll(helper);
        }
        helper.succeed();
    }

    private static ContainerLevelAccess access(GameTestHelper helper) {
        return ContainerLevelAccess.create(
                helper.getLevel(), helper.absolutePos(new net.minecraft.core.BlockPos(1, 2, 1)));
    }

    /** A crafting table nobody opened. */
    private static CraftingMenu detached(GameTestHelper helper, ServerPlayer player) {
        return new CraftingMenu(99, player.getInventory(), access(helper));
    }

    // --- helpers -----------------------------------------------------------------------------

    private static List<Craft> crafts() {
        return List.of(
                new Craft("planks", "oak_planks", Map.of(1, new ItemStack(Items.OAK_LOG, 5))),
                // A remaining item that stacks apart from its input.
                new Craft("honey", "sugar", Map.of(1, new ItemStack(Items.HONEY_BOTTLE, 3))),
                // Remaining items that take the place of their input.
                new Craft(
                        "cake",
                        "cake",
                        Map.of(
                                1, new ItemStack(Items.MILK_BUCKET),
                                2, new ItemStack(Items.MILK_BUCKET),
                                3, new ItemStack(Items.MILK_BUCKET),
                                4, new ItemStack(Items.SUGAR, 2),
                                5, new ItemStack(Items.EGG, 2),
                                6, new ItemStack(Items.SUGAR, 2),
                                7, new ItemStack(Items.WHEAT, 2),
                                8, new ItemStack(Items.WHEAT, 2),
                                9, new ItemStack(Items.WHEAT, 2))));
    }

    /** Fills a grid, takes the result one way, and counts everything the player then has. */
    private static Map<String, Integer> run(
            GameTestHelper helper, ServerPlayer player, Craft craft, boolean own, Take take) {
        open(player, own);
        craft.grid().entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .forEach(e -> player.containerMenu.getSlot(e.getKey()).set(e.getValue().copy()));
        MenuMixinSupport.settle();
        switch (take) {
            case CLOSE -> player.closeContainer();
            case DISCONNECT -> {
                leave(helper, player);
                // What is left with a player who has gone: his saved items and the ground.
                Map<String, Integer> kept = count(helper, player);
                clear(helper, player);
                return kept;
            }
            case DEATH -> player.die(player.damageSources().generic());
            default -> click(player, 0, take.button, take.type);
        }
        Map<String, Integer> got = count(helper, player);
        if (take == Take.DEATH) {
            player.setHealth(player.getMaxHealth());
        }
        reset(helper, player);
        return got;
    }

    private static ServerPlayer rejoinIfGone(GameTestHelper helper, ServerPlayer player) {
        var players = helper.getLevel().getServer().getPlayerList();
        return players.getPlayer(player.getUUID()) == null || !player.isAlive()
                ? join(helper)
                : player;
    }

    private static void open(ServerPlayer player, boolean own) {
        if (!own) {
            player.openMenu(
                    McMenus.workstation("minecraft:crafting", Component.literal("Crafting")));
        }
    }

    private static void reset(GameTestHelper helper, ServerPlayer player) {
        player.containerMenu.setCarried(ItemStack.EMPTY);
        player.closeContainer();
        for (int slot = 1; slot <= 4; slot++) {
            player.inventoryMenu.getSlot(slot).set(ItemStack.EMPTY);
        }
        clear(helper, player);
    }

    private static void clear(GameTestHelper helper, ServerPlayer player) {
        player.getInventory().clearContent();
        ground(helper, player).forEach(ItemEntity::discard);
    }

    private static List<ItemEntity> ground(GameTestHelper helper, ServerPlayer player) {
        return helper.getLevel()
                .getEntitiesOfClass(ItemEntity.class, new AABB(player.blockPosition()).inflate(12));
    }

    private static Map<String, Integer> count(GameTestHelper helper, ServerPlayer player) {
        Map<String, Integer> items = new TreeMap<>();
        Consumer<ItemStack> add =
                stack -> {
                    if (!stack.isEmpty()) {
                        items.merge(
                                BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(),
                                stack.getCount(),
                                Integer::sum);
                    }
                };
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            add.accept(player.getInventory().getItem(slot));
        }
        add.accept(player.containerMenu.getCarried());
        boolean own = player.containerMenu == player.inventoryMenu;
        for (int slot = 1; slot <= (own ? 4 : 9); slot++) {
            add.accept(player.containerMenu.getSlot(slot).getItem());
        }
        ground(helper, player).forEach(entity -> add.accept(entity.getItem()));
        return items;
    }

    private static ItemStack damaged(net.minecraft.world.item.Item item) {
        ItemStack stack = new ItemStack(item);
        stack.setDamageValue(30);
        return stack;
    }

    private static void click(ServerPlayer player, int slot, int button, ClickType type) {
        player.containerMenu.clicked(slot, button, type, player);
    }

    private static Subscription listen(
            GameTestHelper helper, ServerPlayer player, Consumer<MenuResult> handler) {
        return bridge(helper)
                .inventoryHooks()
                .menus()
                .prepare()
                .subscribe(result -> {
                    if (result.player().uuid().equals(player.getUUID())) {
                        handler.accept(result);
                    }
                });
    }

    private static ItemSnapshot snapshot(GameTestHelper helper, ItemStack stack) {
        return bridge(helper).itemCodec().snapshot(stack);
    }

    private static ServerPlayer join(GameTestHelper helper) {
        UUID id = UUID.randomUUID();
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-x-" + id.toString().substring(0, 8)), false);
        ServerPlayer player =
                new ServerPlayer(
                        helper.getLevel().getServer(),
                        helper.getLevel(),
                        cookie.gameProfile(),
                        cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        helper.getLevel().getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        JOINED.add(player);
        player.setGameMode(GameType.SURVIVAL);
        player.getInventory().clearContent();
        player.moveTo(
                Vec3.atCenterOf(helper.absolutePos(new net.minecraft.core.BlockPos(1, 2, 1))));
        return player;
    }

    /** Takes every player this class brought online off again. */
    private static void leaveAll(GameTestHelper helper) {
        JOINED.forEach(player -> leave(helper, player));
        JOINED.clear();
    }

    private static void leave(GameTestHelper helper, ServerPlayer player) {
        var players = helper.getLevel().getServer().getPlayerList();
        if (players.getPlayer(player.getUUID()) != null) {
            players.remove(players.getPlayer(player.getUUID()));
        }
    }

    private static ErisGameBridge bridge(GameTestHelper helper) {
        ErisGameBridge bridge = PluginService.bridge();
        if (bridge == null) {
            helper.fail("no bridge");
        }
        return bridge;
    }

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }
}
