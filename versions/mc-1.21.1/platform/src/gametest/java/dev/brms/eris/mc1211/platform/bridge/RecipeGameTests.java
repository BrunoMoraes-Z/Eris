// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.InventoryBridge;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.RecipeInfo;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.PluginService;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ServerboundPlaceRecipePacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.ShapedRecipePattern;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.crafting.DataComponentIngredient;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** The recipe list and the guard of a grid a plugin wrote into (ADR-069 section 2). */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class RecipeGameTests {

    private static final List<ServerPlayer> JOINED = new ArrayList<>();
    private static final String BATCH = "eris_recipes";

    private RecipeGameTests() {}

    @GameTest(template = "empty", batch = BATCH)
    public static void theGameRecipesAreDescribed(GameTestHelper helper) {
        var recipes = bridge(helper).recipes();
        require(
                helper,
                info(helper, "minecraft:stick") instanceof RecipeInfo.Shaped s
                        && s.width() == 1
                        && s.height() == 2
                        && s.result().count() == 4
                        && !s.ingredients().get(0).exact()
                        && !s.ingredients().get(0).choices().isEmpty(),
                "stick " + info(helper, "minecraft:stick"));
        require(
                helper,
                info(helper, "minecraft:oak_planks") instanceof RecipeInfo.Shapeless p
                        && p.ingredients().size() == 1,
                "planks");
        require(
                helper,
                info(helper, "minecraft:iron_ingot_from_blasting_raw_iron")
                                instanceof RecipeInfo.Cooking c
                        && c.ticks() == 100,
                "blasting");
        require(
                helper,
                info(helper, "minecraft:stone_slab_from_stone_stonecutting")
                        instanceof RecipeInfo.Stonecutting,
                "stonecutting");
        require(
                helper,
                info(helper, "minecraft:netherite_sword_smithing") instanceof RecipeInfo.Smithing t
                        && !t.trim()
                        && !t.result().isEmpty(),
                "transform");
        require(
                helper,
                info(helper, "minecraft:coast_armor_trim_smithing_template_smithing_trim")
                                instanceof RecipeInfo.Smithing trim
                        && trim.trim()
                        && trim.result().isEmpty(),
                "trim");
        require(
                helper,
                info(helper, "minecraft:armor_dye") instanceof RecipeInfo.Special,
                "armor dye");
        require(helper, recipes.byKey("minecraft:nothing").isEmpty(), "unknown key");
        require(helper, recipes.byKey("not a key").isEmpty(), "bad key");

        List<RecipeInfo> all = recipes.all();
        require(helper, all == recipes.all(), "a new list without a change");
        List<String> order =
                helper.getLevel().getRecipeManager().getOrderedRecipes().stream()
                        .map(holder -> holder.id().toString())
                        .toList();
        require(
                helper,
                all.stream().map(RecipeInfo::key).toList().equals(order),
                "vanilla recipes missing or out of order: " + all.size() + " of " + order.size());
        helper.succeed();
    }

    /**
     * A mod's subclass is {@code Special}, a component ingredient is exact, a recipe that throws is
     * left out, and replaced recipes give a new list.
     */
    @GameTest(template = "empty", batch = BATCH)
    public static void aModsRecipeIsNeverShownAsAPlainOne(GameTestHelper helper) {
        RecipeManager manager = helper.getLevel().getRecipeManager();
        List<RecipeHolder<?>> original = new ArrayList<>(manager.getOrderedRecipes());
        List<RecipeInfo> before = bridge(helper).recipes().all();
        ItemStack named = new ItemStack(Items.DIRT);
        named.set(DataComponents.CUSTOM_NAME, Component.literal("special dirt"));
        var pattern = ShapedRecipePattern.of(Map.of('a', Ingredient.of(Items.DIRT)), "a");
        List<RecipeHolder<?>> added = new ArrayList<>(original);
        added.add(
                holder(
                        "subclass",
                        new ShapedRecipe(
                                "",
                                CraftingBookCategory.MISC,
                                pattern,
                                new ItemStack(Items.STONE)) {}));
        added.add(
                holder(
                        "exact",
                        new ShapedRecipe(
                                "",
                                CraftingBookCategory.MISC,
                                ShapedRecipePattern.of(
                                        Map.of('a', DataComponentIngredient.of(false, named)), "a"),
                                new ItemStack(Items.STONE))));
        added.add(
                holder(
                        "broken",
                        new ShapelessRecipe(
                                "",
                                CraftingBookCategory.MISC,
                                new ItemStack(Items.STONE),
                                net.minecraft.core.NonNullList.withSize(
                                        1, Ingredient.of(Items.DIRT))) {
                            @Override
                            public ItemStack getResultItem(
                                    net.minecraft.core.HolderLookup.Provider registries) {
                                throw new IllegalStateException("broken recipe of a test");
                            }
                        }));
        try {
            manager.replaceRecipes(added);
            List<RecipeInfo> all = bridge(helper).recipes().all();
            require(helper, all != before, "the list was kept");
            require(helper, all.size() == before.size() + 2, "size " + all.size());
            require(
                    helper,
                    info(helper, "eris_test:subclass") instanceof RecipeInfo.Special,
                    "subclass " + info(helper, "eris_test:subclass"));
            require(
                    helper,
                    info(helper, "eris_test:exact") instanceof RecipeInfo.Shaped s
                            && s.ingredients().get(0).exact()
                            && !s.ingredients().get(0).choices().get(0).set().isEmpty(),
                    "exact " + info(helper, "eris_test:exact"));
            require(
                    helper,
                    bridge(helper).recipes().byKey("eris_test:broken").isEmpty(),
                    "the broken recipe is listed");
        } finally {
            manager.replaceRecipes(original);
        }
        helper.succeed();
    }

    /**
     * A recipe book click would move a grid a plugin wrote into back to the player without asking
     * anybody. Before the write it does so; after it, it does nothing.
     */
    @GameTest(template = "empty", batch = BATCH)
    public static void aRecipeBookClickLeavesAWrittenGrid(GameTestHelper helper) {
        try {
            ServerPlayer player = join(helper);
            for (boolean own : new boolean[] {false, true}) {
                for (boolean written : new boolean[] {false, true}) {
                    InventoryBridge grid = open(helper, player, own);
                    if (written) {
                        grid.set(1, snapshot(helper, new ItemStack(Items.DIAMOND, 3)));
                    } else {
                        player.containerMenu.getSlot(1).set(new ItemStack(Items.DIAMOND, 3));
                    }
                    player.getInventory().setItem(9, new ItemStack(Items.OAK_LOG));
                    RecipeHolder<?> planks = recipe(helper, "minecraft:oak_planks");
                    player.getRecipeBook().add(planks);
                    player.connection.handlePlaceRecipe(
                            new ServerboundPlaceRecipePacket(
                                    player.containerMenu.containerId, planks, false));
                    int inGrid = count(player.containerMenu.getSlot(1).getItem(), Items.DIAMOND);
                    String where = (own ? "own" : "table") + " written=" + written;
                    require(
                            helper,
                            inGrid == (written ? 3 : 0),
                            where + ": " + inGrid + " in grid");
                    require(helper, items(player, Items.DIAMOND) == 3, where + ": diamonds");
                    require(helper, items(player, Items.OAK_LOG) == 1, where + ": logs");
                    close(player);
                }
            }
        } finally {
            leaveAll(helper);
        }
        helper.succeed();
    }

    /** What a recipe viewer's transfer does, against what a click does. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aWrittenGridIsTakenByClickOnly(GameTestHelper helper) {
        try {
            ServerPlayer player = join(helper);
            for (boolean own : new boolean[] {false, true}) {
                InventoryBridge grid = open(helper, player, own);
                grid.set(1, snapshot(helper, new ItemStack(Items.DIAMOND, 5)));
                Slot slot = player.containerMenu.getSlot(1);
                String where = own ? "own " : "table ";
                require(helper, !slot.mayPickup(player), where + "mayPickup outside a click");
                require(helper, slot.tryRemove(1, 64, player).isEmpty(), where + "removed");
                require(helper, slot.safeTake(1, 64, player).isEmpty(), where + "taken");
                require(helper, slot.getItem().getCount() == 5, where + "count changed");
                // Half by click: the rest stays held.
                player.containerMenu.clicked(1, 1, ClickType.PICKUP, player);
                require(
                        helper,
                        player.containerMenu.getCarried().getCount() == 3,
                        where + "a click did not take it");
                require(helper, !slot.mayPickup(player), where + "the note ended with items left");
                player.containerMenu.clicked(1, 0, ClickType.QUICK_MOVE, player);
                require(helper, slot.mayPickup(player), where + "the note stayed on an empty grid");
                slot.set(new ItemStack(Items.DIAMOND));
                require(helper, slot.mayPickup(player), where + "the player's own item is held");
                slot.set(ItemStack.EMPTY);
                // What is on the cursor goes back into the inventory to be counted.
                player.getInventory().add(player.containerMenu.getCarried());
                player.containerMenu.setCarried(ItemStack.EMPTY);
                require(
                        helper,
                        items(player, Items.DIAMOND) == 5,
                        where + "diamonds " + items(player, Items.DIAMOND));
                close(player);
            }
        } finally {
            leaveAll(helper);
        }
        helper.succeed();
    }

    /**
     * The note ends with the grid, however it is emptied: what the player puts into his own grid
     * afterwards is his. Nothing asks the slot in between, which must not be what ends it.
     */
    @GameTest(template = "empty", batch = BATCH)
    public static void theNoteEndsWhenTheGridIsEmptied(GameTestHelper helper) {
        try {
            ServerPlayer player = join(helper);
            RecipeHolder<?> planks = recipe(helper, "minecraft:oak_planks");
            player.getRecipeBook().add(planks);
            for (boolean byClose : new boolean[] {false, true}) {
                String where = byClose ? "close" : "click";
                InventoryBridge grid = open(helper, player, true);
                grid.set(1, snapshot(helper, new ItemStack(Items.DIAMOND, 3)));
                if (byClose) {
                    player.doCloseContainer();
                } else {
                    player.inventoryMenu.clicked(1, 0, ClickType.QUICK_MOVE, player);
                }
                require(
                        helper,
                        !player.inventoryMenu.getSlot(1).hasItem(),
                        where + " kept the item");
                player.inventoryMenu.getSlot(1).set(new ItemStack(Items.EMERALD, 2));
                require(
                        helper,
                        player.inventoryMenu.getSlot(1).mayPickup(player),
                        where + ": the player's own item is held");
                player.getInventory().setItem(9, new ItemStack(Items.OAK_LOG));
                player.connection.handlePlaceRecipe(
                        new ServerboundPlaceRecipePacket(
                                player.inventoryMenu.containerId, planks, false));
                require(
                        helper,
                        player.inventoryMenu.getSlot(1).getItem().is(Items.OAK_LOG)
                                && items(player, Items.EMERALD) == 2,
                        where + ": the recipe book is refused on the player's own items");
                close(player);
            }
        } finally {
            leaveAll(helper);
        }
        helper.succeed();
    }

    /** Shift-click and drag move a written grid as any other. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aWrittenGridIsShiftClickedAndDragged(GameTestHelper helper) {
        try {
            ServerPlayer player = join(helper);
            for (boolean own : new boolean[] {false, true}) {
                String where = own ? "own" : "table";
                InventoryBridge grid = open(helper, player, own);
                grid.set(1, snapshot(helper, new ItemStack(Items.DIAMOND, 5)));
                var menu = player.containerMenu;
                menu.setCarried(new ItemStack(Items.DIAMOND, 6));
                menu.clicked(-999, 0, ClickType.QUICK_CRAFT, player);
                menu.clicked(2, 1, ClickType.QUICK_CRAFT, player);
                menu.clicked(3, 1, ClickType.QUICK_CRAFT, player);
                menu.clicked(-999, 2, ClickType.QUICK_CRAFT, player);
                require(helper, menu.getSlot(2).getItem().getCount() == 3, where + " drag");
                require(helper, items(player, Items.DIAMOND) == 11, where + " drag count");
                menu.clicked(1, 0, ClickType.QUICK_MOVE, player);
                require(helper, !menu.getSlot(1).hasItem(), where + " shift-click");
                require(helper, items(player, Items.DIAMOND) == 11, where + " shift count");
                close(player);
            }
        } finally {
            leaveAll(helper);
        }
        helper.succeed();
    }

    /** Close, death and disconnect give a written grid back exactly once. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aWrittenGridIsGivenBackOnce(GameTestHelper helper) {
        try {
            for (int way = 0; way < 3; way++) {
                ServerPlayer player = join(helper);
                InventoryBridge grid = open(helper, player, false);
                grid.set(1, snapshot(helper, new ItemStack(Items.DIAMOND, 5)));
                if (way == 0) {
                    player.closeContainer();
                } else if (way == 1) {
                    player.die(player.damageSources().generic());
                    // The window of a dead player closes on the next tick or when he respawns.
                    player.closeContainer();
                } else {
                    leave(helper, player);
                }
                int found =
                        items(player, Items.DIAMOND) + onTheGround(helper, player, Items.DIAMOND);
                require(helper, found == 5, "way " + way + ": " + found);
                clearGround(helper, player);
                player.getInventory().clearContent();
                leave(helper, player);
            }
        } finally {
            leaveAll(helper);
        }
        helper.succeed();
    }

    // --- helpers -----------------------------------------------------------------------------

    private static InventoryBridge open(GameTestHelper helper, ServerPlayer player, boolean own) {
        if (!own) {
            player.openMenu(
                    McMenus.workstation("minecraft:crafting", Component.literal("Crafting")));
            return bridge(helper).wrap(player).openView().top().orElseThrow();
        }
        return bridge(helper).wrap(player).craftingGrid().orElseThrow();
    }

    private static void close(ServerPlayer player) {
        player.closeContainer();
        for (int slot = 1; slot <= 4; slot++) {
            player.inventoryMenu.getSlot(slot).set(ItemStack.EMPTY);
        }
        player.containerMenu.setCarried(ItemStack.EMPTY);
        player.getInventory().clearContent();
    }

    private static int count(ItemStack stack, net.minecraft.world.item.Item item) {
        return stack.is(item) ? stack.getCount() : 0;
    }

    /** In the inventory, on the cursor and in the open menu's grid. */
    private static int items(ServerPlayer player, net.minecraft.world.item.Item item) {
        int total = count(player.containerMenu.getCarried(), item);
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            total += count(player.getInventory().getItem(slot), item);
        }
        int grid = player.containerMenu == player.inventoryMenu ? 4 : 9;
        for (int slot = 1; slot <= grid; slot++) {
            total += count(player.containerMenu.getSlot(slot).getItem(), item);
        }
        return total;
    }

    private static List<net.minecraft.world.entity.item.ItemEntity> ground(
            GameTestHelper helper, ServerPlayer player) {
        return helper.getLevel()
                .getEntitiesOfClass(
                        net.minecraft.world.entity.item.ItemEntity.class,
                        new net.minecraft.world.phys.AABB(player.blockPosition()).inflate(12));
    }

    private static int onTheGround(
            GameTestHelper helper, ServerPlayer player, net.minecraft.world.item.Item item) {
        return ground(helper, player).stream().mapToInt(e -> count(e.getItem(), item)).sum();
    }

    private static void clearGround(GameTestHelper helper, ServerPlayer player) {
        ground(helper, player).forEach(net.minecraft.world.entity.Entity::discard);
    }

    private static RecipeHolder<?> holder(
            String path, net.minecraft.world.item.crafting.Recipe<?> recipe) {
        return new RecipeHolder<>(ResourceLocation.fromNamespaceAndPath("eris_test", path), recipe);
    }

    private static RecipeHolder<?> recipe(GameTestHelper helper, String key) {
        return helper.getLevel()
                .getRecipeManager()
                .byKey(ResourceLocation.parse(key))
                .orElseThrow();
    }

    private static RecipeInfo info(GameTestHelper helper, String key) {
        return bridge(helper).recipes().byKey(key).orElse(null);
    }

    private static ItemSnapshot snapshot(GameTestHelper helper, ItemStack stack) {
        return bridge(helper).itemCodec().snapshot(stack);
    }

    private static ServerPlayer join(GameTestHelper helper) {
        UUID id = UUID.randomUUID();
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-r-" + id.toString().substring(0, 8)), false);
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
