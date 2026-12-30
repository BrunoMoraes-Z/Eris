// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.BlockRef;
import dev.brms.eris.bridge.EntityLeash;
import dev.brms.eris.bridge.EntityUnleash;
import dev.brms.eris.bridge.SignOpen;
import io.papermc.paper.event.player.PlayerOpenSignEvent;
import org.bukkit.block.Sign;
import org.bukkit.block.sign.Side;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityUnleashEvent;
import org.bukkit.event.entity.PlayerLeashEntityEvent;
import org.bukkit.event.player.PlayerSignOpenEvent;
import org.bukkit.event.player.PlayerUnleashEntityEvent;
import org.bukkit.inventory.EquipmentSlot;

/**
 * The sign editor and leash events (ADR-071 track B1). Each handler checks for a listener before it
 * builds anything.
 */
final class SignLeashEvents {

    private final ErisServer server;
    private final ErisPluginManager manager;

    SignLeashEvents(ErisServer server, ErisPluginManager manager) {
        this.server = server;
        this.manager = manager;
    }

    /** The sign at {@code at}, or null when there is none. */
    static Sign sign(ErisServer server, BlockRef at) {
        ErisWorld world = server.objects().worldByKey(at.worldKey());
        if (world == null) {
            return null;
        }
        return world.getBlockAt(at.pos().x(), at.pos().y(), at.pos().z()).getState()
                        instanceof Sign sign
                ? sign
                : null;
    }

    /** Paper's event first, then Bukkit's if the first let it pass. */
    @SuppressWarnings("removal") // PlayerSignOpenEvent, which plugins still listen to
    void onOpen(SignOpen open) {
        boolean paper = manager.hasListeners(PlayerOpenSignEvent.class);
        boolean bukkit = manager.hasListeners(PlayerSignOpenEvent.class);
        if (!paper && !bukkit) {
            return;
        }
        Sign sign = sign(server, open.block());
        if (sign == null) {
            return;
        }
        Player player = server.objects().player(open.player());
        Side side = open.front() ? Side.FRONT : Side.BACK;
        if (paper) {
            PlayerOpenSignEvent event =
                    new PlayerOpenSignEvent(
                            player,
                            sign,
                            side,
                            PlayerOpenSignEvent.Cause.valueOf(open.cause().name()));
            manager.callEvent(event);
            if (event.isCancelled()) {
                open.cancelled(true);
                return;
            }
        }
        if (bukkit) {
            PlayerSignOpenEvent event =
                    new PlayerSignOpenEvent(
                            player,
                            sign,
                            side,
                            PlayerSignOpenEvent.Cause.valueOf(open.cause().name()));
            manager.callEvent(event);
            open.cancelled(event.isCancelled());
        }
    }

    void onLeash(EntityLeash leash) {
        if (!manager.hasListeners(PlayerLeashEntityEvent.class)) {
            return;
        }
        PlayerLeashEntityEvent event =
                new PlayerLeashEntityEvent(
                        server.objects().entity(leash.entity()),
                        server.objects().entity(leash.holder()),
                        server.objects().player(leash.player()),
                        hand(leash.offHand()));
        manager.callEvent(event);
        leash.cancelled(event.isCancelled());
    }

    /** One handler list: a player's unleash is the subclass. */
    void onUnleash(EntityUnleash unleash) {
        if (!manager.hasListeners(EntityUnleashEvent.class)) {
            return;
        }
        EntityUnleashEvent event =
                unleash.player().isPresent()
                        ? new PlayerUnleashEntityEvent(
                                server.objects().entity(unleash.entity()),
                                server.objects().player(unleash.player().get()),
                                hand(unleash.offHand()),
                                unleash.dropLeash())
                        : new EntityUnleashEvent(
                                server.objects().entity(unleash.entity()),
                                EntityUnleashEvent.UnleashReason.valueOf(unleash.reason().name()),
                                unleash.dropLeash());
        manager.callEvent(event);
        unleash.dropLeash(event.isDropLeash());
        unleash.cancelled(event.isCancelled());
    }

    private static EquipmentSlot hand(boolean offHand) {
        return offHand ? EquipmentSlot.OFF_HAND : EquipmentSlot.HAND;
    }
}
