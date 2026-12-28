// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import dev.brms.eris.bridge.BorderCenter;
import dev.brms.eris.bridge.BorderSize;
import net.minecraft.world.level.border.WorldBorder;

/**
 * Entry of the world border Mixin into the bridge (ADR-070 track W), and the guards that make one
 * change one question. The overworld's border repeats a change on the other dimensions from inside
 * the method that made it, so while a change is applied nothing nested in it is asked about. A
 * border does not know its world, so the handler finds it by identity.
 *
 * <p>The guards are written by the thread that changes a border, which on a server is the server
 * thread; the handler refuses every other thread.
 */
public final class BorderMixinSupport {

    /** What the Mixin calls; implemented by the bridge's border hooks. None of them throws. */
    public interface Handler {
        /** Null when nobody was asked. */
        BorderCenter center(WorldBorder border, double x, double z);

        /** Null when nobody was asked. */
        BorderSize size(WorldBorder border, boolean moving, double from, double to, long millis);

        /** A moving border stopped. */
        void finished(WorldBorder border, double from, double to, double millis);
    }

    private static volatile Handler handler;

    /** The borders whose listeners are being told of a change; above 0 nothing is asked. */
    private static int applying;

    /** Above 0 while a world loads the settings of its border. */
    private static int loading;

    private static WorldBorder askingCenter;
    private static WorldBorder askingSize;

    private BorderMixinSupport() {}

    public static Handler handler() {
        return handler;
    }

    public static void set(Handler next) {
        handler = next;
    }

    /** Switches off what {@code held} still holds; a newer handler stays. */
    public static void clear(Handler held) {
        if (handler == held) {
            handler = null;
        }
    }

    /** Whether a change made now repeats one that is being applied. */
    public static boolean applying() {
        return applying > 0;
    }

    public static void enterApply() {
        applying++;
    }

    public static void exitApply() {
        applying--;
    }

    public static void enterLoad() {
        loading++;
    }

    public static void exitLoad() {
        loading--;
    }

    /** Asks about a new center; null when this change is not asked about. */
    public static BorderCenter askCenter(WorldBorder border, double x, double z) {
        Handler current = handler;
        if (current == null || applying > 0 || loading > 0 || askingCenter == border) {
            return null;
        }
        WorldBorder outer = askingCenter;
        askingCenter = border;
        try {
            return current.center(border, x, z);
        } finally {
            askingCenter = outer;
        }
    }

    /** Asks about a new size; null when this change is not asked about. */
    public static BorderSize askSize(
            WorldBorder border, boolean moving, double from, double to, long millis) {
        Handler current = handler;
        if (current == null || applying > 0 || loading > 0 || askingSize == border) {
            return null;
        }
        WorldBorder outer = askingSize;
        askingSize = border;
        try {
            return current.size(border, moving, from, to, millis);
        } finally {
            askingSize = outer;
        }
    }

    public static void finished(WorldBorder border, double from, double to, double millis) {
        Handler current = handler;
        if (current != null) {
            current.finished(border, from, to, millis);
        }
    }
}
