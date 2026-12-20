// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import java.lang.reflect.Proxy;
import org.junit.jupiter.api.Test;

class PlayerMoveTest {

    private static final LocationRecord A =
            new LocationRecord("minecraft:overworld", 0, 64, 0, 0, 0);
    private static final LocationRecord B =
            new LocationRecord("minecraft:overworld", 1, 64, 0, 0, 0);

    private static PlayerBridge player() {
        return (PlayerBridge)
                Proxy.newProxyInstance(
                        PlayerBridge.class.getClassLoader(),
                        new Class<?>[] {PlayerBridge.class},
                        (p, m, a) -> null);
    }

    @Test
    void payloadStartsUncancelledAndKeepsTheOriginals() {
        PlayerMove move = new PlayerMove(player(), A, B);
        assertThat(move.cancelled()).isFalse();
        assertThat(move.from()).isEqualTo(A);
        assertThat(move.to()).isEqualTo(B);
    }

    @Test
    void toAndCancelledAreWritable() {
        PlayerMove move = new PlayerMove(player(), A, B);
        move.to(A);
        move.cancelled(true);
        assertThat(move.to()).isEqualTo(A);
        assertThat(move.cancelled()).isTrue();
    }

    @Test
    void nullsAreRejected() {
        PlayerMove move = new PlayerMove(player(), A, B);
        assertThatNullPointerException().isThrownBy(() -> move.to(null));
        assertThatNullPointerException().isThrownBy(() -> new PlayerMove(null, A, B));
        assertThatNullPointerException().isThrownBy(() -> new PlayerMove(player(), null, B));
        assertThatNullPointerException().isThrownBy(() -> new PlayerMove(player(), A, null));
    }

    @Test
    void aRecordWithTheSameValuesIsEqualSoAnUnchangedToIsDetected() {
        PlayerMove move = new PlayerMove(player(), A, B);
        move.to(new LocationRecord("minecraft:overworld", 1, 64, 0, 0, 0));
        assertThat(move.to()).isEqualTo(B);
    }

    @Test
    void thresholdBoundariesMatchPaper() {
        // exactly 1/16 block squared is 1/256: not over
        assertThat(MoveThreshold.exceeds(0, 0, 0, 0, 0, 0.0625, 0, 0, 0, 0)).isFalse();
        assertThat(MoveThreshold.exceeds(0, 0, 0, 0, 0, 0.0626, 0, 0, 0, 0)).isTrue();
        assertThat(MoveThreshold.exceeds(0, 0, 0, 0, 0, 0.04, 0.04, 0.04, 0, 0)).isTrue();
        // yaw plus pitch change of exactly 10 is not over; absolute values add up
        assertThat(MoveThreshold.exceeds(0, 0, 0, 0, 0, 0, 0, 0, 5, -5)).isFalse();
        assertThat(MoveThreshold.exceeds(0, 0, 0, 0, 0, 0, 0, 0, 5, -5.01f)).isTrue();
        // no wrapping: 359 to -1 counts as 360
        assertThat(MoveThreshold.exceeds(0, 0, 0, 359, 0, 0, 0, 0, -1, 0)).isTrue();
        assertThat(MoveThreshold.exceeds(1, 2, 3, 4, 5, 1, 2, 3, 4, 5)).isFalse();
        assertThat(MoveThreshold.DISTANCE_SQUARED).isEqualTo(1.0 / 256);
    }
}
