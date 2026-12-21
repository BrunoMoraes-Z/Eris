// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Counters of the two test-only probe Mixins that stand in for another mod injecting at the head of
 * {@code AbstractContainerMenu#clicked} and {@code
 * ServerGamePacketListenerImpl#handleSetCarriedItem} with the default priority. They are applied
 * only when the system property {@code eris.test.mixinProbe} is true (the GameTest run), never in
 * production.
 */
public final class OrderProbe {

    /** Times the probe at the head of {@code clicked} ran. */
    public static final AtomicInteger MENU = new AtomicInteger();

    /** Times the probe at the head of {@code handleSetCarriedItem} ran. */
    public static final AtomicInteger HELD = new AtomicInteger();

    /**
     * Enter and exit marks of the probe wrappers on {@code teleport(DDDFFSet)} and {@code
     * ServerPlayer#changeDimension}, in call order. A test that subscribes a plugin hook appends
     * its own mark, so one run shows how the Eris gate nests against mod wrappers of a lower and a
     * higher Mixin priority (ADR-030).
     */
    public static final List<String> TRACE = new CopyOnWriteArrayList<>();

    private OrderProbe() {}
}
