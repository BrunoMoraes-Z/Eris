// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import org.junit.jupiter.api.Test;

/** The payloads and defaults of ADR-067. */
class PickupCommandLoginPayloadsTest {

    private static final BlockRef BLOCK =
            new BlockRef("minecraft:overworld", new BlockCoord(0, 64, 0));

    /** Runs default methods for real; everything else answers null. */
    private static <T> T defaults(Class<T> type) {
        InvocationHandler handler =
                (proxy, method, args) ->
                        method.isDefault()
                                ? InvocationHandler.invokeDefault(proxy, method, args)
                                : null;
        return type.cast(
                Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, handler));
    }

    private static ItemPickup pickup(int count, int fits) {
        return new ItemPickup(null, null, ItemSnapshot.of("minecraft:stone", count), fits, false);
    }

    @Test
    void theNewHooksNeverFireByDefault() {
        assertThat(defaults(BlockHooks.class).destroy()).isSameAs(HookPoint.none());
        assertThat(defaults(BlockHooks.class).damage()).isSameAs(HookPoint.none());
        assertThat(defaults(InventoryHooks.class).arrowPickup()).isSameAs(HookPoint.none());
        assertThat(defaults(CommandBridge.class).serverCommand()).isSameAs(HookPoint.none());
        assertThat(defaults(PlayerHooks.class).spawnLocation()).isSameAs(HookPoint.none());
    }

    @Test
    void thePlayerMethodsThrowByDefaultAndDeclareTheirThread() throws Exception {
        PlayerBridge player = defaults(PlayerBridge.class);
        assertThatThrownBy(player::latency).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(player::respawn).isInstanceOf(UnsupportedOperationException.class);
        Method latency = PlayerBridge.class.getMethod("latency");
        Method respawn = PlayerBridge.class.getMethod("respawn");
        assertThat(latency.isAnnotationPresent(AnyThread.class)).isTrue();
        assertThat(respawn.isAnnotationPresent(MainThread.class)).isTrue();
    }

    @Test
    void anOldPickupFitsWhollyAndANewOneCountsWhatStays() {
        ItemPickup old = new ItemPickup(null, null, ItemSnapshot.of("minecraft:stone", 5));
        assertThat(old.fits()).isEqualTo(5);
        assertThat(old.remaining()).isZero();
        assertThat(pickup(5, 2).remaining()).isEqualTo(3);
        assertThatThrownBy(() -> pickup(5, 6)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> pickup(5, -1)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void cancellingAPickupStopsTheFlightUnlessItIsAskedForAfterwards() {
        ItemPickup pickup = pickup(1, 1);
        assertThat(pickup.flyAtPlayer()).isTrue();
        pickup.cancelled(true);
        assertThat(pickup.flyAtPlayer()).isFalse();
        pickup.flyAtPlayer(true);
        assertThat(pickup.cancelled()).isTrue();
        assertThat(pickup.flyAtPlayer()).isTrue();
    }

    @Test
    void theExperienceOfADestroyedBlockIsReadOnceAndOnlyAnEditCounts() {
        int[] reads = {0};
        BlockDestroy destroy = new BlockDestroy(BLOCK, "a", "b", true, () -> ++reads[0]);
        assertThat(destroy.exp()).isEqualTo(1);
        assertThat(destroy.exp()).isEqualTo(1);
        assertThat(destroy.expEdited()).isFalse();
        destroy.exp(7);
        assertThat(destroy.exp()).isEqualTo(7);
        assertThat(destroy.expEdited()).isTrue();

        BlockDestroy unread = new BlockDestroy(BLOCK, "a", "b", true, () -> ++reads[0]);
        unread.exp(3);
        assertThat(unread.exp()).isEqualTo(3);
        assertThat(reads[0]).isEqualTo(1);
    }

    @Test
    void aDestroyedBlockStartsWithTheGamesOwnEffect() {
        BlockDestroy destroy = new BlockDestroy(BLOCK, "a", "b", false, () -> 0);
        assertThat(destroy.effectState()).isEqualTo("a");
        assertThat(destroy.playEffect()).isTrue();
        assertThat(destroy.dropItems()).isFalse();
        assertThat(destroy.cancelled()).isFalse();
    }
}
