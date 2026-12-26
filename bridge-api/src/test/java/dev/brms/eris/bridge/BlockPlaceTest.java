// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.brms.eris.bridge.BlockPlace.ReplacedBlock;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The positions of a multiple placement (ADR-022 Amendment I). */
class BlockPlaceTest {

    private static final String AIR = "minecraft:air";
    private static final String FERN = "minecraft:large_fern[half=lower]";

    private static ReplacedBlock at(int y, String state) {
        return new ReplacedBlock(new BlockCoord(1, y, 3), state);
    }

    private static BlockPlace place(List<ReplacedBlock> captured, boolean vetoed) {
        return new BlockPlace(
                null,
                "minecraft:overworld",
                captured,
                "minecraft:stone",
                1,
                63,
                3,
                null,
                false,
                vetoed);
    }

    @Test
    void theOlderConstructorsAreSinglePlacements() {
        BlockPlace place =
                new BlockPlace(
                        null,
                        "minecraft:overworld",
                        1,
                        64,
                        3,
                        "minecraft:stone",
                        AIR,
                        1,
                        63,
                        3,
                        null,
                        true);

        assertThat(place.replacedBlocks()).isEmpty();
        assertThat(List.of(place.x(), place.y(), place.z())).containsExactly(1, 64, 3);
        assertThat(place.replaced()).isEqualTo(AIR);
        assertThat(place.offHand()).isTrue();
        assertThat(place.cancelled()).isFalse();
    }

    @Test
    void aRepeatedPositionKeepsItsFirstStateAndPlace() {
        BlockPlace place = place(List.of(at(64, FERN), at(65, AIR), at(64, AIR)), false);

        assertThat(place.replacedBlocks()).containsExactly(at(64, FERN), at(65, AIR));
        assertThat(place.y()).isEqualTo(64);
        assertThat(place.replaced()).isEqualTo(FERN);
    }

    @Test
    void onePositionCapturedTwiceIsASinglePlacement() {
        BlockPlace place = place(List.of(at(64, FERN), at(64, AIR)), false);

        assertThat(place.replacedBlocks()).isEmpty();
        assertThat(place.replaced()).isEqualTo(FERN);
    }

    @Test
    void theListIsAnImmutableCopy() {
        List<ReplacedBlock> captured = new ArrayList<>(List.of(at(64, AIR), at(65, AIR)));
        BlockPlace place = place(captured, true);
        captured.clear();

        assertThat(place.replacedBlocks()).hasSize(2);
        assertThatThrownBy(() -> place.replacedBlocks().clear())
                .isInstanceOf(UnsupportedOperationException.class);
        assertThat(place.cancelled()).isTrue();
    }

    @Test
    void anEmptyCaptureIsRefused() {
        assertThatThrownBy(() -> place(List.of(), false))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
