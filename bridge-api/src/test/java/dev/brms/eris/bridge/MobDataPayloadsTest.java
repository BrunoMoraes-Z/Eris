// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** The payload changes of ADR-071 "Mob data". */
class MobDataPayloadsTest {

    private static <T> T fake(Class<T> type) {
        return type.cast(
                java.lang.reflect.Proxy.newProxyInstance(
                        type.getClassLoader(),
                        new Class<?>[] {type},
                        (proxy, method, args) -> null));
    }

    private static MerchantTrade trade(int uses) {
        return new MerchantTrade(
                ItemSnapshot.of("minecraft:bread", 6),
                List.of(ItemSnapshot.of("minecraft:emerald", 1)),
                uses,
                16,
                true,
                1,
                0.05f,
                0,
                0);
    }

    private static MerchantPurchase purchase() {
        return new MerchantPurchase(
                fake(PlayerBridge.class),
                new OpenView(Optional.empty(), "Trades", "minecraft:merchant"),
                trade(0),
                Optional.empty(),
                true,
                true);
    }

    @Test
    void anUntouchedTradeIsNeitherReplacedNorEdited() {
        MerchantPurchase purchase = purchase();
        assertThat(purchase.trade()).isEqualTo(trade(0));
        assertThat(purchase.tradeReplaced()).isFalse();
        assertThat(purchase.editedOffer()).isEmpty();
    }

    @Test
    void aReplacementWithTheSameValuesIsStillAReplacement() {
        MerchantPurchase purchase = purchase();
        purchase.trade(purchase.trade());
        assertThat(purchase.tradeReplaced()).isTrue();
        assertThat(purchase.editedOffer()).isEmpty();
    }

    @Test
    void anEditedOfferIsWhatThePurchaseMakesUnlessItIsReplaced() {
        MerchantPurchase edited = purchase();
        edited.editOffer(trade(3));
        assertThat(edited.trade()).isEqualTo(trade(3));
        assertThat(edited.tradeReplaced()).isFalse();
        assertThat(edited.editedOffer()).contains(trade(3));

        for (boolean editFirst : new boolean[] {true, false}) {
            MerchantPurchase both = purchase();
            if (editFirst) {
                both.editOffer(trade(3));
                both.trade(trade(5));
            } else {
                both.trade(trade(5));
                both.editOffer(trade(3));
            }
            assertThat(both.trade()).isEqualTo(trade(5));
            assertThat(both.tradeReplaced()).isTrue();
            assertThat(both.editedOffer()).contains(trade(3));
        }
        assertThatThrownBy(() -> purchase().editOffer(null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void aCloseWithoutAReasonIsUnknown() {
        PlayerBridge player = fake(PlayerBridge.class);
        assertThat(new InventoryClose(player, Optional.empty()).reason())
                .isEqualTo(InventoryClose.Reason.UNKNOWN);
        assertThatThrownBy(() -> new InventoryClose(player, Optional.empty(), null))
                .isInstanceOf(NullPointerException.class);
        // The names of Bukkit's InventoryCloseEvent.Reason, which the binding maps by name.
        assertThat(Arrays.stream(InventoryClose.Reason.values()).map(Enum::name))
                .containsExactlyInAnyOrder(
                        "UNKNOWN",
                        "TELEPORT",
                        "CANT_USE",
                        "UNLOADED",
                        "OPEN_NEW",
                        "PLAYER",
                        "DISCONNECT",
                        "DEATH",
                        "PLUGIN");
    }
}
