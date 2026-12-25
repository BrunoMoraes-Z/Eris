// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import net.minecraft.util.AbortableIterationConsumer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.entity.EntitySectionStorage;
import net.minecraft.world.level.entity.Visibility;
import net.minecraft.world.phys.AABB;
import org.bukkit.util.BoundingBox;
import org.junit.jupiter.api.Test;

/** The box of {@code World#getNearbyEntities} against the game's own section search. */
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
        assertThatThrownBy(() -> search(new AABB(33_554_000, 0, 0, 33_554_414, 1, 1)))
                .isInstanceOf(IllegalArgumentException.class);

        for (BoundingBox box :
                new BoundingBox[] {
                    new BoundingBox(33_000_000, 0, 0, 33_554_414, 1, 1),
                    new BoundingBox(33_000_000, 0, 0, far, 1, 1),
                    new BoundingBox(far - 1, 0, 0, far, 1, 1),
                    new BoundingBox(-far, 0, 0, -far + 1, 1, 1),
                    new BoundingBox(-far, -far, -far, far, far, far),
                    new BoundingBox(-1e300, 0, 0, 1e300, 1, 1)
                }) {
            assertThatCode(() -> search(CraftWorld.searchArea(box)))
                    .as(box.toString())
                    .doesNotThrowAnyException();
        }
    }

    @Test
    void aBoxInsideTheBoundsIsNotChanged() {
        assertThat(CraftWorld.searchArea(new BoundingBox(-3e7, -64, -3e7, 3e7, 320, 3e7)))
                .isEqualTo(new AABB(-3e7, -64, -3e7, 3e7, 320, 3e7));
    }
}
