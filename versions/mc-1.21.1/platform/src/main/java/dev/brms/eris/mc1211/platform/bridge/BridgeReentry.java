// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

/**
 * Re-entrancy guard of the bridge listeners (ADR-028 section 7): a main-thread identity stack of
 * {@code (hook kind, subject)} keys. A plugin that writes through the API from inside its own
 * listener makes the game fire the same NeoForge event again for the same subject; the nested
 * bridge listener must not run the plugins a second time (mods still see the nested event and the
 * game applies its result). A different subject or kind is a legitimate cascade and is not
 * suppressed, but the stack is capped so a ping-pong between two subjects cannot recurse forever.
 *
 * <p>Main thread only: the hooks that use it already require the server thread, so the fields are
 * plain. The subject is compared by identity (an entity, a level) plus a {@code long} (a packed
 * block position, or 0).
 */
final class BridgeReentry {

    /** The hook kinds that are guarded. */
    enum Kind {
        BLOCK_BREAK("block.break"),
        BLOCK_PLACE("block.place"),
        ENTITY_DAMAGE("entity.damage"),
        ENTITY_TARGET("entity.target"),
        BLOCK_DESTROY("block.destroy");

        private final String hook;

        Kind(String hook) {
            this.hook = hook;
        }
    }

    /** Depth cap over all kinds but breaks (ADR-028 section 7). */
    static final int MAX_DEPTH = 8;

    /**
     * Depth cap of breaks, counted apart (ADR-072): a plugin that mines a tree or a vein calls
     * {@code breakBlock} from its own break handler, once per block.
     */
    static final int MAX_BREAK_DEPTH = 64;

    private static final System.Logger LOGGER = System.getLogger("eris.bridge.reentry");
    private static final Kind[] KINDS = new Kind[MAX_DEPTH + MAX_BREAK_DEPTH];
    private static final Object[] SUBJECTS = new Object[MAX_DEPTH + MAX_BREAK_DEPTH];
    private static final long[] POSITIONS = new long[MAX_DEPTH + MAX_BREAK_DEPTH];
    private static final boolean[] WARNED = new boolean[Kind.values().length];
    private static int depth;
    // How many of the entries are breaks.
    private static int breaks;

    /** Receives the WARN text; replaced only by tests, on the main thread. */
    static java.util.function.Consumer<String> warnSink =
            message -> LOGGER.log(System.Logger.Level.WARNING, message);

    private BridgeReentry() {}

    /**
     * Pushes the key. Returns false, and pushes nothing, when the same key is already on the stack
     * or the cap of its kind is reached: the caller then returns without firing plugins and must
     * not call {@link #exit}. Returns true otherwise; the caller must call {@link #exit()} in a
     * {@code finally}.
     */
    static boolean enter(Kind kind, Object subject, long position) {
        for (int i = 0; i < depth; i++) {
            if (KINDS[i] == kind && SUBJECTS[i] == subject && POSITIONS[i] == position) {
                return false;
            }
        }
        if (full(kind)) {
            if (!WARNED[kind.ordinal()]) {
                WARNED[kind.ordinal()] = true;
                warnSink.accept("Bridge re-entry limit reached for " + kind.hook);
            }
            return false;
        }
        KINDS[depth] = kind;
        SUBJECTS[depth] = subject;
        POSITIONS[depth] = position;
        depth++;
        if (kind == Kind.BLOCK_BREAK) {
            breaks++;
        }
        return true;
    }

    /** Whether the key is on the stack: its listener is running. */
    static boolean holds(Kind kind, Object subject, long position) {
        for (int i = 0; i < depth; i++) {
            if (KINDS[i] == kind && SUBJECTS[i] == subject && POSITIONS[i] == position) {
                return true;
            }
        }
        return false;
    }

    /** Whether {@link #enter} of this kind would find no room. */
    static boolean full(Kind kind) {
        return kind == Kind.BLOCK_BREAK ? breaks >= MAX_BREAK_DEPTH : depth - breaks >= MAX_DEPTH;
    }

    static void exit() {
        if (depth > 0) {
            depth--;
            SUBJECTS[depth] = null;
            if (KINDS[depth] == Kind.BLOCK_BREAK) {
                breaks--;
            }
        }
    }

    /** Clears the depth and the WARN once-flags; called when the bridge closes. */
    static void reset() {
        java.util.Arrays.fill(SUBJECTS, null);
        java.util.Arrays.fill(WARNED, false);
        depth = 0;
        breaks = 0;
    }

    /** The current depth, for tests. */
    static int depth() {
        return depth;
    }
}
