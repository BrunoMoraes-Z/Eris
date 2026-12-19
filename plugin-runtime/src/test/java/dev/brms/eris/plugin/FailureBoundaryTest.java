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
    void restoresTheContextClassLoaderWhenThePluginThrows() throws Exception {
        FailureBoundary b = boundary(100);
        ClassLoader layer = new ClassLoader("layer", null) {};
        ClassLoader rogue = new ClassLoader("rogue", null) {};
        ClassLoader original = Thread.currentThread().getContextClassLoader();
        b.contextLoader(layer);
        List<ClassLoader> inside = new ArrayList<>();

        // A plugin that changes the context loader itself and then throws must not leak either.
        b.run(() -> {
            inside.add(Thread.currentThread().getContextClassLoader());
            Thread.currentThread().setContextClassLoader(rogue);
            throw new IllegalStateException("task");
        });
        assertThat(Thread.currentThread().getContextClassLoader()).isSameAs(original);

        b.invoke(
                e -> {
                    inside.add(Thread.currentThread().getContextClassLoader());
                    throw new IllegalStateException("event");
                },
                "event");
        assertThat(Thread.currentThread().getContextClassLoader()).isSameAs(original);

        b.lifecycle(
                "onEnable",
                () -> {
                    inside.add(Thread.currentThread().getContextClassLoader());
                    throw new Exception("lifecycle");
                });
        assertThat(Thread.currentThread().getContextClassLoader()).isSameAs(original);

        b.guarded(
                "command",
                () -> {
                    inside.add(Thread.currentThread().getContextClassLoader());
                    throw new Exception("command");
                });
        assertThat(Thread.currentThread().getContextClassLoader()).isSameAs(original);

        assertThat(inside).containsExactly(layer, layer, layer, layer);
        assertThat(b.stats().failures()).isEqualTo(4);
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
