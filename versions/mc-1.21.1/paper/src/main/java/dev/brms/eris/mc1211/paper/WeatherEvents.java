// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.LightningStrike;
import dev.brms.eris.bridge.WeatherChange;
import org.bukkit.entity.Entity;
import org.bukkit.event.weather.LightningStrikeEvent;
import org.bukkit.event.weather.ThunderChangeEvent;
import org.bukkit.event.weather.WeatherChangeEvent;

/**
 * The Bukkit events of the weather and lightning hooks (ADR-050). Each handler checks for a
 * listener before it builds anything.
 */
final class WeatherEvents {

    private final ErisServer server;
    private final ErisPluginManager manager;

    WeatherEvents(ErisServer server, ErisPluginManager manager) {
        this.server = server;
        this.manager = manager;
    }

    void onWeather(WeatherChange change) {
        boolean rain = change.kind() == WeatherChange.Kind.RAIN;
        if (!manager.hasListeners(rain ? WeatherChangeEvent.class : ThunderChangeEvent.class)) {
            return;
        }
        ErisWorld world = server.objects().worldByKey(change.worldKey());
        if (world == null) {
            return;
        }
        if (rain) {
            WeatherChangeEvent event =
                    new WeatherChangeEvent(
                            world,
                            change.state(),
                            WeatherChangeEvent.Cause.valueOf(change.cause().name()));
            manager.callEvent(event);
            change.cancelled(event.isCancelled());
        } else {
            ThunderChangeEvent event =
                    new ThunderChangeEvent(
                            world,
                            change.state(),
                            ThunderChangeEvent.Cause.valueOf(change.cause().name()));
            manager.callEvent(event);
            change.cancelled(event.isCancelled());
        }
    }

    void onLightning(LightningStrike strike) {
        if (!manager.wants(LightningStrikeEvent.class, strike.vetoed())) {
            return;
        }
        Entity bolt = server.objects().entity(strike.bolt());
        if (strike.vetoed()) {
            refused(bolt); // the mod kept it out; a plugin only hears of it (ADR-028)
        }
        LightningStrikeEvent event =
                new LightningStrikeEvent(
                        bolt.getWorld(),
                        (org.bukkit.entity.LightningStrike) bolt,
                        LightningStrikeEvent.Cause.valueOf(strike.cause().name()));
        manager.dispatch(event, strike.vetoed());
        if (strike.vetoed()) {
            return; // ADR-028: nothing a plugin writes is applied to a mod-vetoed event
        }
        strike.cancelled(event.isCancelled());
        if (event.isCancelled()) {
            refused(bolt);
        }
    }

    /** Paper hands a refused bolt back with {@code isValid()} false. */
    private void refused(Entity bolt) {
        if (bolt instanceof ErisEntity refused) {
            refused.notAdded();
            server.objects().refusedBolt(bolt);
        }
    }
}
