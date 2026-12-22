// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

/** The rules of the ADR-018 D2 guard: when a connection counts as stalled, and only once. */
class NegotiationWatchTest {

    private static final long SECOND = TimeUnit.SECONDS.toNanos(1);
    private static final long THRESHOLD = 30 * SECOND;

    @Test
    void aConnectionIsReportedOnlyAfterTheThreshold() {
        NegotiationWatch<String> watch = new NegotiationWatch<>();
        watch.begin("a", "127.0.0.1:1", 100 * SECOND);
        assertThat(watch.stalled(100 * SECOND + THRESHOLD - 1, THRESHOLD, key -> false)).isEmpty();
        List<NegotiationWatch.Stalled<String>> stalled =
                watch.stalled(100 * SECOND + THRESHOLD, THRESHOLD, key -> false);
        assertThat(stalled).hasSize(1);
        assertThat(stalled.get(0).key()).isEqualTo("a");
        assertThat(stalled.get(0).label()).isEqualTo("127.0.0.1:1");
        assertThat(stalled.get(0).elapsedNanos()).isEqualTo(THRESHOLD);
    }

    @Test
    void aConnectionIsReportedOnce() {
        NegotiationWatch<String> watch = new NegotiationWatch<>();
        watch.begin("a", "a", 0);
        assertThat(watch.stalled(THRESHOLD, THRESHOLD, key -> false)).hasSize(1);
        assertThat(watch.stalled(THRESHOLD + 60 * SECOND, THRESHOLD, key -> false)).isEmpty();
    }

    @Test
    void aReconfiguredConnectionBackInPlayIsNotReportedAsStalled() {
        NegotiationWatch<String> watch = new NegotiationWatch<>();
        watch.begin("a", "a", 0);
        // The guard's predicate: the listener is no longer the configuration one.
        assertThat(watch.stalled(10 * THRESHOLD, THRESHOLD, key -> true)).isEmpty();
        assertThat(watch.isEmpty()).isTrue();
    }

    @Test
    void aFinishedConnectionIsNeverReported() {
        NegotiationWatch<String> watch = new NegotiationWatch<>();
        watch.begin("a", "a", 0);
        watch.finish("a");
        assertThat(watch.isEmpty()).isTrue();
        assertThat(watch.stalled(10 * THRESHOLD, THRESHOLD, key -> false)).isEmpty();
    }

    @Test
    void aConnectionThatWentAwayIsForgottenWithoutAReport() {
        NegotiationWatch<String> watch = new NegotiationWatch<>();
        watch.begin("a", "a", 0);
        assertThat(watch.stalled(10 * THRESHOLD, THRESHOLD, key -> true)).isEmpty();
        assertThat(watch.isEmpty()).isTrue();
    }

    @Test
    void theFirstStartCountsWhenABeginIsRepeated() {
        NegotiationWatch<String> watch = new NegotiationWatch<>();
        watch.begin("a", "first", 0);
        watch.begin("a", "second", 20 * SECOND);
        assertThat(watch.stalled(THRESHOLD, THRESHOLD, key -> false))
                .extracting(NegotiationWatch.Stalled::label)
                .containsExactly("first");
    }

    @Test
    void connectionsAreIndependent() {
        NegotiationWatch<String> watch = new NegotiationWatch<>();
        watch.begin("slow", "slow", 0);
        watch.begin("fast", "fast", 0);
        watch.finish("fast");
        assertThat(watch.stalled(THRESHOLD, THRESHOLD, key -> false))
                .extracting(NegotiationWatch.Stalled::key)
                .containsExactly("slow");
        assertThat(watch.size()).isEqualTo(1);
    }

    /** ADR-018 E.5: while the client is busy the clock starts again, it does not only pause. */
    @Test
    void theClockRestartsWhileTheClientIsBusy() {
        NegotiationWatch<String> watch = new NegotiationWatch<>();
        watch.begin("a", "a", 0);
        assertThat(watch.stalled(10 * THRESHOLD, THRESHOLD, key -> false, key -> true)).isEmpty();
        assertThat(watch.stalled(11 * THRESHOLD - 1, THRESHOLD, key -> false, key -> false))
                .as("counted from the last busy check")
                .isEmpty();
        assertThat(watch.stalled(11 * THRESHOLD, THRESHOLD, key -> false, key -> false)).hasSize(1);
    }
}
