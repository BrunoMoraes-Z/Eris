// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/** A note block is about to play. Main thread; a handler must not retain the instance. */
public final class NotePlay {

    private final BlockRef block;
    private String instrument;
    private int note;
    private boolean cancelled;

    public NotePlay(BlockRef block, String instrument, int note) {
        this.block = Objects.requireNonNull(block, "block");
        this.instrument = Objects.requireNonNull(instrument, "instrument");
        this.note = note;
    }

    public BlockRef block() {
        return block;
    }

    /**
     * The serialized name of the game's {@code NoteBlockInstrument}, such as {@code harp}. A value
     * with no Bukkit constant means the event is not fired; a written value the platform does not
     * know leaves the game's value.
     */
    public String instrument() {
        return instrument;
    }

    public void instrument(String instrument) {
        this.instrument = Objects.requireNonNull(instrument, "instrument");
    }

    public int note() {
        return note;
    }

    /** Setting the current value changes nothing. Kept within 0 and 24. */
    public void note(int note) {
        if (note != this.note) {
            this.note = Math.min(24, Math.max(0, note));
        }
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
