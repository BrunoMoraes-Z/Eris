// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * What an {@code AbstractHorse} has beyond a living entity (Bukkit {@code AbstractHorse}, ADR-057
 * section 8), a mod's horse included. Owner and tamed state are on {@link EntityBridge}. It stands
 * for the entity, not for one game object: every call resolves the live horse as {@link
 * EntityBridge} does. Once the horse is gone a read answers 0 or {@code false} and a write does
 * nothing, except through {@link #inventory()}.
 */
public interface HorseBridge {

    /** The nearest vanilla class of the horse; one that extends none of the others is a HORSE. */
    enum Breed {
        HORSE,
        DONKEY,
        MULE,
        ZOMBIE_HORSE,
        SKELETON_HORSE,
        /** A llama or a trader llama. */
        LLAMA,
        CAMEL
    }

    /**
     * The nearest vanilla class, for Bukkit's deprecated {@code getVariant}. Immutable per game
     * class, so it also answers for a horse that is gone. Another chested horse is a DONKEY.
     */
    @AnyThread
    Breed breed();

    /** The temper ({@code AbstractHorse#getTemper}, Bukkit's domestication; racy snapshot). */
    @AnyThread
    int domestication();

    /** Sets the temper as given; the binding checks it against {@link #maxDomestication()}. */
    @MainThread
    void setDomestication(int temper);

    /**
     * The temper at which the horse is surely tamed ({@code AbstractHorse#getMaxTemper}, racy
     * snapshot): what the game uses now, so 30 for a llama until it is set.
     */
    @AnyThread
    int maxDomestication();

    /**
     * Sets the maximum temper of this horse. Saved with the entity as on Paper ({@code
     * Bukkit.MaxDomestication}) and applied only while plugins run. A mod's horse with a {@code
     * getMaxTemper} of its own ignores it, and {@link #maxDomestication()} shows that. 0 or less is
     * ignored; the binding throws first, as Paper.
     */
    @MainThread
    void setMaxDomestication(int max);

    /**
     * The value of the jump strength attribute with its modifiers, 0 when the horse lacks the
     * attribute (racy snapshot, like {@link LivingEntityBridge#maxHealth()}).
     */
    @AnyThread
    double jumpStrength();

    /** Sets the base value of the jump strength attribute; a no-op when the horse lacks it. */
    @MainThread
    void setJumpStrength(double strength);

    /**
     * Whether the horse grazes ({@code AbstractHorse#isEating}, racy snapshot). Bukkit names it
     * twice: {@code isEatingGrass} and {@code isEatingHaystack}.
     */
    @AnyThread
    boolean grazing();

    /** Sets {@link #grazing()} ({@code AbstractHorse#setEating}). */
    @MainThread
    void setGrazing(boolean grazing);

    /** Whether the horse rears ({@code AbstractHorse#isStanding}, racy snapshot). */
    @AnyThread
    boolean rearing();

    /**
     * Sets the rearing flag alone, as Paper's {@code setForceStanding}: unlike the game's {@code
     * setStanding} it does not stop the grazing, and nothing ends it but another call or the game.
     */
    @MainThread
    void setRearing(boolean rearing);

    /** Whether the mouth is open (Bukkit's {@code isEating}, racy snapshot). */
    @AnyThread
    boolean mouthOpen();

    /** Sets the open-mouth flag alone (Bukkit's {@code setEating}). */
    @MainThread
    void setMouthOpen(boolean open);

    /**
     * The horse's inventory in Paper's layout: slot 0 the saddle, slot 1 the body armour, slot 2
     * and up the chest (slot 1 and up of the game's container). Its size is one more than the
     * container's. The platform builds this view; the binding adds nothing to the numbering.
     *
     * <p>The view stands for the horse, never for a container. The game replaces the container of a
     * living horse and copies its stacks (a chest is put on, the entity loads), so <em>every</em>
     * operation asks the live horse for its container and armour slot again. A view that kept the
     * old container would duplicate what is taken from it and lose what is put in. Hence also:
     *
     * <ul>
     *   <li>Two views are equal exactly when they are of the same horse (UUID). The top container
     *       of the game's horse screen is this same view, in events and in {@code OpenView}.
     *   <li>{@link InventoryBridge#holderEntity} is the horse, and {@link InventoryBridge#viewers}
     *       are the players whose menu shows the horse's current container. {@link
     *       InventoryBridge#nativeHandle} is that container, without the armour slot.
     *   <li>When the horse is gone the size is 0, reads are empty and {@link InventoryBridge#clear}
     *       does nothing, but {@link InventoryBridge#set} throws {@link IllegalStateException}: a
     *       write that is silently dropped loses the item.
     *   <li>While the horse is dead but still there it can be read and emptied, but {@link
     *       InventoryBridge#set} throws for a stack that is not empty: the game has dropped the
     *       contents already and nothing drops what is added later.
     *   <li>A {@link LiveStack} taken before the container was replaced keeps standing for the old
     *       stack object, which no slot holds any more, so a write through it reaches no slot.
     * </ul>
     */
    @MainThread
    InventoryBridge inventory();
}
