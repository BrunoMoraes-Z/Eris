// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.BedEnter;
import dev.brms.eris.bridge.BedLeave;
import dev.brms.eris.bridge.BlockRef;
import dev.brms.eris.bridge.ItemConsume;
import dev.brms.eris.bridge.Tri;
import java.util.Optional;
import org.bukkit.block.Block;
import org.bukkit.event.Event;
import org.bukkit.event.player.PlayerBedEnterEvent;
import org.bukkit.event.player.PlayerBedLeaveEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

/**
 * The Bukkit events behind the consume and bed hooks (ADR-043 sections 4 and 5). Each handler
 * checks for a listener before it builds anything, and writes back only what a plugin changed. The
 * constructor arguments are those of Paper build 133 (verified with {@code javap}).
 */
final class PlayerActionEvents {

    private final ErisServer server;
    private final ErisPluginManager manager;

    PlayerActionEvents(ErisServer server, ErisPluginManager manager) {
        this.server = server;
        this.manager = manager;
    }

    void onConsume(ItemConsume hook) {
        if (!manager.hasListeners(PlayerItemConsumeEvent.class)) {
            return;
        }
        ItemStack original = server.items().stack(hook.item());
        PlayerItemConsumeEvent event =
                new PlayerItemConsumeEvent(
                        server.objects().player(hook.player()),
                        server.items().stack(hook.item()),
                        hook.offHand() ? EquipmentSlot.OFF_HAND : EquipmentSlot.HAND);
        manager.callEvent(event);
        if (event.isCancelled()) {
            hook.cancelled(true);
            return;
        }
        // As Paper: only a stack that is not equal to the one used is another stack.
        ItemStack now = event.getItem();
        if (!original.equals(now)) {
            hook.item(server.items().snapshotOf(now));
        }
        ItemStack replacement = event.getReplacement();
        if (replacement != null) {
            hook.replacement(Optional.of(server.items().snapshotOf(replacement)));
        }
    }

    void onBedEnter(BedEnter hook) {
        if (!manager.hasListeners(PlayerBedEnterEvent.class)) {
            return;
        }
        Block bed = block(hook.bed());
        if (bed == null) {
            return;
        }
        PlayerBedEnterEvent event =
                new PlayerBedEnterEvent(
                        server.objects().player(hook.player()),
                        bed,
                        PlayerBedEnterEvent.BedEnterResult.valueOf(hook.result().name()));
        manager.callEvent(event);
        Event.Result use = event.useBed();
        if (use == Event.Result.ALLOW) {
            hook.use(Tri.TRUE);
        } else if (use == Event.Result.DENY) {
            hook.use(Tri.FALSE);
        }
    }

    void onBedLeave(BedLeave hook) {
        if (!manager.hasListeners(PlayerBedLeaveEvent.class)) {
            return;
        }
        Block bed = block(hook.bed());
        if (bed == null) {
            return;
        }
        PlayerBedLeaveEvent event =
                new PlayerBedLeaveEvent(server.objects().player(hook.player()), bed, true);
        manager.callEvent(event);
        if (event.isCancelled()) {
            hook.cancelled(true);
        }
    }

    private Block block(BlockRef ref) {
        ErisWorld world = server.objects().worldByKey(ref.worldKey());
        return world == null ? null : world.getBlockAt(ref.pos().x(), ref.pos().y(), ref.pos().z());
    }
}
