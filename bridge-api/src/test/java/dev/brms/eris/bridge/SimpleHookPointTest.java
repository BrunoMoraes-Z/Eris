// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;

class SimpleHookPointTest {

    private final SimpleHookPoint<String> hook =
            new SimpleHookPoint<>("test", System.getLogger("test"));

    @Test
    void plainSubscribeNeverWantsCancelled() {
        hook.subscribe(e -> {});
        assertThat(hook.wantsCancelled()).isFalse();
    }

    @Test
    void wantsCancelledFollowsTheSuppliersAndTheirSubscriptions() {
        AtomicBoolean flag = new AtomicBoolean();
        assertThat(hook.wantsCancelled()).isFalse();
        Subscription plain = hook.subscribe(e -> {});
        Subscription aware = hook.subscribe(e -> {}, flag::get);
        assertThat(hook.wantsCancelled()).isFalse();
        flag.set(true);
        assertThat(hook.wantsCancelled()).isTrue();
        plain.close();
        assertThat(hook.wantsCancelled()).isTrue();
        flag.set(false);
        assertThat(hook.wantsCancelled()).isFalse();
        flag.set(true);
        aware.close();
        assertThat(hook.wantsCancelled()).isFalse();
        assertThat(hook.hasSubscribers()).isFalse();
    }

    @Test
    void closingKeepsHandlersAndSuppliersPaired() {
        List<String> seen = new ArrayList<>();
        Subscription a = hook.subscribe(e -> seen.add("a"), () -> false);
        hook.subscribe(e -> seen.add("b"), () -> true);
        a.close();
        hook.fire("x");
        assertThat(seen).containsExactly("b");
        assertThat(hook.wantsCancelled()).isTrue();
    }

    @Test
    void aFailingSupplierCountsAsFalse() {
        hook.subscribe(
                e -> {},
                () -> {
                    throw new IllegalStateException("boom");
                });
        assertThat(hook.wantsCancelled()).isFalse();
    }

    @Test
    void wantsCancelledAllocatesNothing() {
        hook.subscribe(e -> {}, () -> false);
        ThreadMXBean bean = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        long id = Thread.currentThread().threadId();
        for (int i = 0; i < 20_000; i++) {
            hook.wantsCancelled();
        }
        long before = bean.getThreadAllocatedBytes(id);
        for (int i = 0; i < 100_000; i++) {
            hook.wantsCancelled();
        }
        assertThat(bean.getThreadAllocatedBytes(id) - before).isLessThan(4096);
    }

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

    @Test
    void aVetoedPayloadReachesOnlyTheCancelAwareHandlers() {
        SimpleHookPoint<BlockBreak> breaks = new SimpleHookPoint<>("breaks", System.getLogger("t"));
        List<String> seen = new ArrayList<>();
        boolean[] aware = {true};
        breaks.subscribe(e -> seen.add("plain"));
        breaks.subscribe(e -> seen.add("aware"), () -> aware[0]);
        breaks.subscribe(e -> seen.add("never"), () -> false);

        breaks.fire(new BlockBreak(null, "w", 0, 0, 0, "stone", 0, true));
        assertThat(seen).containsExactly("aware");

        seen.clear();
        aware[0] = false;
        breaks.fire(new BlockBreak(null, "w", 0, 0, 0, "stone", 0, true));
        assertThat(seen).isEmpty();

        // A payload no mod cancelled still reaches every handler.
        breaks.fire(new BlockBreak(null, "w", 0, 0, 0, "stone", 0));
        assertThat(seen).containsExactly("plain", "aware", "never");
    }

    @Test
    void aThrowingSupplierSkipsTheHandlerForVetoedPayloads() {
        SimpleHookPoint<BlockBreak> breaks = new SimpleHookPoint<>("breaks", System.getLogger("t"));
        List<String> seen = new ArrayList<>();
        breaks.subscribe(
                e -> seen.add("bad"),
                () -> {
                    throw new IllegalStateException("boom");
                });
        breaks.subscribe(e -> seen.add("ok"), () -> true);
        breaks.fire(new BlockBreak(null, "w", 0, 0, 0, "stone", 0, true));
        assertThat(seen).containsExactly("ok");
    }
}
