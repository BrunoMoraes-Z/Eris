// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.craftbukkit.regen;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class RegenShimsTest {

    private final AtomicInteger ticks = new AtomicInteger();

    @AfterEach
    void end() {
        RegenShims.end();
    }

    @Test
    void theWaitFeedsTheWatchdogUpToTheLimit() {
        feed(5);
        assertThat(ticks).hasValue(0);

        RegenShims.begin(1_000);
        feed(1_000);
        feed(1_000 + RegenShims.FEED_LIMIT_NANOS - 1);
        assertThat(ticks).hasValue(2);
        // A wait that never ends is left to the watchdog.
        feed(1_000 + RegenShims.FEED_LIMIT_NANOS);
        assertThat(ticks).hasValue(2);

        // The next //regen has its own clock, and nothing is fed after it closed its level.
        RegenShims.begin(2 * RegenShims.FEED_LIMIT_NANOS);
        feed(2 * RegenShims.FEED_LIMIT_NANOS + 1);
        RegenShims.end();
        feed(2 * RegenShims.FEED_LIMIT_NANOS + 2);
        assertThat(ticks).hasValue(3);
    }

    private void feed(long now) {
        RegenShims.feed(now, ticks::incrementAndGet);
    }
}
