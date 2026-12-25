// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.brms.eris.bridge.InventoryBridge;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.LiveStack;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * The fake stack objects behave as the game's (ADR-049). The binding tests rest on this: with slot
 * values instead of objects they could not fail.
 */
class FakeStacksTest {

    private static final ItemSnapshot DIAMONDS = ItemSnapshot.of("minecraft:diamond", 5);
    private static final ItemSnapshot STICKS = ItemSnapshot.of("minecraft:stick", 16);
    private static final ItemSnapshot STONE = ItemSnapshot.of("minecraft:stone", 1);

    private final FakeBridge game = new FakeBridge();
    private FakeItems.FakeInventory inventory;

    @BeforeEach
    void fill() {
        inventory = (FakeItems.FakeInventory) new FakeItems(game).createContainer(9);
        inventory.set(0, DIAMONDS);
        inventory.set(1, STICKS);
    }

    @Test
    void anEmptySlotHasNoStackObject() {
        assertThat(inventory.live(2)).isNull();
        assertThat(inventory.peekLive(2)).isNull();
    }

    @Test
    void aHeldStackSurvivesClearAndAReplacedSlot() {
        LiveStack held = inventory.live(0);
        inventory.clear();
        assertThat(held.get()).isEqualTo(DIAMONDS);
        inventory.set(0, STICKS);
        held.setCount(2);
        assertThat(held.count()).isEqualTo(2);
        assertThat(inventory.get(0)).isEqualTo(STICKS);
    }

    @Test
    void viewsOfOneObjectAreEqualAndShareWrites() {
        LiveStack one = inventory.live(0);
        LiveStack two = inventory.peekLive(0);
        assertThat(one).isNotSameAs(two).isEqualTo(two).hasSameHashCodeAs(two);
        one.setCount(3);
        assertThat(two.count()).isEqualTo(3);
        assertThat(inventory.get(0).count()).isEqualTo(3);
        // Equal content is not the same object.
        inventory.set(2, DIAMONDS.withCount(3));
        assertThat(inventory.live(2)).isNotEqualTo(one);
    }

    @Test
    void aMovedObjectIsFollowed() {
        LiveStack held = inventory.live(0);
        FakeStack object = inventory.slots().object(0);
        inventory.slots().put(4, object);
        inventory.slots().put(0, null);
        held.setCount(1);
        assertThat(inventory.get(4)).isEqualTo(DIAMONDS.withCount(1));
        assertThat(inventory.live(4)).isEqualTo(held);
    }

    @Test
    void anEmptiedStackKeepsItsItemAndComesBack() {
        LiveStack held = inventory.live(0);
        held.setCount(0);
        assertThat(held.typeKey()).isEqualTo(ItemSnapshot.EMPTY_KEY);
        assertThat(held.count()).isZero();
        assertThat(held.get().isEmpty()).isTrue();
        assertThat(inventory.live(0)).isNull();
        held.setCount(5);
        assertThat(inventory.get(0)).isEqualTo(DIAMONDS);
        held.set(FakeStack.empty());
        held.setCount(-1);
        held.setCount(5);
        assertThat(inventory.get(0)).isEqualTo(DIAMONDS);
    }

    @Test
    void sameTypeWritesStayOnTheObject() {
        FakeStack object = inventory.slots().object(0);
        ItemSnapshot named = DIAMONDS.withComponent("minecraft:custom_name", "\'a\'");
        inventory.live(0).set(named);
        assertThat(inventory.slots().object(0)).isSameAs(object);
        assertThat(inventory.get(0)).isEqualTo(named);
    }

    @Test
    void anotherTypeIsANewObjectThatOnlyThisViewFollows() {
        LiveStack changed = inventory.live(0);
        LiveStack other = inventory.live(0);
        changed.set(STONE);
        assertThat(inventory.get(0)).isEqualTo(STONE);
        assertThat(changed).isNotEqualTo(other).isEqualTo(inventory.live(0));
        assertThat(other.get()).isEqualTo(DIAMONDS);
    }

    @Test
    void anotherTypeDoesNotOverwriteAReplacedSlot() {
        LiveStack held = inventory.live(0);
        inventory.set(0, STICKS);
        held.set(STONE);
        assertThat(held.get()).isEqualTo(STONE);
        assertThat(inventory.get(0)).isEqualTo(STICKS);
    }

    @Test
    void aDetachedStackReachesNoSlot() {
        LiveStack held = inventory.live(0);
        held.detach();
        held.detach();
        held.setCount(1);
        held.set(STONE);
        assertThat(held.get()).isEqualTo(STONE);
        assertThat(inventory.get(0)).isEqualTo(DIAMONDS);
    }

    @Test
    void theContainerIsToldOfWritesToAStackItHolds() {
        FakeSlots slots = inventory.slots();
        LiveStack held = inventory.live(0);
        slots.record();
        held.setCount(3);
        assertThat(slots.calls()).containsExactly("setItem 0 3 held 3", "setChanged");
        held.setCount(0);
        assertThat(slots.calls())
                .containsExactly("setItem 0 empty held 3", "setItem 0 0 held 0", "setChanged");
        held.set(DIAMONDS);
        assertThat(slots.calls()).containsExactly("setItem 0 5 held 5", "setChanged");
        slots.put(4, slots.object(0));
        slots.put(0, null);
        held.setCount(2);
        assertThat(slots.calls()).isEmpty();
    }

    @Test
    void theContainerClampsAndNoStackPassesTheSaveLimit() {
        inventory.slots().maximum(64);
        LiveStack one = inventory.live(0);
        LiveStack two = inventory.live(0);
        one.setCount(127);
        assertThat(two.count()).isEqualTo(64);
        one.set(DIAMONDS.withCount(127));
        assertThat(two.count()).isEqualTo(64);
        inventory.slots().maximum(Integer.MAX_VALUE);
        one.setCount(127);
        assertThat(two.count()).isEqualTo(99);
        one.detach();
        one.setCount(127);
        assertThat(one.count()).isEqualTo(127);
    }

    @Test
    void readsWorkOffTheMainThreadAndWritesThrowUntilDetached() {
        InventoryBridge container = inventory;
        LiveStack held = container.live(0);
        CompletableFuture.runAsync(
                        () -> {
                            assertThat(held.typeKey()).isEqualTo("minecraft:diamond");
                            assertThat(held.count()).isEqualTo(5);
                            assertThatThrownBy(() -> held.setCount(1))
                                    .hasMessage("Asynchronous item write!");
                            assertThatThrownBy(() -> held.set(STONE))
                                    .hasMessage("Asynchronous item write!");
                            assertThatThrownBy(held::detach)
                                    .isInstanceOf(IllegalStateException.class);
                        })
                .join();
        held.detach();
        CompletableFuture.runAsync(() -> held.setCount(1)).join();
        assertThat(held.count()).isEqualTo(1);
        assertThat(container.get(0)).isEqualTo(DIAMONDS);
    }
}
