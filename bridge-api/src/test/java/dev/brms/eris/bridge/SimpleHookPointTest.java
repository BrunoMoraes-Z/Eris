// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class SimpleHookPointTest {

    private final SimpleHookPoint<String> hook =
            new SimpleHookPoint<>("test", System.getLogger("test"));

    @Test
    void hasSubscribersTracksSubscribeAndClose() {
        assertThat(hook.hasSubscribers()).isFalse();
        Subscription a = hook.subscribe(e -> {});
        Subscription b = hook.subscribe(e -> {});
        assertThat(hook.hasSubscribers()).isTrue();
        a.close();
        a.close();
        assertThat(hook.hasSubscribers()).isTrue();
        b.close();
        assertThat(hook.hasSubscribers()).isFalse();
    }

    @Test
    void firesInSubscriptionOrderAndIsolatesFailures() {
        List<String> seen = new ArrayList<>();
        hook.subscribe(e -> seen.add("a:" + e));
        hook.subscribe(e -> {
            throw new IllegalStateException("boom");
        });
        hook.subscribe(e -> seen.add("c:" + e));

        hook.fire("x");

        assertThat(seen).containsExactly("a:x", "c:x");
    }

    @Test
    void aClosedSubscriptionIsNotCalledAgain() {
        List<String> seen = new ArrayList<>();
        Subscription s = hook.subscribe(seen::add);
        hook.fire("1");
        s.close();
        hook.fire("2");
        assertThat(seen).containsExactly("1");
    }

    @Test
    void idlePathAllocatesNothing() {
        ThreadMXBean threads = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        long id = Thread.currentThread().threadId();
        long sink = 0;
        // Warm up so the JIT and lazy class initialisation are out of the measurement.
        for (int i = 0; i < 50_000; i++) {
            if (hook.hasSubscribers()) {
                sink++;
            }
            hook.fire("x");
        }
        long before = threads.getThreadAllocatedBytes(id);
        for (int i = 0; i < 100_000; i++) {
            if (hook.hasSubscribers()) {
                sink++;
            }
            hook.fire("x");
        }
        long after = threads.getThreadAllocatedBytes(id);

        assertThat(sink).isZero();
        assertThat(after - before).isLessThan(1024);
    }
}
