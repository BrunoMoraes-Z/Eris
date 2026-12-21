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

    /**
     * A plugin edited the damage amount; the amount is in the float slot (ADR-031 Amendment A, V1).
     */
    public static final int SET_AMOUNT = 1 << 7;

    /** A plugin rewrote a chat message; the text is in the reference slot (V2). */
    public static final int SET_TEXT = 1 << 8;

    /**
     * A plugin removed blocks from an explosion list; the removed positions, as a sorted {@code
     * long[]} of {@code BlockPos.asLong}, are in the reference slot (V4).
     */
    public static final int SET_BLOCKS = 1 << 9;

    /** A plugin moved the target of a non-player teleport; x, y, z are in the double slots (V6). */
    public static final int SET_TARGET = 1 << 10;

    /** A plugin changed the experience of a block break; the amount is in the int slot (V7). */
    public static final int SET_XP = 1 << 11;

    /**
     * A plugin edited the drops a player's break spawns; the slot holds a {@link DropEdits}
     * (ADR-031 Amendment B, V3). Not in {@link #VALUES}: only the drops wrap reads it.
     */
    public static final int SET_DROPS = 1 << 12;

    /**
     * A plugin switched the drops of a break off ({@code setDropItems(false)}): the drops event
     * stays cancelled, which also cancels the experience, so the wrap pops the experience itself,
     * as Paper does. Like {@link #RETURN_STACK} it is recorded whatever the veto switch says,
     * because the experience lost by the cancel is a bug the switch must not bring back.
     */
    public static final int POP_XP = 1 << 13;

    /**
     * What a plugin did to the drops list of one break, as references to the live item entities
     * (never a copy of the list): the entities it removed, the entities whose stack it replaced
     * with that stack, and the entities it added. Allocated only when a plugin edited the drops.
     */
    record DropEdits(
            net.minecraft.world.entity.item.ItemEntity[] removed,
            net.minecraft.world.entity.item.ItemEntity[] replaced,
            net.minecraft.world.item.ItemStack[] replacedStacks,
            net.minecraft.world.entity.item.ItemEntity[] added) {}

    /** Every bit that carries a value instead of a cancel or a deny. */
    public static final int VALUES = SET_AMOUNT | SET_TEXT | SET_BLOCKS | SET_TARGET | SET_XP;

    /** Number of slots. */
    static final int SIZE = 8;

    /** The number of live slots, read by every wrap. Main thread only. */
    public static int pending;

    private static final Object[] EVENTS = new Object[SIZE];
    private static final int[] BITS = new int[SIZE];
    private static final long[] TICKS = new long[SIZE];
    // Value slots (Amendment A), parallel to EVENTS: preallocated, so recording never allocates.
    private static final float[] AMOUNT = new float[SIZE];
    private static final Object[] VALUE = new Object[SIZE];
    private static final double[] X = new double[SIZE];
    private static final double[] Y = new double[SIZE];
    private static final double[] Z = new double[SIZE];
    private static final int[] INTS = new int[SIZE];
    private static int next;

    // What the last take() found; main thread only, read at once by the caller that took it.
    static float takenAmount;
    static Object takenValue;
    static double takenX;
    static double takenY;
    static double takenZ;
    static int takenInt;

    private static final System.Logger LOGGER = System.getLogger("eris.veto");
    private static final Map<Class<?>, long[]> UNDONE = new IdentityHashMap<>();
    private static final Map<Class<?>, long[]> VALUE_UNDONE = new IdentityHashMap<>();
    private static final Map<Class<?>, long[]> MOD_VETOED = new IdentityHashMap<>();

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
        claim(event, bits);
    }

    /** Records a plugin's damage amount for {@code event}. */
    public static void recordAmount(Object event, float amount) {
        int slot = claim(event, SET_AMOUNT);
        if (slot >= 0) {
            AMOUNT[slot] = amount;
        }
    }

    /** Records a reference value (a chat component, a removed-block snapshot) under {@code bit}. */
    public static void recordValue(Object event, int bit, Object value) {
        int slot = claim(event, bit);
        if (slot >= 0) {
            VALUE[slot] = value;
        }
    }

    /** Records what a plugin did to the drops of {@code event} (V3). */
    static void recordDrops(Object event, DropEdits edits) {
        recordValue(event, SET_DROPS, edits);
    }

    /** Records the teleport destination a plugin chose. */
    public static void recordTarget(Object event, double x, double y, double z) {
        int slot = claim(event, SET_TARGET);
        if (slot >= 0) {
            X[slot] = x;
            Y[slot] = y;
            Z[slot] = z;
        }
    }

    /** Records an integer value a plugin set under {@code bit}. */
    public static void recordInt(Object event, int bit, int value) {
        int slot = claim(event, bit);
        if (slot >= 0) {
            INTS[slot] = value;
        }
    }

    /** Finds or claims the slot of {@code event} and ORs {@code bits} into it; -1 when ignored. */
    private static int claim(Object event, int bits) {
        if (bits == 0 || !mainThread()) {
            return -1;
        }
        long now = ticks.getAsLong();
        purgeOlderThan(now);
        for (int i = 0; i < SIZE; i++) {
            if (EVENTS[i] == event) {
                BITS[i] |= bits;
                return i;
            }
        }
        for (int i = 0; i < SIZE; i++) {
            if (EVENTS[i] == null) {
                put(i, event, bits, now);
                pending++;
                return i;
            }
        }
        int slot = next;
        put(slot, event, bits, now);
        next = (next + 1) & (SIZE - 1);
        return slot;
    }

    private static void put(int slot, Object event, int bits, long tick) {
        EVENTS[slot] = event;
        BITS[slot] = bits;
        TICKS[slot] = tick;
        VALUE[slot] = null;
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
                takenAmount = AMOUNT[i];
                takenValue = VALUE[i];
                takenX = X[i];
                takenY = Y[i];
                takenZ = Z[i];
                takenInt = INTS[i];
                EVENTS[i] = null;
                BITS[i] = 0;
                VALUE[i] = null;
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
                VALUE[i] = null;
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

    /**
     * Notes that a mod changed a value a plugin had edited on {@code eventClass} and Eris
     * re-applied the plugin's value: one FINE line the first time per class and a counter (ADR-031
     * A.1).
     */
    public static void valueUndone(Class<?> eventClass) {
        long[] count = VALUE_UNDONE.get(eventClass);
        if (count == null) {
            VALUE_UNDONE.put(eventClass, new long[] {1});
            fineSink.accept(
                    "A mod changed a value a plugin set on "
                            + eventClass.getSimpleName()
                            + "; Eris re-applied it (ADR-031)");
        } else {
            count[0]++;
        }
    }

    /**
     * Notes that a mod answered a plugin's value edit with its own veto (a zeroed damage amount),
     * which stands: one FINE line the first time per class and a counter.
     */
    public static void modVeto(Class<?> eventClass, String what) {
        long[] count = MOD_VETOED.get(eventClass);
        if (count == null) {
            MOD_VETOED.put(eventClass, new long[] {1});
            fineSink.accept(
                    "A mod vetoed a value a plugin set on "
                            + eventClass.getSimpleName()
                            + " ("
                            + what
                            + "); the mod's veto stands (ADR-031)");
        } else {
            count[0]++;
        }
    }

    /** The shutdown summary line of the value re-applications, or {@code null} when none. */
    static String valueSummary() {
        if (VALUE_UNDONE.isEmpty()) {
            return null;
        }
        StringBuilder text =
                new StringBuilder("Plugin value edits re-applied over a mod (ADR-031):");
        VALUE_UNDONE.entrySet().stream()
                .sorted(Map.Entry.comparingByKey(java.util.Comparator.comparing(Class::getName)))
                .forEach(e ->
                        text.append(' ')
                                .append(e.getKey().getSimpleName())
                                .append('=')
                                .append(e.getValue()[0]));
        return text.toString();
    }

    /** How many times a value edit on {@code eventClass} was re-applied, for tests. */
    static long valueUndoneCount(Class<?> eventClass) {
        long[] count = VALUE_UNDONE.get(eventClass);
        return count == null ? 0 : count[0];
    }

    /** How many times a mod veto of a value edit on {@code eventClass} stood, for tests. */
    static long modVetoCount(Class<?> eventClass) {
        long[] count = MOD_VETOED.get(eventClass);
        return count == null ? 0 : count[0];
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
        String values = valueSummary();
        if (values != null) {
            fineSink.accept(values);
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
        java.util.Arrays.fill(VALUE, null);
        takenValue = null;
        pending = 0;
        next = 0;
        UNDONE.clear();
        VALUE_UNDONE.clear();
        MOD_VETOED.clear();
    }
}
