// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.util.List;
import org.junit.jupiter.api.Test;

class StatsAndTpsTest {

    @Test
    void statsUseTheSampleStandardDeviation() {
        Stats stats = Stats.of(List.of(2.0, 4.0, 4.0, 4.0, 5.0, 5.0, 7.0, 9.0));
        assertThat(stats.mean()).isEqualTo(5.0);
        assertThat(stats.stdDev()).isCloseTo(2.138, within(0.001));
        assertThat(stats.min()).isEqualTo(2.0);
        assertThat(stats.max()).isEqualTo(9.0);
        assertThat(Stats.of(List.of(3.0)).stdDev()).isZero();
    }

    @Test
    void theOverallLineOfTheTpsCommandIsParsed() {
        String line =
                "[04:10:00] [Server thread/INFO] [minecraft/MinecraftServer]: Overall: 20.000 TPS (1.234 ms/tick)";
        assertThat(TpsSample.isOverall(line)).isTrue();
        assertThat(TpsSample.meanTickMillis(line)).contains(1.234);
        assertThat(TpsSample.isOverall("Overworld: 20.000 TPS (0.128 ms/tick)")).isFalse();
    }
}
