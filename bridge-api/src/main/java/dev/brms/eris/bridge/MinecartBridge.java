// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * What a minecart has beyond an entity (Bukkit {@code Minecart}, ADR-057 section 8), a mod's cart
 * included. It stands for the entity, not for one game object: every call resolves the live cart as
 * {@link EntityBridge} does. Once the cart is gone a read answers the default named here (0, or the
 * plain cart's value) and a write does nothing.
 *
 * <p>The four movement settings are Paper's fields, which NeoForge does not have. The platform
 * keeps them on the cart, apart from NeoForge's own settable limits (rail speed cap, air speeds,
 * air drag), because mods write and restore those. A setting nobody changed has no effect. They are
 * not saved, so they end with the game object (chunk unload, dimension change), as on Paper. A cart
 * whose class replaces the movement method a setting belongs to ignores that setting: on Paper the
 * furnace cart does so for the speed and the chest and hopper carts for {@link #slowWhenEmpty}. The
 * read still answers what was set.
 */
public interface MinecartBridge {

    /** The accumulated damage; the game breaks the cart above 40 (racy snapshot). */
    @AnyThread
    double damage();

    /** Sets the damage as given. It breaks nothing by itself: the next hit does. */
    @MainThread
    void setDamage(double damage);

    /**
     * The speed limit on a normal dry rail in blocks per tick, 0.4 until it is set (racy snapshot).
     * This is the setting, as on Paper, not the limit at the cart's position.
     */
    @AnyThread
    double maxSpeed();

    /**
     * Sets {@link #maxSpeed()}. The platform scales the limit of the rail, or of the ground and
     * air, by {@code speed / 0.4}: exactly Paper's result on vanilla rails, wet or dry, while a
     * mod's faster rail stays faster. On rails the cart's own cap still applies after it (1.2 by
     * default, or what a mod set), which Paper does not have. A negative or non-finite value is
     * ignored.
     */
    @MainThread
    void setMaxSpeed(double speed);

    /** Whether an empty cart slows down faster than a ridden one, {@code true} until set. */
    @AnyThread
    boolean slowWhenEmpty();

    /** Sets {@link #slowWhenEmpty()}. */
    @MainThread
    void setSlowWhenEmpty(boolean slow);

    /** The velocity factor per tick in the air, 0.95 on each axis until set (racy snapshot). */
    @AnyThread
    Vec3d flyingVelocityMod();

    /**
     * Sets {@link #flyingVelocityMod()}. It acts only while NeoForge's air drag of the cart has its
     * default value: a mod that changed the drag, to launch a cart for example, keeps its flight.
     */
    @MainThread
    void setFlyingVelocityMod(Vec3d factor);

    /** The velocity factor per tick on the ground off rails, 0.5 on each axis until set. */
    @AnyThread
    Vec3d derailedVelocityMod();

    /** Sets {@link #derailedVelocityMod()}. */
    @MainThread
    void setDerailedVelocityMod(Vec3d factor);

    /**
     * The block shown in the cart, in the string form of {@link BlockTypeInfo}: the custom one, or
     * the default of the cart's class ({@code minecraft:air} for a plain cart and when gone).
     */
    @AnyThread
    String displayBlock();

    /**
     * Shows a block in the cart. {@code null} goes back to the default of the class as Paper does
     * it: air is stored first and the custom display is then switched off, so a later {@link
     * #setDisplayOffset} shows an empty cart.
     *
     * @throws IllegalArgumentException when the state is invalid; nothing changes then
     */
    @MainThread
    void setDisplayBlock(String state);

    /** The height of the shown block in sixteenths of a block (racy snapshot). */
    @AnyThread
    int displayOffset();

    /** Sets {@link #displayOffset()}. It switches the custom display on, as on Paper. */
    @MainThread
    void setDisplayOffset(int offset);

    /**
     * The key of the vanilla cart item for the cart's type ({@code
     * AbstractMinecart#getMinecartType}), as Paper's {@code getMinecartMaterial}: a mod's cart
     * answers the vanilla type it declares, and {@code minecraft:minecart} when it declares none.
     */
    @AnyThread
    String itemKey();

    // --- ADR-072 Amendment A -------------------------------------------------------------------

    /** Whether a hopper minecart takes items in; {@code false} for any other cart. */
    @AnyThread
    default boolean hopperEnabled() {
        return false;
    }

    /** Sets {@link #hopperEnabled()}; an activator rail sets it again. */
    @MainThread
    default void setHopperEnabled(boolean enabled) {}

    /** The ticks until a TNT minecart explodes; -1 when it is not lit and for any other cart. */
    @AnyThread
    default int fuse() {
        return -1;
    }

    /** Sets {@link #fuse()}; -1 puts it out. */
    @MainThread
    default void setFuse(int ticks) {}

    /** Lights a TNT minecart as an activator rail does, with the sound of it. */
    @MainThread
    default void ignite() {}

    /**
     * Lets a TNT minecart explode now, through the game.
     *
     * @param speedSquared what the game takes the power from; less than 0 for the speed it has
     */
    @MainThread
    default void explode(double speedSquared) {}
}
