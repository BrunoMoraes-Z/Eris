// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/** The payloads and default hook points of the portal and growth contracts (ADR-064). */
class PortalGrowthPayloadsTest {

    private static final BlockCoord ROOT = new BlockCoord(1, 64, 1);

    private static <T> T fake(Class<T> type) {
        return type.cast(
                java.lang.reflect.Proxy.newProxyInstance(
                        type.getClassLoader(),
                        new Class<?>[] {type},
                        (proxy, method, args) -> null));
    }

    private static PortalTravel travel(TeleportReason reason) {
        LocationRecord from = new LocationRecord("minecraft:overworld", 8, 64, 8, 0, 0);
        LocationRecord to = new LocationRecord("minecraft:the_nether", 1, 64, 1, 0, 0);
        return new PortalTravel(fake(EntityBridge.class), from, to, reason, 16, 16);
    }

    @Test
    void aTravelMayBuildAPortalUnlessToldOtherwise() {
        PortalTravel travel = travel(TeleportReason.NETHER_PORTAL);
        assertThat(travel.canCreatePortal()).isTrue();
        assertThat(travel.cancelled()).isFalse();
        travel.searchRadius(-1);
        travel.creationRadius(-1);
        assertThat(travel.searchRadius()).isZero();
        assertThat(travel.creationRadius()).isZero();
        assertThatThrownBy(() -> travel.to(null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    void onlyNetherAndEndPortalsHaveRadii() {
        for (TeleportReason other : List.of(TeleportReason.END_GATEWAY, TeleportReason.UNKNOWN)) {
            assertThatThrownBy(() -> travel(other)).isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void aModPortalHasNoCauseNoRadiiAndBuildsNothing() {
        LocationRecord from = new LocationRecord("minecraft:overworld", 8, 64, 8, 0, 0);
        LocationRecord to = new LocationRecord("somemod:forest", 8, 70, 8, 90, 0);
        PortalTravel travel = PortalTravel.throughModPortal(fake(EntityBridge.class), from, to);
        assertThat(travel.reason()).isEqualTo(TeleportReason.UNKNOWN);
        assertThat(travel.to()).isEqualTo(to);
        assertThat(travel.searchRadius()).isZero();
        assertThat(travel.creationRadius()).isZero();
        assertThat(travel.canCreatePortal()).isFalse();
        travel.to(from);
        travel.cancelled(true);
        assertThat(travel.to()).isEqualTo(from);
        assertThat(travel.cancelled()).isTrue();
    }

    @Test
    void changesAreEditedByIndexAndReadLazily() {
        AtomicInteger reads = new AtomicInteger();
        BlockChanges changes =
                new BlockChanges(
                        List.of(ROOT, new BlockCoord(1, 65, 1)),
                        i -> "minecraft:log" + reads.incrementAndGet());
        assertThat(changes.position(0)).isEqualTo(ROOT);
        assertThat(reads).hasValue(0);
        assertThat(changes.state(0)).isEqualTo("minecraft:log1");
        assertThat(changes.state(0)).isEqualTo("minecraft:log1");
        assertThat(changes.edited()).isFalse();

        changes.remove(0);
        changes.replace(1, "minecraft:stone");
        assertThat(changes.size()).isEqualTo(2);
        assertThat(changes.isRemoved(0)).isTrue();
        assertThat(changes.isRemoved(1)).isFalse();
        assertThat(changes.state(1)).isEqualTo("minecraft:stone");
        assertThat(changes.replacement(0)).isNull();
        assertThat(changes.edited()).isTrue();
        assertThat(reads).hasValue(1);
        assertThatThrownBy(() -> changes.remove(2)).isInstanceOf(IndexOutOfBoundsException.class);
    }

    @Test
    void aRefusedTreeMakesTheFertilizeStartCancelled() {
        BlockChanges blocks = new BlockChanges(List.of(ROOT), i -> "minecraft:oak_log");
        BlockFertilize fertilize =
                new BlockFertilize("minecraft:overworld", ROOT, Optional.empty(), blocks, true);
        assertThat(fertilize.cancelled()).isTrue();
        fertilize.cancelled(false);
        assertThat(fertilize.cancelled()).isFalse();
    }

    @Test
    void aGrowthIsEditableAndAFadeIsNot() {
        BlockGrow grow = new BlockGrow("minecraft:overworld", ROOT, () -> "minecraft:wheat[age=1]");
        assertThat(grow.edited()).isFalse();
        grow.newState("minecraft:wheat[age=7]");
        assertThat(grow.edited()).isTrue();
        assertThat(grow.newState()).isEqualTo("minecraft:wheat[age=7]");
        BlockFade fade = new BlockFade("minecraft:overworld", ROOT, () -> "minecraft:water");
        assertThat(fade.newState()).isEqualTo("minecraft:water");
    }

    @Test
    void theDefaultsNeverFire() {
        PortalHooks portals = PortalHooks.none();
        GrowthHooks growth = GrowthHooks.none();
        assertThat(
                        List.of(
                                portals.travel(),
                                portals.create(),
                                growth.grow(),
                                growth.fade(),
                                growth.leavesDecay(),
                                growth.structure(),
                                growth.fertilize()))
                .noneMatch(HookPoint::hasSubscribers);
    }
}
