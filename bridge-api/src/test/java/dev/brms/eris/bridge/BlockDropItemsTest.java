// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

class BlockDropItemsTest {

    private static ItemSnapshot stack(String key, int n) {
        return new ItemSnapshot(key, n, Map.of(), Set.of(), null);
    }

    private static BlockDropItems payload(List<ItemSnapshot> items, boolean vetoed) {
        return new BlockDropItems(
                null, "minecraft:overworld", 1, 2, 3, "minecraft:stone", items, vetoed);
    }

    @Test
    void untouchedPayloadIsNotEditedAndAllocatesNoEditState() {
        ItemSnapshot a = stack("minecraft:cobblestone", 1);
        BlockDropItems p = payload(List.of(a), false);
        assertFalse(p.edited());
        assertSame(a, p.current(0));
        assertNull(p.replacement(0));
        assertEquals(0L, p.removedMask());
        assertTrue(p.addedItems().isEmpty());
    }

    @Test
    void removeReplaceAndAddAreIndexed() {
        ItemSnapshot a = stack("minecraft:cobblestone", 1);
        ItemSnapshot b = stack("minecraft:flint", 1);
        BlockDropItems p = payload(List.of(a, b), false);
        p.remove(0);
        ItemSnapshot gold = stack("minecraft:gold_ingot", 2);
        p.replace(1, gold);
        ItemSnapshot extra = stack("minecraft:stick", 3);
        p.add(extra);
        assertTrue(p.edited());
        assertTrue(p.isRemoved(0));
        assertFalse(p.isRemoved(1));
        assertEquals(1L, p.removedMask());
        assertSame(a, p.original(0));
        assertSame(gold, p.current(1));
        assertSame(gold, p.replacement(1));
        assertEquals(List.of(extra), p.addedItems());
    }

    @Test
    void cancelEditsOnlyWhenNotVetoed() {
        BlockDropItems p = payload(List.of(), false);
        p.cancelled(true);
        assertTrue(p.edited());
        BlockDropItems v = payload(List.of(), true);
        assertTrue(v.cancelled());
        assertTrue(v.vetoed());
        assertFalse(v.edited());
    }

    @Test
    void indexAndSizeAreChecked() {
        BlockDropItems p = payload(List.of(stack("minecraft:dirt", 1)), false);
        assertThrows(IndexOutOfBoundsException.class, () -> p.remove(1));
        assertThrows(
                IndexOutOfBoundsException.class, () -> p.replace(-1, stack("minecraft:dirt", 1)));
        List<ItemSnapshot> big = java.util.Collections.nCopies(65, stack("minecraft:dirt", 1));
        assertThrows(IllegalArgumentException.class, () -> payload(big, false));
    }

    @Test
    void interactResultIsTriStateAndBooleanViewsStayCompatible() {
        PlayerInteract i =
                new PlayerInteract(
                        null,
                        PlayerInteract.Kind.RIGHT_CLICK_AIR,
                        "w",
                        Optional.empty(),
                        Optional.empty(),
                        false,
                        null);
        assertEquals(Tri.UNDEFINED, i.useBlockResult());
        assertTrue(i.useBlock());
        assertTrue(i.useItem());
        i.useBlockResult(Tri.TRUE);
        assertEquals(Tri.TRUE, i.useBlockResult());
        assertTrue(i.useBlock());
        i.useItem(false);
        assertEquals(Tri.FALSE, i.useItemResult());
        assertFalse(i.useItem());
    }

    @Test
    void noHookPointNeverFires() {
        HookPoint<BlockDropItems> none = HookPoint.none();
        assertFalse(none.hasSubscribers());
        assertFalse(none.wantsCancelled());
        none.subscribe(e -> {}, () -> true).close();
        assertFalse(none.hasSubscribers());
    }
}
