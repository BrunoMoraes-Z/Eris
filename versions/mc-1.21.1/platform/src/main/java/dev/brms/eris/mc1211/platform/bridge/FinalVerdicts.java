// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import net.minecraft.server.MinecraftServer;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

/**
 * The plugin verdicts that must survive every later NeoForge listener (ADR-031).
 *
 * <p>A bridge listener that applied a plugin cancel or deny to a NeoForge event records it here
 * ({@link #record}); the gated wrap around the {@code IEventBus.post} call inside the NeoForge hook
 * method reads it back after every listener ran ({@link #take}) and re-applies it. The ring has
 * {@value #SIZE} preallocated identity-keyed slots, so nothing allocates, and it is main thread
 * only, like {@code BridgeReentry}: a record or a take off the server thread is ignored.
 *
 * <p>{@link #pending} is the number of live slots. The wraps read only that field on the common
 * path: with it at zero (no plugin cancelled anything) a wrapped post costs one int read.
 *
 * <p>A record is valid for the tick it was made in. An event a mod posted itself, without going
 * through the hook method, is bridged and recorded but no wrap consumes it; the next record, or a
 * take that finds nothing, drops every slot of an older tick, so such a record neither leaks nor
 * keeps {@link #pending} above zero.
 */
public final class FinalVerdicts {

    /** The plugin cancelled the event; a later mod un-cancel is undone. */
    public static final int CANCEL = 1;

    /** A plugin denied the block half of an interaction ({@code useBlock = DENY}). */
    public static final int USE_BLOCK_DENIED = 1 << 1;

    /** A plugin denied the item half of an interaction ({@code useItem = DENY}). */
    public static final int USE_ITEM_DENIED = 1 << 2;

    /** A plugin cancelled the drops of a break: the drop list stays empty. */
    public static final int CLEAR_DROPS = 1 << 3;

    /** A plugin cleared the block list of an explosion: it stays empty. */
    public static final int CLEAR_BLOCKS = 1 << 4;

    /** A plugin refused a pickup ({@code canPickup = FALSE}). */
    public static final int DENY_PICKUP = 1 << 5;

    /**
     * A plugin cancelled an item toss: the stack goes back to the player whoever cancelled last.
     * Unlike the other bits this one is recorded whatever the veto switch says, because the lost
     * stack is a bug the switch must not bring back (ADR-031 question 3).
     */
    public static final int RETURN_STACK = 1 << 6;

    /** Number of slots. */
    static final int SIZE = 8;

    /** The number of live slots, read by every wrap. Main thread only. */
    public static int pending;

    private static final Object[] EVENTS = new Object[SIZE];
    private static final int[] BITS = new int[SIZE];
    private static final long[] TICKS = new long[SIZE];
    private static int next;

    private static final System.Logger LOGGER = System.getLogger("eris.veto");
    private static final Map<Class<?>, long[]> UNDONE = new IdentityHashMap<>();

    /** Receives the FINE lines; replaced only by tests, on the main thread. */
    static Consumer<String> fineSink = message -> LOGGER.log(System.Logger.Level.DEBUG, message);

    /** The current server tick; replaced only by tests. */
    static LongSupplier ticks =
            () -> {
                MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
                return server == null ? 0L : server.getTickCount();
            };

    private FinalVerdicts() {}

    private static boolean mainThread() {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        return server != null && server.isSameThread();
    }

    /**
     * Records {@code bits} for {@code event}, merging with what is already recorded for the same
     * instance. Zero bits are ignored. A full ring overwrites the oldest slot: that can only lose a
     * record, never invent one.
     */
    public static void record(Object event, int bits) {
        if (bits == 0 || !mainThread()) {
            return;
        }
        long now = ticks.getAsLong();
        purgeOlderThan(now);
        for (int i = 0; i < SIZE; i++) {
            if (EVENTS[i] == event) {
                BITS[i] |= bits;
                return;
            }
        }
        for (int i = 0; i < SIZE; i++) {
            if (EVENTS[i] == null) {
                put(i, event, bits, now);
                pending++;
                return;
            }
        }
        put(next, event, bits, now);
        next = (next + 1) & (SIZE - 1);
    }

    private static void put(int slot, Object event, int bits, long tick) {
        EVENTS[slot] = event;
        BITS[slot] = bits;
        TICKS[slot] = tick;
    }

    /**
     * Removes and returns the bits recorded for {@code event}; zero when there are none, and always
     * zero off the server thread. Called by the wraps only when {@link #pending} is not zero.
     */
    public static int take(Object event) {
        if (!mainThread()) {
            return 0;
        }
        for (int i = 0; i < SIZE; i++) {
            if (EVENTS[i] == event) {
                int bits = BITS[i];
                EVENTS[i] = null;
                BITS[i] = 0;
                pending--;
                return bits;
            }
        }
        // Not ours: whatever is left from an older tick can never be consumed.
        purgeOlderThan(ticks.getAsLong());
        return 0;
    }

    private static void purgeOlderThan(long now) {
        for (int i = 0; i < SIZE; i++) {
            if (EVENTS[i] != null && TICKS[i] != now) {
                EVENTS[i] = null;
                BITS[i] = 0;
                pending--;
            }
        }
    }

    /**
     * Notes that a mod had cleared a plugin's verdict on {@code eventClass} and Eris re-applied it:
     * one FINE line the first time per class and a counter (ADR-031 section 4).
     */
    public static void undone(Class<?> eventClass) {
        long[] count = UNDONE.get(eventClass);
        if (count == null) {
            UNDONE.put(eventClass, new long[] {1});
            fineSink.accept(
                    "A mod cleared a plugin cancel on "
                            + eventClass.getSimpleName()
                            + "; Eris re-applied it (ADR-031)");
        } else {
            count[0]++;
        }
    }

    /** The shutdown summary line, or {@code null} when nothing was ever undone. */
    static String summary() {
        if (UNDONE.isEmpty()) {
            return null;
        }
        StringBuilder text = new StringBuilder("Plugin cancels re-applied over a mod (ADR-031):");
        UNDONE.entrySet().stream()
                .sorted(Map.Entry.comparingByKey(java.util.Comparator.comparing(Class::getName)))
                .forEach(e ->
                        text.append(' ')
                                .append(e.getKey().getSimpleName())
                                .append('=')
                                .append(e.getValue()[0]));
        return text.toString();
    }

    /** Writes the shutdown summary, if there is one. Called when the bridge closes. */
    static void logSummary() {
        String line = summary();
        if (line != null) {
            fineSink.accept(line);
        }
    }

    /** How many times a verdict on {@code eventClass} was re-applied, for tests. */
    static long undoneCount(Class<?> eventClass) {
        long[] count = UNDONE.get(eventClass);
        return count == null ? 0 : count[0];
    }

    /**
     * Clears the ring and the counters: on bridge close, so nothing outlives the plugins, and in
     * tests.
     */
    static void reset() {
        java.util.Arrays.fill(EVENTS, null);
        java.util.Arrays.fill(BITS, 0);
        pending = 0;
        next = 0;
        UNDONE.clear();
    }
}
