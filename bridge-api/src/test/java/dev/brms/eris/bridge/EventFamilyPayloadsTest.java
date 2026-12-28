// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** The payloads and default hook points of ADR-070 and the recipe types of ADR-069. */
class EventFamilyPayloadsTest {

    private static final BlockRef BLOCK =
            new BlockRef("minecraft:overworld", new BlockCoord(1, 2, 3));
    private static final ItemSnapshot STONE = ItemSnapshot.of("minecraft:stone", 1);
    private static final ProfileData PROFILE = new ProfileData(new UUID(1, 2), "Steve", List.of());

    private static <T> T fake(Class<T> type) {
        return type.cast(
                java.lang.reflect.Proxy.newProxyInstance(
                        type.getClassLoader(),
                        new Class<?>[] {type},
                        (proxy, method, args) -> null));
    }

    private static RecipeInfo.Cooking cooking() {
        return new RecipeInfo.Cooking(
                "mod:smelt",
                "",
                "misc",
                STONE,
                CookingKind.FURNACE,
                new RecipeInfo.Ingredient(List.of(STONE), false),
                0.1f,
                200);
    }

    @Test
    void defaultHookPointsNeverHaveASubscriber() throws Exception {
        List<Object> instances =
                List.of(
                        MenuHooks.none(),
                        FurnaceHooks.none(),
                        ChunkHooks.none(),
                        BorderHooks.none(),
                        RaidHooks.none(),
                        ServerHooks.none(),
                        ProfileHooks.none());
        int hooks = 0;
        for (Object instance : instances) {
            Class<?> type = instance.getClass().getInterfaces()[0];
            for (Method method : type.getDeclaredMethods()) {
                if (method.getReturnType() == HookPoint.class) {
                    assertThat(((HookPoint<?>) method.invoke(instance)).hasSubscribers()).isFalse();
                    hooks++;
                }
            }
        }
        assertThat(hooks).isEqualTo(30);
        assertThat(RecipeDirectory.none().all()).isEmpty();
        assertThat(RecipeDirectory.none().byKey("a:b")).isEmpty();
    }

    @Test
    void aContainerHasNoStationPartUnlessThePlatformSaysSo() {
        InventoryBridge container =
                (InventoryBridge)
                        java.lang.reflect.Proxy.newProxyInstance(
                                InventoryBridge.class.getClassLoader(),
                                new Class<?>[] {InventoryBridge.class},
                                (proxy, method, args) ->
                                        java.lang.reflect.InvocationHandler.invokeDefault(
                                                proxy, method, args));
        assertThat(container.anvil()).isEmpty();
        assertThat(container.merchant()).isEmpty();
        assertThat(container.enchanting()).isEmpty();
        assertThat(container.recipeKey()).isEmpty();
    }

    @Test
    void aResultNamesTheContainerThatHoldsItsSlot() {
        InventoryBridge station = fake(InventoryBridge.class);
        MenuResult result =
                new MenuResult(
                        fake(PlayerBridge.class),
                        new OpenView(Optional.empty(), "Crafting", null),
                        station,
                        MenuResult.Kind.CRAFTING,
                        0,
                        Optional.empty(),
                        false);
        assertThat(result.station()).isSameAs(station);
        assertThat(result.view().top()).isEmpty();
    }

    @Test
    void enchantOffersKeepThreePlacesAndAcceptNone() {
        List<EnchantOffers.Offer> given = new ArrayList<>(Arrays.asList(null, null, null));
        EnchantOffers offers =
                new EnchantOffers(
                        fake(PlayerBridge.class),
                        new OpenView(Optional.empty(), "Enchant", "minecraft:enchantment"),
                        BLOCK,
                        fake(LiveStack.class),
                        15,
                        given);
        offers.offers().set(1, new EnchantOffers.Offer("minecraft:sharpness", 2, 5));
        assertThat(offers.offers()).hasSize(3);
        assertThat(offers.offers().get(0)).isNull();
        assertThat(given.get(1)).isNull();
        assertThatThrownBy(() -> offers.offers().add(null))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() ->
                        new EnchantOffers(
                                fake(PlayerBridge.class),
                                new OpenView(Optional.empty(), "Enchant", null),
                                BLOCK,
                                fake(LiveStack.class),
                                0,
                                List.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void theEnchantmentsAndTheLevelCostAreACopyThatCanBeEdited() {
        Map<String, Integer> given = Map.of("minecraft:sharpness", 1);
        Enchanting enchant =
                new Enchanting(
                        fake(PlayerBridge.class),
                        new OpenView(Optional.empty(), "Enchant", null),
                        BLOCK,
                        fake(LiveStack.class),
                        0,
                        given,
                        7,
                        Optional.of("minecraft:sharpness"),
                        1);
        enchant.enchantments().put("minecraft:unbreaking", 3);
        enchant.levelCost(30);
        enchant.cancelled(true);
        assertThat(enchant.enchantments()).hasSize(2);
        assertThat(enchant.levelCost()).isEqualTo(30);
        assertThat(enchant.cancelled()).isTrue();
        assertThat(enchant.hintKey()).contains("minecraft:sharpness");
        assertThat(enchant.hintLevel()).isEqualTo(1);
    }

    @Test
    void furnaceValuesStayInTheRangeTheGameCanHold() {
        FurnaceBurn burn = new FurnaceBurn(BLOCK, fake(LiveStack.class), 200, false, true);
        burn.ticks(-5);
        assertThat(burn.ticks()).isZero();

        FurnaceStart start = new FurnaceStart(BLOCK, fake(LiveStack.class), cooking(), 0);
        assertThat(start.totalTicks()).isZero();
        start.totalTicks(0);
        assertThat(start.totalTicks()).isZero();
        start.totalTicks(-1);
        assertThat(start.totalTicks()).isEqualTo(1);

        FurnaceExtract extract = new FurnaceExtract(BLOCK, fake(PlayerBridge.class), STONE, 4, 2);
        extract.experience(-1);
        assertThat(extract.experience()).isZero();

        BrewFuel fuel = new BrewFuel(BLOCK, fake(LiveStack.class), 20, true);
        fuel.power(1000);
        assertThat(fuel.power()).isEqualTo(127);
        fuel.power(-1);
        assertThat(fuel.power()).isZero();

        FurnaceSmelt smelt = new FurnaceSmelt(BLOCK, fake(LiveStack.class), cooking(), STONE);
        smelt.result(ItemSnapshot.of("minecraft:glass", 2));
        assertThat(smelt.result().count()).isEqualTo(2);
    }

    @Test
    void aValueTheGameGaveIsNeverChangedBehindItsBack() {
        FurnaceBurn burn = new FurnaceBurn(BLOCK, fake(LiveStack.class), -1, false, true);
        burn.ticks(-1);
        assertThat(burn.ticks()).isEqualTo(-1);

        BrewFuel fuel = new BrewFuel(BLOCK, fake(LiveStack.class), 200, true);
        fuel.power(200);
        assertThat(fuel.power()).isEqualTo(200);

        FurnaceExtract extract = new FurnaceExtract(BLOCK, fake(PlayerBridge.class), STONE, 1, -3);
        extract.experience(-3);
        assertThat(extract.experience()).isEqualTo(-3);
    }

    @Test
    void theRangeOfSuggestionsStaysInsideTheLine() {
        Suggestions suggestions =
                new Suggestions(fake(PlayerBridge.class), "/give ", 6, 0, List.of());
        suggestions.range(1, 5);
        assertThat(suggestions.start()).isEqualTo(1);
        assertThat(suggestions.length()).isEqualTo(5);
        for (int[] bad : new int[][] {{-1, 0}, {0, -1}, {1, 6}, {7, 0}, {1, Integer.MAX_VALUE}}) {
            assertThatThrownBy(() -> suggestions.range(bad[0], bad[1]))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void aBrewHasThreeResults() {
        List<ItemSnapshot> results = List.of(STONE, STONE, STONE);
        Brew brew = new Brew(BLOCK, fake(InventoryBridge.class), 3, results);
        brew.results().set(2, ItemSnapshot.of("minecraft:potion", 1));
        assertThat(brew.results().get(2).typeKey()).isEqualTo("minecraft:potion");
        assertThat(results.get(2)).isEqualTo(STONE);
        assertThatThrownBy(() -> new Brew(BLOCK, fake(InventoryBridge.class), 0, List.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void lootAndSuggestionListsAreEditableCopies() {
        LootFill loot =
                new LootFill(
                        fake(WorldBridge.class),
                        "minecraft:chests/simple_dungeon",
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        new LocationRecord("minecraft:overworld", 0, 0, 0, 0, 0),
                        0f,
                        List.of(STONE),
                        false);
        loot.items().clear();
        assertThat(loot.items()).isEmpty();

        Suggestions suggestions =
                new Suggestions(
                        fake(PlayerBridge.class),
                        "/x ",
                        3,
                        0,
                        List.of(new Suggestions.Entry("a", null)));
        suggestions.entries().add(new Suggestions.Entry("b", "{\"text\":\"b\"}"));
        assertThat(suggestions.entries()).hasSize(2);
    }

    @Test
    void anUnchangedRadiusKeepsAModsLargerValueAndAChangedOneIsBounded() {
        WorldGameEvent event =
                new WorldGameEvent(
                        fake(WorldBridge.class),
                        "mod:boom",
                        new LocationRecord("minecraft:overworld", 0, 0, 0, 0, 0),
                        Optional.empty(),
                        128);
        event.radius(128);
        assertThat(event.radius()).isEqualTo(128);
        event.radius(100);
        assertThat(event.radius()).isEqualTo(64);
        event.radius(-3);
        assertThat(event.radius()).isZero();
    }

    @Test
    void aLookupCanOnlyBeAnsweredBeforeItIsMade() {
        ProfileLookup before = new ProfileLookup(Phase.BEFORE, "Steve", Optional.empty());
        before.answer(Optional.of(PROFILE));
        assertThat(before.answer()).contains(PROFILE);
        ProfileLookup after = new ProfileLookup(Phase.AFTER, "Steve", Optional.empty());
        after.answer(Optional.of(PROFILE));
        assertThat(after.answer()).isEmpty();
    }

    @Test
    void theWritableValuesCanBeSetAndCancelled() {
        WhitelistCheck check = new WhitelistCheck(PROFILE, true, false, false, null);
        check.allowed(true);
        check.messageJson("{}");
        assertThat(check.allowed()).isTrue();
        assertThat(check.messageJson()).isEqualTo("{}");

        UnknownCommand unknown = new UnknownCommand(fake(CommandSenderBridge.class), "nope", "{}");
        unknown.messageJson(null);
        assertThat(unknown.messageJson()).isNull();

        BorderSize size = new BorderSize(fake(WorldBridge.class), true, 10, 20, 1000);
        size.to(30);
        size.millis(5);
        size.cancelled(true);
        assertThat(size.from()).isEqualTo(10);
        assertThat(size.to()).isEqualTo(30);
        assertThat(size.millis()).isEqualTo(5);
        assertThat(size.cancelled()).isTrue();

        TimeSkip skip = new TimeSkip(fake(WorldBridge.class), TimeSkip.Cause.NIGHT_SKIP, 100);
        skip.amount(50);
        assertThat(skip.amount()).isEqualTo(50);
    }

    @Test
    void listsInRecordsAreCopies() {
        List<EntityBridge> raiders = new ArrayList<>(List.of(fake(EntityBridge.class)));
        RaidWave wave = new RaidWave(fake(RaidBridge.class), Optional.empty(), raiders);
        ChunkEntities entities = new ChunkEntities(fake(ChunkBridge.class), raiders);
        raiders.clear();
        assertThat(wave.raiders()).hasSize(1);
        assertThat(entities.entities()).hasSize(1);
    }

    @Test
    void aSmithingRecipeHasNoGroup() {
        RecipeInfo.Ingredient none = new RecipeInfo.Ingredient(List.of(), false);
        RecipeInfo recipe = new RecipeInfo.Smithing("a:b", STONE, none, none, none, true);
        assertThat(recipe.group()).isEmpty();
    }
}
