// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import com.destroystokyo.paper.event.profile.ProfileWhitelistVerifyEvent;
import com.destroystokyo.paper.event.server.ServerTickEndEvent;
import com.destroystokyo.paper.event.server.ServerTickStartEvent;
import com.destroystokyo.paper.event.server.WhitelistToggleEvent;
import dev.brms.eris.bridge.Reloaded;
import dev.brms.eris.bridge.TickEnd;
import dev.brms.eris.bridge.TickStart;
import dev.brms.eris.bridge.WhitelistCheck;
import dev.brms.eris.bridge.WhitelistEntry;
import dev.brms.eris.bridge.WhitelistToggle;
import io.papermc.paper.event.server.ServerResourcesReloadedEvent;
import io.papermc.paper.event.server.WhitelistStateUpdateEvent;
import java.util.Objects;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;

/**
 * The Bukkit events of the server hooks (ADR-070). Each handler checks for a listener before it
 * builds anything.
 */
final class ServerEvents {

    private final ErisServer server;
    private final ErisPluginManager manager;

    ServerEvents(ErisServer server, ErisPluginManager manager) {
        this.server = server;
        this.manager = manager;
    }

    void onTickStart(TickStart tick) {
        if (manager.hasListeners(ServerTickStartEvent.class)) {
            manager.callEvent(new ServerTickStartEvent(tick.tick()));
        }
    }

    void onTickEnd(TickEnd tick) {
        if (manager.hasListeners(ServerTickEndEvent.class)) {
            manager.callEvent(new ServerTickEndEvent(tick.tick(), tick.millis(), tick.nanosLeft()));
        }
    }

    void onReloaded(Reloaded reload) {
        if (manager.hasListeners(ServerResourcesReloadedEvent.class)) {
            manager.callEvent(
                    new ServerResourcesReloadedEvent(
                            reload.byCommand()
                                    ? ServerResourcesReloadedEvent.Cause.COMMAND
                                    : ServerResourcesReloadedEvent.Cause.PLUGIN));
        }
    }

    void onWhitelistToggle(WhitelistToggle toggle) {
        if (manager.hasListeners(WhitelistToggleEvent.class)) {
            manager.callEvent(new WhitelistToggleEvent(toggle.enabled()));
        }
    }

    void onWhitelistEntry(WhitelistEntry entry) {
        if (!manager.hasListeners(WhitelistStateUpdateEvent.class)) {
            return;
        }
        WhitelistStateUpdateEvent event =
                new WhitelistStateUpdateEvent(
                        server.objects().profile(entry.profile()),
                        entry.added()
                                ? WhitelistStateUpdateEvent.WhitelistStatus.ADDED
                                : WhitelistStateUpdateEvent.WhitelistStatus.REMOVED);
        manager.callEvent(event);
        entry.cancelled(event.isCancelled());
    }

    void onWhitelistCheck(WhitelistCheck check) {
        if (!manager.hasListeners(ProfileWhitelistVerifyEvent.class)) {
            return;
        }
        Component given = GsonComponentSerializer.gson().deserialize(check.messageJson());
        ProfileWhitelistVerifyEvent event =
                new ProfileWhitelistVerifyEvent(
                        server.objects().profile(check.profile()),
                        check.enabled(),
                        check.allowed(),
                        check.operator(),
                        given);
        manager.callEvent(event);
        check.allowed(event.isWhitelisted());
        Component message = event.kickMessage();
        if (!Objects.equals(message, given)) {
            check.messageJson(
                    message == null ? null : GsonComponentSerializer.gson().serialize(message));
        }
    }
}
