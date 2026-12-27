// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.LecternTake;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerTakeLecternBookEvent;

/** {@code PlayerTakeLecternBookEvent} from the lectern hook (ADR-062). */
final class LecternEvents {

    private final ErisServer server;
    private final ErisPluginManager manager;

    LecternEvents(ErisServer server, ErisPluginManager manager) {
        this.server = server;
        this.manager = manager;
    }

    void onTake(LecternTake hook) {
        if (!manager.hasListeners(PlayerTakeLecternBookEvent.class)) {
            return;
        }
        Player player = (Player) server.objects().entity(hook.player());
        ErisWorld world = server.objects().worldByKey(hook.lectern().worldKey());
        if (world == null) {
            return;
        }
        ErisBlock block =
                (ErisBlock)
                        world.getBlockAt(
                                hook.lectern().pos().x(),
                                hook.lectern().pos().y(),
                                hook.lectern().pos().z());
        ErisBlockData data = (ErisBlockData) block.getBlockData();
        ErisLectern state =
                new ErisLectern(block, data, true, StateData.capture(block, data.blockKey(), true))
                        .holding(server.items().stack(hook.book()));
        PlayerTakeLecternBookEvent event = new PlayerTakeLecternBookEvent(player, state);
        manager.callEvent(event);
        if (event.isCancelled()) {
            hook.cancelled(true);
        }
    }
}
