// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * What an armour stand has beyond a living entity (Bukkit {@code ArmorStand},
 * ADR-072 Amendment A), a mod's subclass included. Like {@link RaiderBridge} it stands for the
 * entity. A read answers from the game object, also when the entity is dead or removed, and never
 * with a made-up value; a write to one that is gone does nothing.
 * Its items are {@link LivingEntityBridge#equipment}.
 */
public interface ArmorStandBridge {

    /** The on/off states the game saves with a stand. */
    enum Flag {
        /** The stand itself is drawn; its items are in any case. */
        VISIBLE,
        /** It has no box: it cannot be clicked, hit or pushed. */
        MARKER,
        SMALL,
        ARMS,
        BASE_PLATE
    }

    /** The parts that turn. */
    enum Part {
        HEAD,
        BODY,
        LEFT_ARM,
        RIGHT_ARM,
        LEFT_LEG,
        RIGHT_LEG
    }

    /** A state (racy snapshot). */
    @AnyThread
    boolean flag(Flag flag);

    /**
     * Sets a state through the game's own setter. {@link Flag#VISIBLE} is the stand's own and is
     * saved by the game; it is not the mark of {@link EntityBridge#setInvisible}.
     */
    @MainThread
    void setFlag(Flag flag, boolean on);

    /** How a part is turned about its three axes, in degrees as the game keeps them. */
    @AnyThread
    Vec3d pose(Part part);

    @MainThread
    void setPose(Part part, Vec3d degrees);

    /**
     * What players may not do with the slots, as the game saves it ({@code DisabledSlots}). A slot
     * has the number 0 main hand, 1 feet, 2 legs, 3 chest, 4 head, 5 off hand. Bit {@code n}
     * disables the slot, bit {@code n + 8} forbids to take or replace, bit {@code n + 16} forbids
     * to put into the empty one (racy snapshot).
     */
    @AnyThread
    int slotLocks();

    @MainThread
    void setSlotLocks(int locks);
}
