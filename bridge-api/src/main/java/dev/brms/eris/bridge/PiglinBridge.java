// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * What a piglin or a piglin brute has beyond a mob (Bukkit {@code PiglinAbstract} and {@code
 * Piglin}, ADR-071 "Mob data"), a mod's subclass included. Like {@link RaiderBridge} it stands for
 * the entity. A read also answers for one that is dead or removed while its game object exists;
 * after that it is {@code false} or 0. A write to one that is gone does nothing.
 *
 * <p>Baby and adult are {@link LivingEntityBridge#age()}, the inventory is {@link
 * LivingEntityBridge#carriedInventory()}. A brute never hunts, dances or loads a crossbow: those
 * reads are {@code false} and the writes do nothing.
 */
public interface PiglinBridge {

    /** Whether the piglin never turns into a zombified one (racy snapshot). */
    @AnyThread
    boolean immuneToZombification();

    @MainThread
    void setImmuneToZombification(boolean immune);

    /**
     * Whether the piglin is turning now: it is not immune, has AI and is in a dimension that is not
     * safe for piglins (racy snapshot).
     */
    @AnyThread
    boolean converting();

    /**
     * The ticks the piglin has been turning; the game turns it above 300 (racy snapshot). It counts
     * up. 0 when it is not {@link #converting()}.
     */
    @AnyThread
    int conversionTicks();

    /**
     * Sets {@link #conversionTicks()} as given and nothing else. Paper's rule that a negative value
     * also takes the immunity away is the binding's.
     */
    @MainThread
    void setConversionTicks(int ticks);

    /** Whether the piglin may hunt hoglins (racy snapshot). */
    @AnyThread
    boolean canHunt();

    /** Sets {@link #canHunt()}. */
    @MainThread
    void setCanHunt(boolean hunt);

    /** Whether the piglin is loading its crossbow (racy snapshot). */
    @AnyThread
    boolean chargingCrossbow();

    @MainThread
    void setChargingCrossbow(boolean charging);

    /** Whether the piglin dances, as the clients see it (racy snapshot). */
    @AnyThread
    boolean dancing();

    /**
     * Makes the piglin dance where it stands, or stop.
     *
     * @param ticks how long; 0 stops it, a negative value is without an end. The piglin's next tick
     *     shows it in {@link #dancing()}
     */
    @MainThread
    void setDancing(long ticks);
}
