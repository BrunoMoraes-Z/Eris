// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** The payloads of ADR-044: item spawn, merge and despawn, and the drops of a death. */
class ItemPayloadsTest {

    private static final ItemSnapshot DIRT = ItemSnapshot.of("minecraft:dirt", 3);
    private static final ItemSnapshot GOLD = ItemSnapshot.of("minecraft:gold_ingot", 1);

    @Test
    void anUntouchedListReadsNoStackAndIsNotEdited() {
        List<Integer> read = new ArrayList<>();
        DeathDrops drops =
                new DeathDrops(
                        3,
                        index -> {
                            read.add(index);
                            return DIRT;
                        });
        assertThat(drops.size()).isEqualTo(3);
        assertThat(drops.edited()).isFalse();
        assertThat(drops.isRemoved(2)).isFalse();
        assertThat(drops.replacement(2)).isNull();
        assertThat(drops.addedItems()).isEmpty();
        assertThat(read).isEmpty();

        assertThat(drops.original(1)).isSameAs(DIRT);
        assertThat(drops.original(1)).isSameAs(DIRT);
        assertThat(read).containsExactly(1);
        assertThat(drops.edited()).isFalse();
    }

    @Test
    void editsAreIndexedAndTheOriginalStays() {
        DeathDrops drops = new DeathDrops(2, index -> DIRT);
        drops.remove(0);
        drops.replace(1, GOLD);
        drops.add(GOLD);
        assertThat(drops.edited()).isTrue();
        assertThat(drops.isRemoved(0)).isTrue();
        assertThat(drops.isRemoved(1)).isFalse();
        assertThat(drops.original(1)).isSameAs(DIRT);
        assertThat(drops.replacement(1)).isSameAs(GOLD);
        assertThat(drops.addedItems()).containsExactly(GOLD);
    }

    @Test
    void thereIsNoLimitOfSixtyFourDrops() {
        DeathDrops drops = new DeathDrops(200, index -> ItemSnapshot.of("minecraft:dirt", index));
        drops.remove(199);
        assertThat(drops.isRemoved(199)).isTrue();
        assertThat(drops.isRemoved(199 - 64)).isFalse();
        assertThat(drops.original(150).count()).isEqualTo(150);
    }

    @Test
    void aDeathWithoutStackObjectsAnswersNullForEveryDrop() {
        DeathDrops drops = new DeathDrops(2, index -> DIRT);
        assertThat(drops.live(1)).isNull();
        assertThatThrownBy(() -> drops.live(2)).isInstanceOf(IndexOutOfBoundsException.class);
    }

    @Test
    void theStackObjectIsAskedForOnceAndReadsNoStack() {
        List<Integer> read = new ArrayList<>();
        List<Integer> asked = new ArrayList<>();
        DeathDrops drops =
                new DeathDrops(
                        2,
                        index -> {
                            read.add(index);
                            return DIRT;
                        },
                        index -> {
                            asked.add(index);
                            return stubStack();
                        });
        LiveStack first = drops.live(1);
        assertThat(drops.live(1)).isSameAs(first);
        assertThat(drops.live(0)).isNotSameAs(first);
        assertThat(asked).containsExactly(1, 0);
        assertThat(read).isEmpty();
        assertThat(drops.edited()).isFalse();
        assertThatThrownBy(() -> drops.live(-1)).isInstanceOf(IndexOutOfBoundsException.class);
    }

    private static LiveStack stubStack() {
        return new LiveStack() {
            @Override
            public String typeKey() {
                return DIRT.typeKey();
            }

            @Override
            public int count() {
                return DIRT.count();
            }

            @Override
            public ItemSnapshot get() {
                return DIRT;
            }

            @Override
            public void setCount(int count) {}

            @Override
            public void set(ItemSnapshot stack) {}

            @Override
            public void detach() {}
        };
    }

    @Test
    void anIndexOutsideTheListIsRefused() {
        DeathDrops drops = new DeathDrops(1, index -> DIRT);
        assertThatThrownBy(() -> drops.remove(1)).isInstanceOf(IndexOutOfBoundsException.class);
        assertThatThrownBy(() -> drops.original(-1)).isInstanceOf(IndexOutOfBoundsException.class);
        assertThatThrownBy(() -> DeathDrops.none().original(0))
                .isInstanceOf(IndexOutOfBoundsException.class);
        assertThat(drops.edited()).isFalse();
    }

    @Test
    void aDeathWithoutDropsHasItsOwnEmptyList() {
        EntityDeath death = new EntityDeath(null, "minecraft:fall", Optional.empty());
        assertThat(death.drops().size()).isZero();
        death.drops().add(DIRT);
        assertThat(new EntityDeath(null, "minecraft:fall", Optional.empty()).drops().edited())
                .isFalse();
    }

    @Test
    void aSpawnSaysWhetherItIsAnItem() {
        assertThat(new EntitySpawn(null, false).item()).isFalse();
        assertThat(new EntitySpawn(null, false, true).item()).isFalse();
        EntitySpawn item = new EntitySpawn(null, false, true, true);
        assertThat(item.item()).isTrue();
        assertThat(item.vetoed()).isTrue();
        assertThat(item.cancelled()).isTrue();
    }

    @Test
    void mergeAndDespawnStartUncancelled() {
        ItemMerge merge = new ItemMerge(null, null);
        assertThat(merge.cancelled()).isFalse();
        merge.cancelled(true);
        assertThat(merge.cancelled()).isTrue();
        ItemDespawn despawn = new ItemDespawn(null);
        assertThat(despawn.cancelled()).isFalse();
        despawn.cancelled(true);
        assertThat(despawn.cancelled()).isTrue();
    }

    @Test
    void aPlayerDeathStartsWithTheAnswerOfTheGame() {
        for (boolean rule : new boolean[] {false, true}) {
            PlayerDeath death =
                    new PlayerDeath(
                            null, "minecraft:fall", Optional.empty(), DeathDrops.none(), rule);
            assertThat(death.gameKeepsInventory()).isEqualTo(rule);
            assertThat(death.keepInventory()).isEqualTo(rule);
            assertThat(death.itemsToKeep()).isEmpty();
            assertThat(death.cancelled()).isFalse();

            death.keepInventory(!rule);
            assertThat(death.keepInventory()).isEqualTo(!rule);
            assertThat(death.gameKeepsInventory()).isEqualTo(rule);
        }
    }

    @Test
    void theItemsToKeepAreCopied() {
        PlayerDeath death =
                new PlayerDeath(null, "minecraft:fall", Optional.empty(), DeathDrops.none(), false);
        List<ItemSnapshot> asked = new ArrayList<>(List.of(DIRT));
        death.itemsToKeep(asked);
        asked.clear();
        assertThat(death.itemsToKeep()).containsExactly(DIRT);
    }
}
