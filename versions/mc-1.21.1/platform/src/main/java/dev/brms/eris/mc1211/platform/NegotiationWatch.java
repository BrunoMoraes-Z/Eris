// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

/**
 * The bookkeeping of {@link NegotiationGuard} (ADR-018 decision 3, D2): which connections started
 * the CONFIGURATION phase, when, and which of them have been in it for too long. It names no
 * Minecraft type and reads no clock; the caller passes {@code System.nanoTime()} values, so the
 * rules are unit-testable. Thread-safe: connections start on Netty threads and are checked on the
 * server thread.
 *
 * @param <K> the connection key
 */
final class NegotiationWatch<K> {

    /** One connection that has been in the phase longer than the threshold. */
    record Stalled<K>(K key, String label, long elapsedNanos) {}

    private static final class Entry {
        final String label;
        long startedNanos;
        boolean warned;

        Entry(String label, long startedNanos) {
            this.label = label;
            this.startedNanos = startedNanos;
        }
    }

    private final Map<K, Entry> open = new ConcurrentHashMap<>();

    /** The connection entered CONFIGURATION. */
    void begin(K key, String label, long nowNanos) {
        open.putIfAbsent(key, new Entry(label, nowNanos));
    }

    /** The connection left CONFIGURATION (the player joined) or went away. */
    void finish(K key) {
        open.remove(key);
    }

    boolean isEmpty() {
        return open.isEmpty();
    }

    int size() {
        return open.size();
    }

    void clear() {
        open.clear();
    }

    /** Like {@link #stalled(long, long, Predicate, Predicate)} with no clock ever restarted. */
    List<Stalled<K>> stalled(long nowNanos, long thresholdNanos, Predicate<K> gone) {
        return stalled(nowNanos, thresholdNanos, gone, key -> false);
    }

    /**
     * The connections that were not finished {@code thresholdNanos} after they began and were not
     * reported before; each connection is returned once. Connections for which {@code gone} is true
     * are forgotten without a report. For those for which {@code restart} is true the clock starts
     * again at {@code nowNanos}: they are waiting for the client, not stalled.
     */
    List<Stalled<K>> stalled(
            long nowNanos, long thresholdNanos, Predicate<K> gone, Predicate<K> restart) {
        List<Stalled<K>> stalled = new ArrayList<>();
        for (Map.Entry<K, Entry> item : open.entrySet()) {
            Entry entry = item.getValue();
            if (gone.test(item.getKey())) {
                open.remove(item.getKey());
            } else if (restart.test(item.getKey())) {
                entry.startedNanos = nowNanos;
            } else if (!entry.warned && nowNanos - entry.startedNanos >= thresholdNanos) {
                entry.warned = true;
                stalled.add(
                        new Stalled<>(item.getKey(), entry.label, nowNanos - entry.startedNanos));
            }
        }
        return stalled;
    }
}
