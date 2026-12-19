// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import dev.brms.eris.bridge.TickStats;
import org.junit.jupiter.api.Test;

class TickAveragesTest {

    @Test
    void aFastServerRunsAtTheTargetRate() {
        TickAverages averages = new TickAverages(10);
        for (int i = 0; i < 1000; i++) {
            averages.record(10, 20);
        }
        TickStats stats = averages.stats(10);
        assertThat(stats.tps1()).isEqualTo(20.0);
        assertThat(stats.tps5()).isEqualTo(20.0);
        assertThat(stats.tps15()).isEqualTo(20.0);
        assertThat(stats.mspt()).isEqualTo(10.0);
    }

    @Test
    void aSlowServerDropsFirstInTheShortWindow() {
        TickAverages averages = new TickAverages(10);
        // Two minutes of 200 ms ticks at a 20 tps target: ema = 200 - 190 * exp(-elapsed / window).
        for (int i = 0; i < 2400; i++) {
            averages.record(200, 20);
        }
        TickStats stats = averages.stats(200);
        assertThat(stats.tps1()).isCloseTo(5.74, within(0.1));
        assertThat(stats.tps5()).isCloseTo(13.75, within(0.1));
        assertThat(stats.tps15()).isEqualTo(20.0);
    }

    @Test
    void theRateFollowsTheTickRateManager() {
        TickAverages averages = new TickAverages(5);
        averages.record(5, 40);
        assertThat(averages.stats(5).tps1()).isEqualTo(40.0);
    }

    @Test
    void noTicksYetMeansTheTargetRate() {
        assertThat(new TickAverages(0).stats(0).tps1()).isEqualTo(20.0);
    }
}
