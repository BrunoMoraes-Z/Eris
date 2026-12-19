// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import java.util.List;
import org.bukkit.event.Event;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

/**
 * The one authoritative list of Bukkit events Eris dispatches. the hooks of {@code PaperBinding}
 * dispatch exactly these types, a test asserts that every member is really dispatched, and the
 * coverage report (G9) marks exactly these events as "fired", so the metric cannot drift from the
 * code.
 */
@SuppressWarnings("deprecation") // AsyncPlayerChatEvent is the legacy chat event implemented in F4a
public final class FiredEvents {

    private static final List<Class<? extends Event>> TYPES =
            List.of(PlayerJoinEvent.class, PlayerQuitEvent.class, AsyncPlayerChatEvent.class);

    private FiredEvents() {}

    /** Every event class Eris fires today. */
    public static List<Class<? extends Event>> types() {
        return TYPES;
    }
}
