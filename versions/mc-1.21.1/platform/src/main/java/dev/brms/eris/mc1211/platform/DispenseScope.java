// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/**
 * The state of one dispatched {@code BlockDispenseEvent} while its behaviour runs (ADR-027 section
 * 6). Main thread only: a dispense is a block tick, so the fields are plain statics with no
 * synchronisation. The depth flag is Paper's {@code DispenserBlock.eventFired}: while it is above
 * zero a nested dispense (a re-dispatched item, a mod behaviour that dispenses again) does not post
 * the event a second time, so an item change fires exactly one event. The item and velocity are
 * what a plugin edited; the projectile Mixin consumes them.
 */
public final class DispenseScope {

    private static int depth;
    private static ItemStack item;
    private static Vec3 velocity;
    private static int redispatch;

    private DispenseScope() {}

    /** Whether an event is being handled, so a nested dispense must not fire another. */
    public static boolean active() {
        return depth > 0;
    }

    static void enter(ItemStack editedItem, Vec3 editedVelocity) {
        depth++;
        item = editedItem;
        velocity = editedVelocity;
    }

    /**
     * Whether an edited item is being dispensed by its own behaviour, which asks nothing again
     * (Paper's {@code eventFired}; ADR-071 I5, the armour event).
     */
    static boolean redispatching() {
        return redispatch > 0;
    }

    static void enterRedispatch() {
        redispatch++;
        enter(null, null);
    }

    static void exitRedispatch() {
        exit();
        redispatch--;
    }

    static void exit() {
        if (--depth <= 0) {
            depth = 0;
            item = null;
            velocity = null;
        }
    }

    /** The stack the plugin edited (same type as the dispensed one), or null. */
    public static ItemStack item() {
        return item;
    }

    /** The velocity the plugin set, or null. */
    public static Vec3 velocity() {
        return velocity;
    }
}
