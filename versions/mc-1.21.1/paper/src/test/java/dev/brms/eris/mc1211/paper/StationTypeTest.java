// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.brms.eris.bridge.EnchantOffers;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.MerchantTrade;
import dev.brms.eris.bridge.OpenView;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Optional;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.enchantments.EnchantmentOffer;
import org.bukkit.entity.Villager;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.AnvilInventory;
import org.bukkit.inventory.CartographyInventory;
import org.bukkit.inventory.CraftingInventory;
import org.bukkit.inventory.EnchantingInventory;
import org.bukkit.inventory.GrindstoneInventory;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryView;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.LoomInventory;
import org.bukkit.inventory.Merchant;
import org.bukkit.inventory.MerchantInventory;
import org.bukkit.inventory.SmithingInventory;
import org.bukkit.inventory.StonecutterInventory;
import org.bukkit.inventory.view.AnvilView;
import org.bukkit.inventory.view.EnchantmentView;
import org.bukkit.inventory.view.LoomView;
import org.bukkit.inventory.view.MerchantView;
import org.bukkit.inventory.view.StonecutterView;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** The types, classes and contents of the station windows (ADR-070, P1). */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class StationTypeTest {

    private final FakeBridge game = new FakeBridge();
    private PaperBinding binding;
    private int players;

    @BeforeAll
    void start(@TempDir Path tmp) throws IOException {
        Files.copy(
                PaperBindingEndToEndTest.fixtureJar("hello"),
                Files.createDirectories(tmp.resolve("plugins")).resolve("hello.jar"),
                StandardCopyOption.REPLACE_EXISTING);
        binding =
                new PaperBinding(
                        game,
                        getClass().getClassLoader(),
                        tmp.resolve("plugins"),
                        System.getLogger("eris-test"));
        binding.start();
    }

    @AfterAll
    void stop() {
        binding.close();
    }

    private record Window(FakeItems.FakeInventory top, InventoryView view) {}

    private Window open(String menu, int size) {
        return open(menu, size, true);
    }

    private Window open(String menu, int size, boolean state) {
        FakeBridge.FakePlayer fake = game.connect("Station" + players++);
        FakeItems.FakeInventory top = new FakeItems.FakeInventory(game, size, menu);
        // The state a vanilla menu of these two has, which tells it from a mod's subclass.
        if (state && menu.equals("minecraft:enchantment")) {
            top.enchanting = new FakeEventContracts.FakeEnchantState();
        }
        if (state && menu.equals("minecraft:merchant")) {
            top.merchant = new FakeEventContracts.FakeMerchant();
        }
        fake.view = new OpenView(Optional.of(top), "Station", menu);
        return new Window(top, Bukkit.getPlayer(fake.uuid()).getOpenInventory());
    }

    @ParameterizedTest
    @CsvSource({
        "minecraft:crafting,10,WORKBENCH,10",
        "minecraft:anvil,3,ANVIL,2",
        "minecraft:smithing,4,SMITHING,3",
        "minecraft:grindstone,3,GRINDSTONE,2",
        "minecraft:stonecutter,2,STONECUTTER,1",
        "minecraft:loom,4,LOOM,3",
        "minecraft:cartography_table,3,CARTOGRAPHY,2",
        "minecraft:enchantment,2,ENCHANTING,2",
        "minecraft:merchant,3,MERCHANT,3"
    })
    void aStationHasPapersTypeAndContents(String menu, int size, InventoryType type, int content) {
        Window window = open(menu, size);
        Inventory top = window.view().getTopInventory();

        assertThat(top.getType()).isEqualTo(type);
        assertThat(window.view().getType()).isEqualTo(type);
        assertThat(top.getSize()).isEqualTo(size);
        assertThat(top.getContents()).hasSize(content);
        assertThat(top.getStorageContents()).hasSize(content);
        assertThat(top).isInstanceOf(apiOf(type));
    }

    private static Class<?> apiOf(InventoryType type) {
        return switch (type) {
            case WORKBENCH -> CraftingInventory.class;
            case ANVIL -> AnvilInventory.class;
            case SMITHING -> SmithingInventory.class;
            case GRINDSTONE -> GrindstoneInventory.class;
            case STONECUTTER -> StonecutterInventory.class;
            case LOOM -> LoomInventory.class;
            case CARTOGRAPHY -> CartographyInventory.class;
            case ENCHANTING -> EnchantingInventory.class;
            case MERCHANT -> MerchantInventory.class;
            default -> throw new IllegalArgumentException(type.name());
        };
    }

    /** A mod's subclass keeps the menu type while its container is one part of the window. */
    @ParameterizedTest
    @CsvSource({
        "minecraft:crafting,1",
        "minecraft:crafting,9",
        "minecraft:anvil,2",
        "minecraft:smithing,3",
        "minecraft:grindstone,2",
        "minecraft:stonecutter,1",
        "minecraft:loom,3",
        "minecraft:cartography_table,2"
    })
    void anotherSizeUnderAStationKeyStaysAChest(String menu, int size) {
        Inventory top = open(menu, size).view().getTopInventory();

        assertThat(top.getType()).isEqualTo(InventoryType.CHEST);
        assertThat(top).isNotInstanceOf(CraftingInventory.class);
        assertThat(top.getContents()).hasSize(size);
    }

    @ParameterizedTest
    @CsvSource({"minecraft:enchantment,2", "minecraft:merchant,3"})
    void aSubclassWithTheSameSizeButNoStateStaysAChest(String menu, int size) {
        Inventory top = open(menu, size, false).view().getTopInventory();

        assertThat(top.getType()).isEqualTo(InventoryType.CHEST);
        assertThat(top).isNotInstanceOf(EnchantingInventory.class);
        assertThat(top).isNotInstanceOf(MerchantInventory.class);
    }

    @Test
    void addItemLeavesTheResultOfAnAnvilAlone() {
        Window window = open("minecraft:anvil", 3);
        Inventory top = window.view().getTopInventory();

        var left =
                top.addItem(
                        new ItemStack(Material.DIAMOND, 64),
                        new ItemStack(Material.STICK, 64),
                        new ItemStack(Material.STONE, 1));

        assertThat(left).containsOnlyKeys(2);
        assertThat(window.top().slots().get(2).isEmpty()).isTrue();
        top.setItem(2, new ItemStack(Material.ENDER_PEARL, 1));
        assertThat(top.contains(Material.ENDER_PEARL)).isFalse();
        assertThat(((AnvilInventory) top).getResult().getType()).isEqualTo(Material.ENDER_PEARL);
        top.clear();
        assertThat(window.top().slots().get(2).isEmpty()).isTrue();
    }

    @Test
    void theWorkbenchNamesItsGridAndResult() {
        Window window = open("minecraft:crafting", 10);
        CraftingInventory top = (CraftingInventory) window.view().getTopInventory();
        top.setMatrix(new ItemStack[] {new ItemStack(Material.STONE, 2)});
        top.setResult(new ItemStack(Material.STICK, 4));

        assertThat(top.getMatrix()).hasSize(9);
        assertThat(top.getMatrix()[0].getAmount()).isEqualTo(2);
        assertThat(top.getMatrix()[1]).isNull();
        assertThat(top.getItem(1).getType()).isEqualTo(Material.STONE);
        assertThat(top.getResult().getType()).isEqualTo(Material.STICK);
        assertThat(top.getRecipe()).isNull();
        // A recipe Bukkit cannot show reads as none.
        window.top().recipeKey = "minecraft:oak_planks";
        assertThat(top.getRecipe()).isNull();
        window.top().recipeKey = "Not A Key";
        assertThat(top.getRecipe()).isNull();
        top.clear();
        assertThat(window.top().slots().get(0).isEmpty()).isTrue();
    }

    /** As Paper: empty slots are air stacks, so addItem only tops up what is there. */
    @Test
    void addItemFindsNoFreeSlotInACraftingInventory() {
        Window window = open("minecraft:crafting", 10);
        Inventory top = window.view().getTopInventory();
        top.setItem(1, new ItemStack(Material.STONE, 60));

        var left = top.addItem(new ItemStack(Material.STONE, 10), new ItemStack(Material.STICK, 1));

        assertThat(left.get(0).getAmount()).isEqualTo(6);
        assertThat(left.get(1).getAmount()).isEqualTo(1);
        assertThat(top.firstEmpty()).isEqualTo(-1);
        assertThat(top.getContents()).doesNotContainNull();
        assertThat(window.top().slots().get(0).isEmpty()).isTrue();
        assertThat(window.top().slots().get(1).count()).isEqualTo(64);
        assertThat(window.top().slots().get(2).isEmpty()).isTrue();
    }

    @Test
    void theAnvilViewReadsAndWritesTheMenusState() {
        FakeBridge.FakePlayer fake = game.connect("Smith" + players++);
        FakeItems.FakeInventory top = new FakeItems.FakeInventory(game, 3, "minecraft:anvil");
        FakeEventContracts.FakeAnvilState state = new FakeEventContracts.FakeAnvilState();
        state.cost = 7;
        state.renameText = "Sting";
        top.anvil = state;
        fake.view = new OpenView(Optional.of(top), "Repair", "minecraft:anvil");

        AnvilView view = (AnvilView) Bukkit.getPlayer(fake.uuid()).getOpenInventory();
        view.setRepairCost(3);
        view.setRepairItemCountCost(2);

        assertThat(view.getRenameText()).isEqualTo("Sting");
        assertThat(view.getRepairCost()).isEqualTo(3);
        assertThat(state.cost).isEqualTo(3);
        assertThat(state.itemCost).isEqualTo(2);
        assertThat(view.getMaximumRepairCost()).isEqualTo(40);
    }

    @Test
    void theEnchantingViewCarriesTheSeedAndTheOffers() {
        Window window = open("minecraft:enchantment", 2);
        FakeEventContracts.FakeEnchantState state = new FakeEventContracts.FakeEnchantState();
        state.offers(
                java.util.Arrays.asList(
                        new EnchantOffers.Offer("minecraft:sharpness", 2, 8), null, null));
        window.top().enchanting = state;
        EnchantmentView view = (EnchantmentView) window.view();

        EnchantmentOffer[] offers = view.getOffers();
        view.setEnchantmentSeed(42);
        view.setOffers(offers);

        assertThat(view.getEnchantmentSeed()).isEqualTo(42);
        assertThat(offers[0].getEnchantment().getKey().getKey()).isEqualTo("sharpness");
        assertThat(offers[1]).isNull();
        assertThat(state.offers().get(0))
                .isEqualTo(new EnchantOffers.Offer("minecraft:sharpness", 2, 8));
        assertThatThrownBy(() -> view.setOffers(new EnchantmentOffer[2]))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void theTradingViewNamesTheTradeOfTheShownResult() {
        Window window = open("minecraft:merchant", 3);
        FakeEventContracts.FakeMerchant merchant = new FakeEventContracts.FakeMerchant();
        merchant.trades.add(trade("minecraft:diamond", 6));
        merchant.trades.add(trade("minecraft:stick", 4));
        window.top().merchant = merchant;
        MerchantView view = (MerchantView) window.view();
        MerchantInventory top = view.getTopInventory();

        assertThat(top.getSelectedRecipe()).isNull();
        window.top().slots().set(2, ItemSnapshot.of("minecraft:stick", 4));
        assertThat(top.getSelectedRecipeIndex()).isZero();
        assertThat(top.getSelectedRecipe().getResult().getType()).isEqualTo(Material.STICK);
        assertThat(view.getMerchant().getRecipeCount()).isEqualTo(2);
    }

    /** ADR-071 W1: a villager is a {@code Merchant}, read through the window it is traded in. */
    @Test
    void theMerchantOfAVillagerIsTheVillagerAndAnswersItsRecipes() {
        var villager =
                new FakeWorlds.FakeLiving(
                        game,
                        "minecraft:villager",
                        new LocationRecord("minecraft:overworld", 0, 64, 0, 0, 0));
        Window window = open("minecraft:merchant", 3);
        FakeEventContracts.FakeMerchant merchant = window.top().merchant;
        merchant.trader = villager;
        merchant.trades.add(trade("minecraft:diamond", 6));
        MerchantView view = (MerchantView) window.view();

        Merchant found = view.getMerchant();

        assertThat(found).isInstanceOf(Villager.class);
        assertThat(view.getTopInventory().getMerchant()).isSameAs(found);
        assertThat(found.getRecipeCount()).isEqualTo(1);
        assertThat(found.getRecipe(0).getResult().getType()).isEqualTo(Material.DIAMOND);
        assertThat(found.getRecipes()).hasSize(1);
        assertThatThrownBy(() -> found.getRecipe(1)).isInstanceOf(IndexOutOfBoundsException.class);
        assertThat(found.isTrading()).isTrue();
        assertThat(found.getTrader()).isSameAs(view.getPlayer());
        assertThatThrownBy(() -> found.setRecipes(List.of()))
                .isInstanceOf(UnsupportedOperationException.class);

        // Nobody has the window: the recipes are not known, and saying so beats an empty list.
        game.online.forEach(
                player -> player.view = new OpenView(Optional.empty(), "Crafting", null));
        assertThat(found.isTrading()).isFalse();
        assertThat(found.getTrader()).isNull();
        assertThatThrownBy(found::getRecipes).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void aTraderWithoutAMerchantWrapperStillAnswersItsRecipes() {
        Window window = open("minecraft:merchant", 3);
        FakeEventContracts.FakeMerchant merchant = window.top().merchant;
        merchant.trades.add(trade("minecraft:stick", 4));
        MerchantView view = (MerchantView) window.view();

        Merchant found = view.getMerchant();

        assertThat(found).isEqualTo(view.getMerchant()).isNotInstanceOf(Villager.class);
        assertThat(found.getRecipe(0).getResult().getAmount()).isEqualTo(4);
        assertThat(found.getTrader()).isSameAs(view.getPlayer());
    }

    private static MerchantTrade trade(String result, int count) {
        return new MerchantTrade(
                ItemSnapshot.of(result, count),
                List.of(ItemSnapshot.of("minecraft:diamond", 1)),
                0,
                12,
                true,
                2,
                0.05f,
                0,
                0);
    }

    @Test
    void theStonecutterAndLoomViewsHaveTheirInterfaces() {
        assertThat(open("minecraft:stonecutter", 2).view()).isInstanceOf(StonecutterView.class);
        assertThat(open("minecraft:loom", 4).view()).isInstanceOf(LoomView.class);
        assertThat(open("minecraft:generic_9x3", 27).view().getType())
                .isEqualTo(InventoryType.CHEST);
    }
}
