// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;
import java.util.function.IntSupplier;

/**
 * The game is about to destroy a block without a player mining it, for example a sign that lost its
 * support (ADR-067; Paper {@code BlockDestroyEvent}). The source is {@code Level#destroyBlock} of a
 * server world, whoever calls it, mods included; a block a player mines fires {@link BlockBreak}
 * instead. A block that is already air fires nothing. As in Paper's event, nobody is named as the
 * breaker.
 *
 * <p>When the caller asked for drops, a cancel leaves the block and its block entity untouched: no
 * effect, no drops, and the caller is told that nothing was destroyed. When it did not, a cancel
 * and a switch to drops are both ignored (ADR-067): such a caller, a wrench for example, usually
 * hands out the items itself, so either would double them. The effect still follows the handlers.
 *
 * <p>Not {@link Vetoable}: NeoForge has no event here. Main-thread confined: a handler must not
 * retain the instance.
 */
public final class BlockDestroy {

    private final BlockRef block;
    private final String state;
    private final String newState;
    private final IntSupplier expReader;
    private String effectState;
    private boolean playEffect = true;
    private boolean dropItems;
    private boolean expRead;
    private boolean expEdited;
    private int exp;
    private boolean cancelled;

    /**
     * @param state the state being destroyed, in the string form of {@link BlockTypeInfo}
     * @param newState what the block becomes: its own fluid, or air
     * @param dropItems whether the caller asked for drops
     * @param exp gives the experience the block would drop; called at most once, on the main
     *     thread, during the event
     */
    public BlockDestroy(
            BlockRef block, String state, String newState, boolean dropItems, IntSupplier exp) {
        this.block = Objects.requireNonNull(block, "block");
        this.state = Objects.requireNonNull(state, "state");
        this.newState = Objects.requireNonNull(newState, "newState");
        this.effectState = state;
        this.dropItems = dropItems;
        this.expReader = Objects.requireNonNull(exp, "exp");
    }

    public BlockRef block() {
        return block;
    }

    public String state() {
        return state;
    }

    /** What the block becomes; read-only, as on Paper. */
    public String newState() {
        return newState;
    }

    /** The state whose break particles and sound are played; {@link #state()} at first. */
    public String effectState() {
        return effectState;
    }

    public void effectState(String effectState) {
        this.effectState = Objects.requireNonNull(effectState, "effectState");
    }

    /** Whether the break effect plays; true at first, also for fire, which never plays one. */
    public boolean playEffect() {
        return playEffect;
    }

    public void playEffect(boolean playEffect) {
        this.playEffect = playEffect;
    }

    /**
     * Whether the block drops items and experience; at first what the caller asked for. A handler
     * may switch drops off; switching them on is ignored when the caller asked for none.
     */
    public boolean dropItems() {
        return dropItems;
    }

    public void dropItems(boolean dropItems) {
        this.dropItems = dropItems;
    }

    /** The experience to drop; it counts only if the block drops, see {@link #dropItems()}. */
    public int exp() {
        if (!expRead) {
            exp = expReader.getAsInt();
            expRead = true;
        }
        return exp;
    }

    public void exp(int exp) {
        this.exp = exp;
        this.expRead = true;
        this.expEdited = true;
    }

    /**
     * Whether {@link #exp(int)} was called. If not, the game rolls the amount itself when the block
     * drops, and it may differ from the one {@link #exp()} answered.
     */
    public boolean expEdited() {
        return expEdited;
    }

    /** Whether a handler refused the destroy; ignored when the caller asked for no drops. */
    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
