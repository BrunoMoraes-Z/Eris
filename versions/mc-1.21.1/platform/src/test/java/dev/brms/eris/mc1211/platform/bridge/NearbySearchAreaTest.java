// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.brms.eris.bridge.Vec3d;
import net.minecraft.util.AbortableIterationConsumer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.entity.EntitySectionStorage;
import net.minecraft.world.level.entity.Visibility;
import net.minecraft.world.phys.AABB;
import org.junit.jupiter.api.Test;

/** The box of {@code WorldBridge#entitiesIntersecting} against the game's own section search. */
class NearbySearchAreaTest {

    private final EntitySectionStorage<Entity> sections =
            new EntitySectionStorage<>(Entity.class, chunk -> Visibility.TRACKED);

    private void search(AABB area) {
        sections.forEachAccessibleNonEmptySection(
                area, section -> AbortableIterationConsumer.Continuation.CONTINUE);
    }

    @Test
    void aBoxPastTheLastSectionIsSearchedInsteadOfThrowing() {
        double far = Integer.MAX_VALUE;
        double max = Double.MAX_VALUE;
        assertThatThrownBy(() -> search(new AABB(33_554_000, 0, 0, 33_554_414, 1, 1)))
                .isInstanceOf(IllegalArgumentException.class);

        for (AABB box :
                new AABB[] {
                    new AABB(33_000_000, 0, 0, 33_554_414, 1, 1),
                    new AABB(33_000_000, 0, 0, far, 1, 1),
                    new AABB(far - 1, 0, 0, far, 1, 1),
                    new AABB(-far, 0, 0, -far + 1, 1, 1),
                    new AABB(-far, -far, -far, far, far, far),
                    new AABB(-max, -max, -max, max, max, max)
                }) {
            assertThatCode(() ->
                            search(
                                    McWorld.searchArea(
                                            new Vec3d(box.minX, box.minY, box.minZ),
                                            new Vec3d(box.maxX, box.maxY, box.maxZ))))
                    .as(box.toString())
                    .doesNotThrowAnyException();
        }
    }

    @Test
    void aBoxInsideTheBoundsIsNotChanged() {
        assertThat(McWorld.searchArea(new Vec3d(-3e7, -64, -3e7), new Vec3d(3e7, 320, 3e7)))
                .isEqualTo(new AABB(-3e7, -64, -3e7, 3e7, 320, 3e7));
    }
}
