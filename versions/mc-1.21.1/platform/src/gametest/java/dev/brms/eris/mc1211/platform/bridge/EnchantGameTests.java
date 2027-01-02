// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.EnchantOffers;
import dev.brms.eris.bridge.Enchanting;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.MenuMixinSupport;
import dev.brms.eris.mc1211.platform.PluginService;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.EnchantmentMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.enchanting.EnchantmentLevelSetEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEnchantItemEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The hooks of the enchanting table (ADR-070, track E). Every case counts the items, the lapis and
 * the levels of its own player, wherever they are. The levels offered are fixed by the NeoForge
 * event of a mod (4, 9 and 30), which also shows that the plugins are asked after it.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings("try") // a subscription is held open, not called
public final class EnchantGameTests {

    private static final String BATCH = "eris_enchant";
    private static final BlockPos STAND = new BlockPos(1, 2, 1);
    private static final int LEVELS = 40;
    private static final int LAPIS = 10;

    private EnchantGameTests() {}

    @GameTest(template = "empty", batch = BATCH)
    public static void aTableWithoutListenersInstallsNothing(GameTestHelper helper) {
        require(helper, MenuMixinSupport.offers() == null, "offers handler");
        require(helper, MenuMixinSupport.enchant() == null, "enchant handler");
        try (Subscription listening = offers(helper, null, o -> {})) {
            require(helper, MenuMixinSupport.offers() != null, "no offers handler");
            require(helper, MenuMixinSupport.enchant() == null, "enchant handler");
            // The offers alone leave the stations as they are.
            require(helper, MenuMixinSupport.handler() == null, "station handler");
        }
        try (Subscription listening = enchants(helper, null, e -> {})) {
            require(helper, MenuMixinSupport.offers() == null, "offers handler");
            require(helper, MenuMixinSupport.enchant() != null, "no enchant handler");
        }
        require(
                helper,
                MenuMixinSupport.offers() == null && MenuMixinSupport.enchant() == null,
                "a handler stayed");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void offersComeAfterTheModsAndCanBeEditedOrCancelled(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        List<Integer> costs = new ArrayList<>();
        boolean[] cancel = {false};
        List<Integer> counted = new ArrayList<>();
        try (Levels levels = new Levels(helper);
                Subscription listening =
                        offers(
                                helper,
                                player,
                                o -> {
                                    costs.clear();
                                    o.offers().forEach(offer -> costs.add(offer.cost()));
                                    counted.add(o.item().count());
                                    o.offers()
                                            .set(
                                                    0,
                                                    new EnchantOffers.Offer(
                                                            "minecraft:sharpness", 3, 5));
                                    o.cancelled(cancel[0]);
                                })) {
            EnchantmentMenu menu = open(helper, player);
            menu.getSlot(0).set(new ItemStack(Items.DIAMOND_SWORD));
            MenuMixinSupport.settle();
            require(helper, costs.equals(List.of(4, 9, 30)), "offered " + costs);
            require(helper, !counted.isEmpty() && counted.getFirst() == 1, "item " + counted);
            require(helper, menu.costs[0] == 5 && menu.levelClue[0] == 3, "edit not written");
            require(helper, menu.costs[2] == 30, "costs " + menu.costs[2]);
            cancel[0] = true;
            menu.getSlot(0).set(new ItemStack(Items.IRON_SWORD));
            MenuMixinSupport.settle();
            for (int i = 0; i < 3; i++) {
                require(helper, menu.costs[i] == 0 && menu.enchantClue[i] == -1, "not cleared");
            }
            costs.clear();
            menu.getSlot(0).set(new ItemStack(Items.DIRT));
            MenuMixinSupport.settle();
            require(helper, costs.isEmpty(), "asked about dirt");
        }
        player.closeContainer();
        leave(helper, player);
        helper.succeed();
    }

    /** Both shift-clicks move the last single item of a slot, which the game empties afterwards. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aWindowClosedOnTheOffersKeepsItemAndLapis(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        try (Levels levels = new Levels(helper);
                Subscription listening = offers(helper, player, o -> player.closeContainer())) {
            player.getInventory().setItem(0, new ItemStack(Items.DIAMOND_SWORD));
            EnchantmentMenu menu = open(helper, player);
            menu.clicked(hotbarSlot(player, 0), 0, ClickType.QUICK_MOVE, player);
            require(helper, player.containerMenu == player.inventoryMenu, "still open");
            counts(helper, player, 1, 0, "item");

            menu = open(helper, player);
            menu.getSlot(0).set(new ItemStack(Items.IRON_SWORD));
            MenuMixinSupport.settle();
            require(helper, player.containerMenu == player.inventoryMenu, "asked outside a click");
            menu = open(helper, player);
            player.getInventory().clearContent();
            // The sword goes in while nobody is asked, then the lapis is shift-clicked.
            listening.close();
            menu.getSlot(0).set(new ItemStack(Items.DIAMOND_SWORD));
            MenuMixinSupport.settle();
            player.getInventory().setItem(0, new ItemStack(Items.LAPIS_LAZULI, 1));
            try (Subscription again = offers(helper, player, o -> player.closeContainer())) {
                menu.clicked(hotbarSlot(player, 0), 0, ClickType.QUICK_MOVE, player);
                require(helper, player.containerMenu == player.inventoryMenu, "still open");
                counts(helper, player, 1, 1, "lapis");
            }
        }
        leave(helper, player);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void anUneditedEnchantIsTheGames(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        List<Enchanting> seen = new ArrayList<>();
        try (Levels levels = new Levels(helper);
                Subscription listening = enchants(helper, player, seen::add)) {
            EnchantmentMenu menu = fill(helper, player, new ItemStack(Items.DIAMOND_SWORD));
            require(helper, menu.clickMenuButton(player, 2), "not pressed");
            require(helper, seen.size() == 1, "asked " + seen.size());
            Enchanting event = seen.getFirst();
            require(helper, event.button() == 2 && event.levelCost() == 30, "cost");
            require(helper, !event.enchantments().isEmpty(), "no enchantments");
            require(helper, event.hintKey().isPresent() && event.hintLevel() > 0, "no hint");
            require(helper, menu.getSlot(0).getItem().isEnchanted(), "not enchanted");
            require(
                    helper,
                    keys(menu.getSlot(0).getItem()).equals(event.enchantments().keySet()),
                    "enchantments " + keys(menu.getSlot(0).getItem()));
            require(helper, player.experienceLevel == LEVELS - 3, "levels " + levels(player));
            counts(helper, player, 1, LAPIS - 3, "after");
        }
        player.closeContainer();
        leave(helper, player);
        helper.succeed();
    }

    /** Every refusal leaves the item as it was and takes neither levels nor lapis. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aRefusedEnchantTakesNothing(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        List<Consumer<Enchanting>> refusals =
                List.of(
                        e -> e.cancelled(true),
                        e -> e.levelCost(LEVELS + 1),
                        e -> e.enchantments().clear(),
                        e -> player.closeContainer(),
                        e -> {
                            EnchantmentMenu menu = (EnchantmentMenu) player.containerMenu;
                            player.getInventory().add(menu.getSlot(0).getItem().copy());
                            menu.getSlot(0).set(ItemStack.EMPTY);
                        },
                        e -> {
                            EnchantmentMenu menu = (EnchantmentMenu) player.containerMenu;
                            player.getInventory().add(menu.getSlot(1).getItem().copy());
                            menu.getSlot(1).set(ItemStack.EMPTY);
                        },
                        e -> {
                            EnchantmentMenu menu = (EnchantmentMenu) player.containerMenu;
                            ItemStack lapis = menu.getSlot(1).getItem();
                            player.getInventory().add(lapis.split(lapis.getCount() - 2));
                        });
        for (int i = 0; i < refusals.size(); i++) {
            try (Levels levels = new Levels(helper);
                    Subscription listening = enchants(helper, player, refusals.get(i))) {
                EnchantmentMenu menu = fill(helper, player, new ItemStack(Items.DIAMOND_SWORD));
                menu.clickMenuButton(player, 2);
                require(helper, player.experienceLevel == LEVELS, i + " " + levels(player));
                counts(helper, player, 1, LAPIS, "refusal " + i);
                require(helper, enchantedSwords(player) == 0, i + " enchanted");
                player.closeContainer();
                player.getInventory().clearContent();
            }
        }
        leave(helper, player);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void anEditedEnchantReachesTheItemAndTheMods(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        List<String> told = new ArrayList<>();
        Consumer<PlayerEnchantItemEvent> mod =
                event -> {
                    if (event.getEntity() == player) {
                        for (EnchantmentInstance instance : event.getEnchantments()) {
                            told.add(instance.enchantment.getRegisteredName() + instance.level);
                        }
                    }
                };
        NeoForge.EVENT_BUS.addListener(PlayerEnchantItemEvent.class, mod);
        try (Levels levels = new Levels(helper);
                Subscription listening =
                        enchants(
                                helper,
                                player,
                                e -> {
                                    e.enchantments().clear();
                                    e.enchantments().put("minecraft:unbreaking", 7);
                                    e.levelCost(1);
                                    EnchantmentMenu menu = (EnchantmentMenu) player.containerMenu;
                                    ItemStack named = menu.getSlot(0).getItem().copy();
                                    named.set(
                                            DataComponents.CUSTOM_NAME, Component.literal("kept"));
                                    e.item().set(bridge(helper).itemCodec().snapshot(named));
                                })) {
            EnchantmentMenu menu = fill(helper, player, new ItemStack(Items.DIAMOND_SWORD));
            menu.clickMenuButton(player, 1);
            ItemStack sword = menu.getSlot(0).getItem();
            require(
                    helper,
                    keys(sword).equals(java.util.Set.of("minecraft:unbreaking")),
                    "" + sword);
            require(helper, sword.getHoverName().getString().equals("kept"), "name lost");
            require(helper, told.equals(List.of("minecraft:unbreaking7")), "mods " + told);
            // The levels taken stay button + 1, whatever cost the plugin set.
            require(helper, player.experienceLevel == LEVELS - 2, levels(player));
            counts(helper, player, 1, LAPIS - 2, "after");
        } finally {
            NeoForge.EVENT_BUS.unregister(mod);
        }
        player.closeContainer();
        leave(helper, player);
        helper.succeed();
    }

    /** A book becomes one enchanted book; a plugin that refills the lapis pays with the new one. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aBookAndRefilledLapisCountOnce(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        try (Levels levels = new Levels(helper);
                Subscription listening =
                        enchants(
                                helper,
                                player,
                                e ->
                                        ((EnchantmentMenu) player.containerMenu)
                                                .getSlot(1)
                                                .set(new ItemStack(Items.LAPIS_LAZULI, LAPIS)))) {
            EnchantmentMenu menu = fill(helper, player, new ItemStack(Items.BOOK));
            menu.clickMenuButton(player, 2);
            ItemStack book = menu.getSlot(0).getItem();
            require(helper, book.is(Items.ENCHANTED_BOOK) && book.getCount() == 1, "" + book);
            require(helper, menu.getSlot(1).getItem().getCount() == LAPIS - 3, "lapis");
            require(helper, player.experienceLevel == LEVELS - 3, levels(player));
            require(helper, count(helper, player, Items.BOOK) == 0, "a book stayed");
            require(helper, count(helper, player, Items.ENCHANTED_BOOK) == 1, "books");
        }
        player.closeContainer();
        leave(helper, player);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void anEditThroughTheInventoryCountsToo(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        try (Levels levels = new Levels(helper);
                Subscription listening =
                        enchants(
                                helper,
                                player,
                                e -> {
                                    var top = e.view().top().orElseThrow();
                                    ItemStack named =
                                            ((EnchantmentMenu) player.containerMenu)
                                                    .getSlot(0)
                                                    .getItem()
                                                    .copy();
                                    named.set(
                                            DataComponents.CUSTOM_NAME, Component.literal("kept"));
                                    top.set(0, bridge(helper).itemCodec().snapshot(named));
                                })) {
            EnchantmentMenu menu = fill(helper, player, new ItemStack(Items.DIAMOND_SWORD));
            menu.clickMenuButton(player, 2);
            ItemStack sword = menu.getSlot(0).getItem();
            require(helper, sword.isEnchanted(), "not enchanted " + sword);
            require(helper, sword.getHoverName().getString().equals("kept"), "name lost");
            require(helper, player.experienceLevel == LEVELS - 3, levels(player));
            counts(helper, player, 1, LAPIS - 3, "after");
        }
        player.closeContainer();
        leave(helper, player);
        helper.succeed();
    }

    /**
     * A handler that gives the shifted item or lapis back to where it came from: the shift-click
     * must not move it again. It stops by itself far above that, so a failure does not hang.
     */
    @GameTest(template = "empty", batch = BATCH)
    public static void aShiftClickTheHandlerUndidEnds(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        List<ItemStack> shifted =
                List.of(
                        new ItemStack(Items.DIAMOND_SWORD),
                        new ItemStack(Items.BOOK, 5),
                        new ItemStack(Items.LAPIS_LAZULI, 3));
        try (Levels levels = new Levels(helper)) {
            for (ItemStack item : shifted) {
                int slot = item.is(Items.LAPIS_LAZULI) ? 1 : 0;
                int amount = item.getCount();
                EnchantmentMenu menu = open(helper, player);
                if (slot == 1) {
                    menu.getSlot(0).set(new ItemStack(Items.DIAMOND_SWORD));
                    MenuMixinSupport.settle();
                }
                player.getInventory().setItem(0, item.copy());
                int[] asked = {0};
                int[] given = {0};
                try (Subscription listening =
                        offers(
                                helper,
                                player,
                                o -> {
                                    ItemStack held = menu.getSlot(slot).getItem();
                                    if (++asked[0] < 20 && !held.isEmpty()) {
                                        ItemStack back = held.copy();
                                        menu.getSlot(slot).set(ItemStack.EMPTY);
                                        player.getInventory().add(back);
                                        given[0]++;
                                    }
                                })) {
                    menu.clicked(hotbarSlot(player, 0), 0, ClickType.QUICK_MOVE, player);
                }
                require(helper, given[0] == 1, item + " given back " + given[0] + " times");
                int left = count(helper, player, item.getItem());
                require(helper, left == amount, item + " left " + left);
                player.closeContainer();
                player.getInventory().clearContent();
            }
        }
        leave(helper, player);
        helper.succeed();
    }

    /** An identical item put in place of the one the handler moved away is the one enchanted. */
    @GameTest(template = "empty", batch = BATCH)
    public static void anIdenticalItemSwappedInIsEnchanted(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        try (Levels levels = new Levels(helper);
                Subscription listening =
                        enchants(
                                helper,
                                player,
                                e -> {
                                    EnchantmentMenu menu = (EnchantmentMenu) player.containerMenu;
                                    player.getInventory().add(menu.getSlot(0).getItem());
                                    menu.getSlot(0).set(new ItemStack(Items.DIAMOND_SWORD));
                                })) {
            EnchantmentMenu menu = fill(helper, player, new ItemStack(Items.DIAMOND_SWORD));
            menu.clickMenuButton(player, 2);
            require(helper, menu.getSlot(0).getItem().isEnchanted(), "not enchanted");
            require(helper, player.experienceLevel == LEVELS - 3, levels(player));
            require(helper, enchantedSwords(player) == 1, "enchanted " + enchantedSwords(player));
            counts(helper, player, 2, LAPIS - 3, "the moved sword and the new one");
        }
        player.closeContainer();
        leave(helper, player);
        helper.succeed();
    }

    /** A stack of books only a plugin can put there stays as it is, and shift-click moves one. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aStackOfBooksIsNeitherCopiedNorLost(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        try (Levels levels = new Levels(helper);
                Subscription listening = enchants(helper, player, e -> {})) {
            // The game enchants no stack of books (BookItem#isEnchantable), and takes nothing.
            EnchantmentMenu menu = fill(helper, player, new ItemStack(Items.BOOK, 4));
            require(helper, !menu.clickMenuButton(player, 2), "pressed");
            require(helper, count(helper, player, Items.BOOK) == 4, "books");
            require(helper, menu.getSlot(1).getItem().getCount() == LAPIS, "lapis");
            require(helper, player.experienceLevel == LEVELS, levels(player));
            player.closeContainer();
            player.getInventory().clearContent();
        }
        try (Levels levels = new Levels(helper);
                Subscription listening = offers(helper, player, o -> player.closeContainer())) {
            player.getInventory().setItem(0, new ItemStack(Items.BOOK, 5));
            EnchantmentMenu menu = open(helper, player);
            menu.clicked(hotbarSlot(player, 0), 0, ClickType.QUICK_MOVE, player);
            require(helper, player.containerMenu == player.inventoryMenu, "still open");
            int books = count(helper, player, Items.BOOK);
            require(helper, books == 5, "books " + books);
        }
        leave(helper, player);
        helper.succeed();
    }

    /** The offers of the enchanted item are not asked, and neither is a mod's own table. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aModsTableAndAnEnchantedItemAreNotAsked(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        int[] asked = {0, 0};
        try (Levels levels = new Levels(helper);
                Subscription first = offers(helper, player, o -> asked[0]++);
                Subscription second = enchants(helper, player, e -> asked[1]++)) {
            EnchantmentMenu menu = fill(helper, player, new ItemStack(Items.DIAMOND_SWORD));
            // Outside a click a slot write of the game changes the table twice.
            int before = asked[0];
            require(helper, before > 0, "no offers");
            menu.clickMenuButton(player, 2);
            require(helper, asked[0] == before && asked[1] == 1, asked[0] + " " + asked[1]);
            player.closeContainer();
            player.getInventory().clearContent();

            player.openMenu(
                    new SimpleMenuProvider(
                            (id, inventory, who) ->
                                    new EnchantmentMenu(id, inventory, access(helper)) {},
                            Component.literal("Mod")));
            EnchantmentMenu mod = (EnchantmentMenu) player.containerMenu;
            player.experienceLevel = LEVELS;
            mod.getSlot(1).set(new ItemStack(Items.LAPIS_LAZULI, LAPIS));
            mod.getSlot(0).set(new ItemStack(Items.DIAMOND_SWORD));
            mod.clickMenuButton(player, 2);
            require(helper, mod.getSlot(0).getItem().isEnchanted(), "not enchanted");
            require(helper, asked[0] == before && asked[1] == 1, asked[0] + " " + asked[1]);
        }
        player.closeContainer();
        leave(helper, player);
        helper.succeed();
    }

    /**
     * A mod writes item and lapis and presses a button before the server task: the refusal of the
     * offers, still owed, holds.
     */
    @GameTest(template = "empty", batch = BATCH)
    public static void aRefusalHoldsForAPressBeforeTheServerTask(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        int[] asked = {0};
        try (Levels levels = new Levels(helper);
                Subscription listening =
                        offers(
                                helper,
                                player,
                                o -> {
                                    asked[0]++;
                                    o.cancelled(true);
                                })) {
            EnchantmentMenu menu = writeUnasked(helper, player);
            boolean pressed = menu.clickMenuButton(player, 0);
            require(helper, enchantedSwords(player) == 0, "enchanted although refused");
            require(helper, !pressed, "pressed");
            require(helper, player.experienceLevel == LEVELS, levels(player));
            counts(helper, player, 1, LAPIS, "refused press");
            require(helper, asked[0] == 1, "asked " + asked[0]);
            MenuMixinSupport.settle();
            require(helper, asked[0] == 1, "asked again " + asked[0]);
        }
        player.closeContainer();
        leave(helper, player);
        helper.succeed();
    }

    /** The same press when the handler closes the window: nothing is enchanted or taken. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aCloseOnTheOwedOffersStopsThePress(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        try (Levels levels = new Levels(helper);
                Subscription listening = offers(helper, player, o -> player.closeContainer())) {
            EnchantmentMenu menu = writeUnasked(helper, player);
            boolean pressed = menu.clickMenuButton(player, 0);
            require(helper, player.containerMenu == player.inventoryMenu, "still open");
            require(helper, enchantedSwords(player) == 0, "enchanted in a closed window");
            require(helper, !pressed, "pressed");
            require(helper, player.experienceLevel == LEVELS, levels(player));
            counts(helper, player, 1, LAPIS, "closed press");
        }
        leave(helper, player);
        helper.succeed();
    }

    /** Item and lapis written as a mod does it, with the offers still owed to the plugins. */
    private static EnchantmentMenu writeUnasked(GameTestHelper helper, ServerPlayer player) {
        EnchantmentMenu menu = open(helper, player);
        player.experienceLevel = LEVELS;
        menu.getSlot(1).set(new ItemStack(Items.LAPIS_LAZULI, LAPIS));
        menu.getSlot(0).set(new ItemStack(Items.DIAMOND_SWORD));
        require(helper, menu.costs[0] > 0, "no offers of the game");
        return menu;
    }

    /** A mod that fixes the levels offered at this test's table. */
    private static final class Levels implements AutoCloseable {
        private final Consumer<EnchantmentLevelSetEvent> listener;

        Levels(GameTestHelper helper) {
            BlockPos table = helper.absolutePos(STAND);
            listener =
                    event -> {
                        if (event.getPos().equals(table)) {
                            event.setEnchantLevel(
                                    event.getEnchantRow() == 0
                                            ? 4
                                            : event.getEnchantRow() == 1 ? 9 : 30);
                        }
                    };
            NeoForge.EVENT_BUS.addListener(EnchantmentLevelSetEvent.class, listener);
        }

        @Override
        public void close() {
            NeoForge.EVENT_BUS.unregister(listener);
        }
    }

    private static ContainerLevelAccess access(GameTestHelper helper) {
        return ContainerLevelAccess.create(helper.getLevel(), helper.absolutePos(STAND));
    }

    private static EnchantmentMenu open(GameTestHelper helper, ServerPlayer player) {
        player.openMenu(
                new SimpleMenuProvider(
                        (id, inventory, who) -> new EnchantmentMenu(id, inventory, access(helper)),
                        Component.literal("Enchant")));
        return (EnchantmentMenu) player.containerMenu;
    }

    private static EnchantmentMenu fill(
            GameTestHelper helper, ServerPlayer player, ItemStack item) {
        EnchantmentMenu menu = open(helper, player);
        player.experienceLevel = LEVELS;
        menu.getSlot(1).set(new ItemStack(Items.LAPIS_LAZULI, LAPIS));
        menu.getSlot(0).set(item);
        MenuMixinSupport.settle();
        return menu;
    }

    private static java.util.Set<String> keys(ItemStack stack) {
        java.util.Set<String> keys = new java.util.HashSet<>();
        EnchantmentHelper.getEnchantmentsForCrafting(stack)
                .keySet()
                .forEach(holder -> keys.add(holder.getRegisteredName()));
        return keys;
    }

    private static String levels(ServerPlayer player) {
        return "levels " + player.experienceLevel;
    }

    private static int hotbarSlot(ServerPlayer player, int index) {
        for (var slot : player.containerMenu.slots) {
            if (slot.container == player.getInventory() && slot.getContainerSlot() == index) {
                return slot.index;
            }
        }
        throw new IllegalStateException("no hotbar slot");
    }

    /** As a mod's transfer: item and lapis go in one by one, the handler closes on the offers. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aModsTransferIntoTheTableLosesNothing(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        try (Levels levels = new Levels(helper);
                Subscription listening = offers(helper, player, o -> player.closeContainer())) {
            EnchantmentMenu menu = open(helper, player);
            menu.getSlot(1).safeInsert(new ItemStack(Items.LAPIS_LAZULI, 3));
            menu.getSlot(0).safeInsert(new ItemStack(Items.DIAMOND_SWORD));
            require(helper, player.containerMenu == menu, "asked during the transfer");
            MenuMixinSupport.settle();
            require(helper, player.containerMenu == player.inventoryMenu, "not asked");
            counts(helper, player, 1, 3, "transfer");
        } finally {
            leave(helper, player);
        }
        helper.succeed();
    }

    private static void counts(
            GameTestHelper helper, ServerPlayer player, int swords, int lapis, String what) {
        int sword = count(helper, player, Items.DIAMOND_SWORD);
        int stone = count(helper, player, Items.LAPIS_LAZULI);
        require(
                helper,
                sword == swords && stone == lapis,
                what + ": swords " + sword + " lapis " + stone);
    }

    private static int enchantedSwords(ServerPlayer player) {
        int found = 0;
        for (var slot : player.containerMenu.slots) {
            found += slot.getItem().isEnchanted() ? 1 : 0;
        }
        return found;
    }

    /** In the inventory, the cursor, the table's slots and on the ground. */
    private static int count(
            GameTestHelper helper, ServerPlayer player, net.minecraft.world.item.Item item) {
        int found = 0;
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            found += stack.is(item) ? stack.getCount() : 0;
        }
        if (player.containerMenu.getCarried().is(item)) {
            found += player.containerMenu.getCarried().getCount();
        }
        if (player.containerMenu instanceof EnchantmentMenu menu) {
            for (int slot = 0; slot < 2; slot++) {
                ItemStack stack = menu.getSlot(slot).getItem();
                found += stack.is(item) ? stack.getCount() : 0;
            }
        }
        AABB around = new AABB(helper.absolutePos(STAND)).inflate(8);
        for (ItemEntity entity :
                helper.getLevel().getEntitiesOfClass(ItemEntity.class, around, e -> true)) {
            found += entity.getItem().is(item) ? entity.getItem().getCount() : 0;
        }
        return found;
    }

    private static Subscription offers(
            GameTestHelper helper, ServerPlayer player, Consumer<EnchantOffers> handler) {
        return bridge(helper)
                .inventoryHooks()
                .menus()
                .enchantOffers()
                .subscribe(o -> {
                    if (player == null || o.player().uuid().equals(player.getUUID())) {
                        handler.accept(o);
                    }
                });
    }

    private static Subscription enchants(
            GameTestHelper helper, ServerPlayer player, Consumer<Enchanting> handler) {
        return bridge(helper)
                .inventoryHooks()
                .menus()
                .enchant()
                .subscribe(e -> {
                    if (player == null || e.player().uuid().equals(player.getUUID())) {
                        handler.accept(e);
                    }
                });
    }

    private static ServerPlayer join(GameTestHelper helper) {
        UUID id = UUID.randomUUID();
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-e-" + id.toString().substring(0, 8)), false);
        ServerPlayer player =
                new ServerPlayer(
                        helper.getLevel().getServer(),
                        helper.getLevel(),
                        cookie.gameProfile(),
                        cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        helper.getLevel().getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        player.setGameMode(GameType.SURVIVAL);
        player.getInventory().clearContent();
        player.moveTo(Vec3.atCenterOf(helper.absolutePos(STAND)));
        return player;
    }

    private static void leave(GameTestHelper helper, ServerPlayer player) {
        ServerPlayer live =
                helper.getLevel().getServer().getPlayerList().getPlayer(player.getUUID());
        if (live != null) {
            live.disconnect();
            helper.getLevel().getServer().getPlayerList().remove(live);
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
