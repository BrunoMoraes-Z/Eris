// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.plugin.boundary.BoundaryStats;
import dev.brms.eris.plugin.boundary.FailureBoundary;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class FailureBoundaryTest {

    private final AtomicLong clock = new AtomicLong();
    private final List<FailureBoundary> trips = new ArrayList<>();

    private FailureBoundary boundary(int threshold) {
        return new FailureBoundary(
                "P", System.getLogger("test"), threshold, 1_000, 100, clock::get, trips::add);
    }

    @Test
    void catchesTimesAndCounts() {
        FailureBoundary b = boundary(3);

        assertThat(b.run(() -> clock.addAndGet(50))).isTrue();
        assertThat(b.run(() -> clock.addAndGet(500))).isTrue();
        assertThat(
                        b.invoke(
                                e -> {
                                    throw new IllegalStateException("boom");
                                },
                                "event"))
                .isFalse();

        BoundaryStats stats = b.stats();
        assertThat(stats.calls()).isEqualTo(3);
        assertThat(stats.failures()).isEqualTo(1);
        assertThat(stats.slowCalls()).isEqualTo(1);
        assertThat(stats.totalNanos()).isEqualTo(550);
        assertThat(stats.maxNanos()).isEqualTo(500);
        assertThat(stats.tripped()).isFalse();
    }

    @Test
    void installsAndRestoresTheContextClassLoader() {
        FailureBoundary b = boundary(5);
        ClassLoader layer = new ClassLoader("layer", null) {};
        ClassLoader original = Thread.currentThread().getContextClassLoader();
        List<ClassLoader> seen = new ArrayList<>();
        b.contextLoader(layer);

        b.run(() -> seen.add(Thread.currentThread().getContextClassLoader()));
        b.invoke(e -> seen.add(Thread.currentThread().getContextClassLoader()), "event");
        b.lifecycle("step", () -> seen.add(Thread.currentThread().getContextClassLoader()));
        b.run(() -> {
            throw new IllegalStateException("boom");
        });

        assertThat(seen).containsExactly(layer, layer, layer);
        assertThat(Thread.currentThread().getContextClassLoader()).isSameAs(original);
    }

    @Test
    void catchesErrorsToo() {
        FailureBoundary b = boundary(5);

        assertThat(
                        b.run(() -> {
                            throw new NoClassDefFoundError("gone");
                        }))
                .isFalse();
        assertThat(b.stats().failures()).isEqualTo(1);
    }

    @Test
    void tripsAtThresholdOnceAndSkipsFurtherCalls() {
        FailureBoundary b = boundary(2);
        Runnable bad =
                () -> {
                    throw new RuntimeException("x");
                };

        b.run(bad);
        assertThat(b.tripped()).isFalse();
        b.run(bad);

        assertThat(b.tripped()).isTrue();
        assertThat(trips).containsExactly(b);
        AtomicLong ran = new AtomicLong();
        assertThat(b.run(ran::incrementAndGet)).isFalse();
        assertThat(ran.get()).isZero();
        // Lifecycle steps still run so a tripped plugin can be disabled.
        assertThat(b.lifecycle("onDisable", ran::incrementAndGet)).isTrue();
        assertThat(ran.get()).isEqualTo(1);
        assertThat(trips).hasSize(1);
    }

    @Test
    void failuresOutsideTheWindowDoNotAccumulate() {
        FailureBoundary b = boundary(2);
        Runnable bad =
                () -> {
                    throw new RuntimeException("x");
                };

        b.run(bad);
        clock.addAndGet(5_000);
        b.run(bad);

        assertThat(b.tripped()).isFalse();
    }

    @Test
    void retiredBoundarySkipsCalls() {
        FailureBoundary b = boundary(2);
        b.retire();

        assertThat(b.run(() -> {})).isFalse();
    }
}
