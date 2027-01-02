// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.common.util.FakePlayer;

/**
 * A spawn a plugin refused, as the item that asked for it must see it. Paper's {@code
 * addFreshEntity} answers {@code false} and its {@code EntityType#spawn} {@code null} for such a
 * spawn, and the items listed by the {@code *RefusalMixin}s keep their stack then. NeoForge's game
 * code ignores a cancelled join and uses the item up, which the game without plugins keeps doing:
 * only a plugin's cancel marks the entity, never a mod's.
 */
public final class PluginSpawnRefusal {

    // One flag per owner, so that neither switches off what the other armed. Guarded by the class.
    private static boolean spawnListened;
    private static boolean shotListened;
    private static volatile boolean armed;

    private PluginSpawnRefusal() {}

    /** Whether a plugin listens for spawns or shots, so that a projectile can be refused at all. */
    public static boolean armed() {
        return armed;
    }

    /** Whether a plugin listens for spawns (the {@code entity.spawn} hook). */
    public static synchronized void armed(boolean listening) {
        spawnListened = listening;
        update();
    }

    /** Whether a plugin listens for shots (ADR-065), which can refuse an arrow too. */
    public static synchronized void armedForShots(boolean listening) {
        shotListened = listening;
        update();
    }

    private static void update() {
        armed = spawnListened || shotListened;
        if (!armed) {
            AmmoRefund.forget();
        }
    }

    /** Records that a plugin cancelled the join of {@code entity}. */
    public static void mark(Entity entity) {
        ((PluginRefusable) entity).eris$pluginRefused(true);
    }

    /** Records that a plugin's handler removed {@code entity} instead of cancelling its join. */
    public static void markRemoved(Entity entity) {
        mark(entity);
        ((PluginRefusable) entity).eris$pluginRemoved(true);
    }

    /** Whether {@link #markRemoved} refused the join, not a cancel. */
    public static boolean removedOnly(Entity entity) {
        return refused(entity) && ((PluginRefusable) entity).eris$pluginRemoved();
    }

    /** Whether a plugin refused the join of {@code entity} and it did not join anyway. */
    public static boolean refused(Entity entity) {
        return entity != null
                && ((PluginRefusable) entity).eris$pluginRefused()
                && !entity.isAddedToLevel();
    }

    /**
     * Sends a real player its inventory again: the client predicted the used item. Never throws, so
     * that it cannot undo the refusal it follows.
     */
    public static void resync(Player player) {
        if (player instanceof ServerPlayer real
                && !(player instanceof FakePlayer)
                && real.connection != null) {
            try {
                real.containerMenu.sendAllDataToRemote();
            } catch (RuntimeException e) {
                // The refusal stands even if the client cannot be told (a mod's menu).
                System.getLogger("eris")
                        .log(System.Logger.Level.WARNING, "Could not resend an inventory: " + e);
            }
        }
    }

    /**
     * Whether a handler kicked or killed the player, so that the use of an item must end there.
     * Only to refuse a launch or a shot: {@code hasDisconnected} is already true while a quit is
     * still being handled, so nothing else may hang on it. The answer to give is one that consumes
     * the click.
     */
    public static boolean gone(Player player) {
        return player instanceof ServerPlayer real && (real.hasDisconnected() || !real.isAlive());
    }
}
