// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import com.destroystokyo.paper.event.block.AnvilDamagedEvent;
import dev.brms.eris.bridge.AnvilDamage;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.MerchantPurchase;
import dev.brms.eris.bridge.MerchantTrade;
import dev.brms.eris.bridge.OpenView;
import io.papermc.paper.event.player.PlayerPurchaseEvent;
import io.papermc.paper.event.player.PlayerTradeEvent;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.MerchantRecipe;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/** The purchase and anvil events of ADR-071 track I6 over a fake bridge. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class StationEventsTest {

    private final FakeBridge game = new FakeBridge();
    private PaperBinding binding;
    private int players;
    private final List<Event> seen = new ArrayList<>();
    private Consumer<Event> also = e -> {};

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

    @BeforeEach
    void forgetListeners() {
        HandlerList.unregisterAll(Bukkit.getPluginManager().getPlugin("Hello"));
        seen.clear();
        also = e -> {};
    }

    private void listen(Class<? extends Event> type) {
        Bukkit.getPluginManager()
                .registerEvent(
                        type,
                        new Listener() {},
                        EventPriority.NORMAL,
                        (listener, event) -> {
                            if (type.isInstance(event)) {
                                seen.add(event);
                                also.accept(event);
                            }
                        },
                        Bukkit.getPluginManager().getPlugin("Hello"));
    }

    private static MerchantTrade bread() {
        return new MerchantTrade(
                ItemSnapshot.of("minecraft:bread", 6),
                List.of(ItemSnapshot.of("minecraft:emerald", 3)),
                2,
                16,
                true,
                1,
                0.05F,
                0,
                0);
    }

    /** A purchase from a merchant that is no entity. */
    private MerchantPurchase purchase() {
        FakeBridge.FakePlayer player = game.connect("Buyer" + players++);
        FakeItems.FakeInventory top = new FakeItems.FakeInventory(game, 3, "minecraft:merchant");
        MerchantPurchase purchase =
                new MerchantPurchase(
                        player,
                        new OpenView(Optional.of(top), "Trade", "minecraft:merchant"),
                        bread(),
                        Optional.empty(),
                        false,
                        true);
        menus().menuTrade.fire(purchase);
        return purchase;
    }

    private FakeEventContracts.FakeMenuHooks menus() {
        return ((FakeItems.FakeInventoryHooks) game.inventoryHooks()).menus;
    }

    @Test
    void aMerchantThatIsNoVillagerRaisesThePurchaseEventOnly() {
        listen(PlayerPurchaseEvent.class);
        MerchantPurchase purchase = purchase();

        assertThat(seen).hasSize(1);
        assertThat(seen.get(0)).isExactlyInstanceOf(PlayerPurchaseEvent.class);
        PlayerPurchaseEvent event = (PlayerPurchaseEvent) seen.get(0);
        assertThat(event.getTrade().getResult().getType()).isEqualTo(Material.BREAD);
        assertThat(event.getTrade().getUses()).isEqualTo(2);
        assertThat(event.isRewardingExp()).isFalse();
        assertThat(event.willIncreaseTradeUses()).isTrue();
        // Untouched, the platform keeps the merchant's own offer.
        assertThat(purchase.trade()).isEqualTo(bread());
        assertThat(purchase.cancelled()).isFalse();
    }

    @Test
    void aTradeListenerIsNotCalledForAPurchase() {
        listen(PlayerTradeEvent.class);
        purchase();
        assertThat(seen).isEmpty();
    }

    @Test
    void theAnswerOfAPurchaseIsWrittenBack() {
        listen(PlayerPurchaseEvent.class);
        also =
                e -> {
                    PlayerPurchaseEvent event = (PlayerPurchaseEvent) e;
                    event.setCancelled(true);
                    event.setRewardExp(true);
                    event.setIncreaseTradeUses(false);
                    MerchantRecipe cheaper = new MerchantRecipe(event.getTrade().getResult(), 16);
                    ItemStack one = event.getTrade().getIngredients().get(0);
                    one.setAmount(1);
                    cheaper.addIngredient(one);
                    event.setTrade(cheaper);
                };
        MerchantPurchase purchase = purchase();

        assertThat(purchase.cancelled()).isTrue();
        assertThat(purchase.rewardExperience()).isTrue();
        assertThat(purchase.countUse()).isFalse();
        assertThat(purchase.trade().ingredients())
                .containsExactly(ItemSnapshot.of("minecraft:emerald", 1));
    }

    @Test
    void aRecipeChangedInPlaceIsWrittenBack() {
        listen(PlayerPurchaseEvent.class);
        also = e -> ((PlayerPurchaseEvent) e).getTrade().setSpecialPrice(-2);

        assertThat(purchase().trade().specialPrice()).isEqualTo(-2);
    }

    /** The recipe of the event is the merchant's offer, as on Paper (ADR-071 G5). */
    @Test
    void aRecipeChangedInPlaceIsAnEditOfTheOffer() {
        listen(PlayerPurchaseEvent.class);
        also =
                e -> {
                    ((PlayerPurchaseEvent) e).getTrade().setUses(5);
                    ((PlayerPurchaseEvent) e).setCancelled(true);
                };
        MerchantPurchase purchase = purchase();

        assertThat(purchase.editedOffer())
                .hasValueSatisfying(t -> assertThat(t.uses()).isEqualTo(5));
        assertThat(purchase.tradeReplaced()).isFalse();
    }

    @Test
    void anotherRecipeReplacesTheTradeEvenWithEqualValues() {
        listen(PlayerPurchaseEvent.class);
        also =
                e -> {
                    PlayerPurchaseEvent event = (PlayerPurchaseEvent) e;
                    MerchantRecipe was = event.getTrade();
                    MerchantRecipe same =
                            new MerchantRecipe(
                                    was.getResult(),
                                    was.getUses(),
                                    was.getMaxUses(),
                                    was.hasExperienceReward(),
                                    was.getVillagerExperience(),
                                    was.getPriceMultiplier(),
                                    was.getDemand(),
                                    was.getSpecialPrice());
                    same.setIngredients(was.getIngredients());
                    event.setTrade(same);
                };
        MerchantPurchase purchase = purchase();

        assertThat(purchase.tradeReplaced()).isTrue();
        assertThat(purchase.editedOffer()).isEmpty();
    }

    /** As {@code event.setTrade(villager.getRecipe(i))}: the offer itself on Paper. */
    @Test
    void theMerchantsOwnRecipeReadAnewReplacesNothing() {
        listen(PlayerPurchaseEvent.class);
        also =
                e ->
                        ((PlayerPurchaseEvent) e)
                                .setTrade(Traders.recipe((ErisServer) Bukkit.getServer(), bread()));
        MerchantPurchase purchase = purchase();

        assertThat(purchase.tradeReplaced()).isFalse();
        assertThat(purchase.editedOffer()).isEmpty();
    }

    @Test
    void anUntouchedPurchaseNeitherEditsNorReplaces() {
        listen(PlayerPurchaseEvent.class);
        MerchantPurchase purchase = purchase();

        assertThat(purchase.tradeReplaced()).isFalse();
        assertThat(purchase.editedOffer()).isEmpty();
    }

    @Test
    void theAnvilEventCarriesAndChangesTheState() {
        listen(AnvilDamagedEvent.class);
        also =
                e -> {
                    AnvilDamagedEvent event = (AnvilDamagedEvent) e;
                    assertThat(event.getDamageState())
                            .isEqualTo(AnvilDamagedEvent.DamageState.CHIPPED);
                    event.setBreaking(true);
                };
        FakeBridge.FakePlayer player = game.connect("Smith");
        FakeItems.FakeInventory top = new FakeItems.FakeInventory(game, 3, "minecraft:anvil");
        top.anvil = new FakeEventContracts.FakeAnvilState();
        AnvilDamage damage =
                new AnvilDamage(
                        player,
                        new OpenView(Optional.of(top), "Anvil", "minecraft:anvil"),
                        AnvilDamage.State.CHIPPED);
        menus().menuAnvilDamage.fire(damage);

        assertThat(seen).hasSize(1);
        assertThat(damage.state()).isEqualTo(AnvilDamage.State.BROKEN);
        assertThat(damage.cancelled()).isFalse();
    }
}
