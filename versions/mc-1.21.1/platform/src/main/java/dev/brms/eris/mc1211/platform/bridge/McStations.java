// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.AnvilState;
import dev.brms.eris.bridge.EnchantOffers;
import dev.brms.eris.bridge.EnchantState;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.MerchantBridge;
import dev.brms.eris.bridge.MerchantTrade;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.IdMap;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.CartographyTableMenu;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.EnchantmentMenu;
import net.minecraft.world.inventory.GrindstoneMenu;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.ItemCombinerMenu;
import net.minecraft.world.inventory.LoomMenu;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.inventory.SmithingMenu;
import net.minecraft.world.inventory.StonecutterMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SmithingRecipeInput;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.level.Level;

/**
 * The anvil, merchant and enchanting state of a station menu, its current recipe and the block it
 * stands on (ADR-070). The views read the menu itself, so after it closes they answer its last
 * values; a write then does nothing.
 */
final class McStations {

    private McStations() {}

    /** Where the station is, or where the player stood when a plugin opened it. */
    static Optional<LocationRecord> location(AbstractContainerMenu menu) {
        ContainerLevelAccess access = access(menu);
        if (access instanceof McMenus.PlayerAccess at) {
            return Optional.of(record(at.level(), at.openedAt()));
        }
        return access == null ? Optional.empty() : access.evaluate(McStations::record);
    }

    private static LocationRecord record(Level level, BlockPos pos) {
        return new LocationRecord(
                level.dimension().location().toString(), pos.getX(), pos.getY(), pos.getZ(), 0, 0);
    }

    private static ContainerLevelAccess access(AbstractContainerMenu menu) {
        return switch (menu) {
            case CraftingMenu crafting -> crafting.access;
            case ItemCombinerMenu combiner -> combiner.access;
            case GrindstoneMenu grindstone -> grindstone.access;
            case StonecutterMenu stonecutter -> stonecutter.access;
            case LoomMenu loom -> loom.access;
            case CartographyTableMenu cartography -> cartography.access;
            case EnchantmentMenu enchantment -> enchantment.access;
            default -> null;
        };
    }

    /** The player whose window this is. */
    static Player viewer(AbstractContainerMenu menu) {
        for (var slot : menu.slots) {
            if (slot.container instanceof Inventory inventory) {
                return inventory.player;
            }
        }
        return null;
    }

    private static boolean open(AbstractContainerMenu menu) {
        Player player = viewer(menu);
        return player != null && player.containerMenu == menu;
    }

    static Optional<AnvilState> anvil(AbstractContainerMenu menu) {
        if (!(menu instanceof AnvilMenu anvil)) {
            return Optional.empty();
        }
        return Optional.of(
                new AnvilState() {
                    @Override
                    public int cost() {
                        return anvil.cost.get();
                    }

                    @Override
                    public void cost(int levels) {
                        if (open(anvil)) {
                            anvil.cost.set(levels);
                        }
                    }

                    @Override
                    public int itemCost() {
                        return anvil.repairItemCountCost;
                    }

                    @Override
                    public void itemCost(int count) {
                        if (open(anvil)) {
                            anvil.repairItemCountCost = count;
                        }
                    }

                    @Override
                    public Optional<String> renameText() {
                        return Optional.ofNullable(anvil.itemName).filter(name -> !name.isEmpty());
                    }
                });
    }

    static Optional<MerchantBridge> merchant(ErisGameBridge bridge, AbstractContainerMenu menu) {
        if (!(menu instanceof MerchantMenu merchant)) {
            return Optional.empty();
        }
        return Optional.of(
                new MerchantBridge() {
                    @Override
                    public List<MerchantTrade> trades() {
                        List<MerchantTrade> trades = new ArrayList<>();
                        for (MerchantOffer offer : merchant.getOffers()) {
                            trades.add(trade(bridge, offer));
                        }
                        return trades;
                    }

                    @Override
                    public Optional<EntityBridge> entity() {
                        return merchant.trader instanceof Entity trading
                                ? Optional.of(bridge.entity(trading))
                                : Optional.empty();
                    }

                    @Override
                    public int selectedIndex() {
                        return merchant.tradeContainer.selectionHint;
                    }
                });
    }

    private static MerchantTrade trade(ErisGameBridge bridge, MerchantOffer offer) {
        List<ItemSnapshot> ingredients = new ArrayList<>();
        ingredients.add(snapshot(bridge, offer.getBaseCostA()));
        ItemStack second = offer.getCostB();
        if (!second.isEmpty()) {
            ingredients.add(snapshot(bridge, second));
        }
        return new MerchantTrade(
                snapshot(bridge, offer.getResult()),
                ingredients,
                offer.getUses(),
                offer.getMaxUses(),
                offer.shouldRewardExp(),
                offer.getXp(),
                offer.getPriceMultiplier(),
                offer.getDemand(),
                offer.getSpecialPriceDiff());
    }

    private static ItemSnapshot snapshot(ErisGameBridge bridge, ItemStack stack) {
        return bridge.itemCodec().snapshot(stack);
    }

    static Optional<EnchantState> enchanting(AbstractContainerMenu menu) {
        if (!(menu instanceof EnchantmentMenu table)) {
            return Optional.empty();
        }
        Player player = viewer(table);
        if (player == null) {
            return Optional.empty();
        }
        var registry = player.level().registryAccess().registryOrThrow(Registries.ENCHANTMENT);
        IdMap<Holder<Enchantment>> ids = registry.asHolderIdMap();
        return Optional.of(
                new EnchantState() {
                    @Override
                    public int seed() {
                        return table.enchantmentSeed.get();
                    }

                    @Override
                    public void seed(int seed) {
                        if (open(table)) {
                            table.enchantmentSeed.set(seed);
                        }
                    }

                    @Override
                    public List<EnchantOffers.Offer> offers() {
                        EnchantOffers.Offer[] offers = new EnchantOffers.Offer[3];
                        for (int i = 0; i < 3; i++) {
                            Holder<Enchantment> shown =
                                    table.enchantClue[i] < 0
                                            ? null
                                            : ids.byId(table.enchantClue[i]);
                            if (shown != null) {
                                offers[i] =
                                        new EnchantOffers.Offer(
                                                shown.getRegisteredName(),
                                                table.levelClue[i],
                                                table.costs[i]);
                            }
                        }
                        return Collections.unmodifiableList(Arrays.asList(offers));
                    }

                    @Override
                    public void offers(List<EnchantOffers.Offer> offers) {
                        if (offers.size() != 3) {
                            throw new IllegalArgumentException(
                                    "offers must have 3 places: " + offers.size());
                        }
                        // Resolved first: a bad key leaves the table as it was.
                        int[] clues = new int[3];
                        for (int i = 0; i < 3; i++) {
                            EnchantOffers.Offer offer = offers.get(i);
                            clues[i] =
                                    offer == null ? -1 : ids.getId(holder(offer.enchantmentKey()));
                        }
                        if (!open(table)) {
                            return;
                        }
                        for (int i = 0; i < 3; i++) {
                            EnchantOffers.Offer offer = offers.get(i);
                            table.enchantClue[i] = clues[i];
                            table.levelClue[i] = offer == null ? -1 : offer.level();
                            table.costs[i] = offer == null ? 0 : offer.cost();
                        }
                        table.broadcastChanges();
                    }

                    private Holder<Enchantment> holder(String key) {
                        return registry.getHolder(
                                        net.minecraft.resources.ResourceLocation.parse(key))
                                .<Holder<Enchantment>>map(found -> found)
                                .orElseThrow(() ->
                                        new IllegalArgumentException(
                                                "Unknown enchantment: " + key));
                    }
                });
    }

    /** The recipe that matches the grid of a crafting table or of the own screen now. */
    static Optional<RecipeHolder<CraftingRecipe>> craftingRecipe(AbstractContainerMenu menu) {
        Player player = viewer(menu);
        if (player == null) {
            return Optional.empty();
        }
        // The workbench's grid is 3x3, the own screen's 2x2; both start after the result.
        int width = menu instanceof CraftingMenu ? 3 : 2;
        List<ItemStack> grid = new ArrayList<>();
        for (int slot = 1; slot <= width * width; slot++) {
            grid.add(menu.getSlot(slot).getItem());
        }
        Level level = player.level();
        return level.getRecipeManager()
                .getRecipeFor(RecipeType.CRAFTING, CraftingInput.of(width, width, grid), level);
    }

    /** The recipe that matches the inputs now; the one used last is not asked. */
    static Optional<String> recipeKey(AbstractContainerMenu menu) {
        Player player = menu == null ? null : viewer(menu);
        if (player == null) {
            return Optional.empty();
        }
        Level level = player.level();
        if (menu instanceof CraftingMenu || menu instanceof InventoryMenu) {
            return craftingRecipe(menu).map(found -> found.id().toString());
        }
        if (menu instanceof SmithingMenu) {
            SmithingRecipeInput input =
                    new SmithingRecipeInput(
                            menu.getSlot(0).getItem(),
                            menu.getSlot(1).getItem(),
                            menu.getSlot(2).getItem());
            return level.getRecipeManager()
                    .getRecipeFor(RecipeType.SMITHING, input, level)
                    .map(found -> found.id().toString());
        }
        return Optional.empty();
    }
}
