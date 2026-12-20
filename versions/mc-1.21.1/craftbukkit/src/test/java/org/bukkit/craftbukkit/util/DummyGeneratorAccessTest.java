// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.util;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.WorldGenLevel;
import org.junit.jupiter.api.Test;

/**
 * The answers of Paper 1.21.1 build 133's {@code DummyGeneratorAccess} that need no registries
 * (read with {@code javap -c}). The answers that do (air, empty fluid, black-hole ticks, {@code
 * setBlock} false) cannot run here, because the unbooted game has no registries; they are checked
 * against a live level by the granted {@code blocks} probe of {@code NmsGameTests}, together with
 * the {@code BlockStateListPopulator} behaviour.
 */
class DummyGeneratorAccessTest {

    private static final BlockPos POS = new BlockPos(1, 2, 3);
    private final WorldGenLevel dummy = DummyGeneratorAccess.INSTANCE;

    @Test
    void noOpsAndTheClientSide() {
        dummy.levelEvent(null, 1, POS, 0);
        assertThat(dummy.isClientSide()).isFalse();
        assertThat(dummy.destroyBlock(POS, true, null, 0)).isFalse();
        assertThat(dummy.setBlock(POS, null, 3, 0)).isFalse();
    }

    @Test
    void everythingElsePaperHasAnswerWithAnException() {
        assertThatThrownBy(dummy::getSeed).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(dummy::getLevel).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(dummy::players).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> dummy.getBlockEntity(POS))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> dummy.removeBlock(POS, false))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> dummy.addParticle(null, 0, 0, 0, 0, 0, 0))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> dummy.playSound(null, POS, null, null, 1f, 1f))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() ->
                        dummy.getEntities((net.minecraft.world.entity.Entity) null, null, null))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
