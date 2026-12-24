// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.TimeUnit;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ReadLimitsTest {

    @ParameterizedTest
    @CsvSource({
        "-1, 30",
        "0, 30",
        "1, 5",
        "10000, 5",
        "20000, 10",
        "40000, 20",
        "60000, 30",
        "9223372036854775807, 30"
    })
    void theBoundFollowsTheWatchdog(long maxTickMillis, long boundSeconds) {
        ReadLimits limits = ReadLimits.of(maxTickMillis);

        assertThat(limits.boundNanos()).isEqualTo(TimeUnit.SECONDS.toNanos(boundSeconds));
        assertThat(limits.warnNanos()).isEqualTo(TimeUnit.SECONDS.toNanos(5));
    }
}
