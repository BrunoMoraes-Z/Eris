// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.ticketdrive;

import java.util.Collection;
import java.util.List;
import java.util.function.Supplier;
import org.bukkit.Chunk;
import org.bukkit.World;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture (ADR-066 Amendment A): once the server runs, takes, lists and removes plugin chunk
 * tickets for itself and for {@code Hello}, disables {@code Hello} and lists them again.
 */
public final class TicketDrivePlugin extends JavaPlugin {

    private static final int X = 300;
    private static final int Z = 300;

    @Override
    public void onEnable() {
        getServer().getScheduler().runTaskLater(this, this::run, 20);
    }

    private void say(String text) {
        getServer().getConsoleSender().sendMessage("ticket: " + text);
    }

    private void call(String label, Supplier<Object> call) {
        try {
            say(label + "=" + call.get());
        } catch (RuntimeException e) {
            say(label + " threw " + e.getClass().getSimpleName() + " " + e.getMessage());
        }
    }

    private static List<String> names(Collection<Plugin> plugins) {
        return plugins.stream().map(Plugin::getName).sorted().toList();
    }

    private static List<String> tickets(World world) {
        return world.getPluginChunkTickets().entrySet().stream()
                .map(entry ->
                        entry.getKey().getName()
                                + entry.getValue().stream()
                                        .map((Chunk c) -> c.getX() + "," + c.getZ())
                                        .sorted()
                                        .toList())
                .sorted()
                .toList();
    }

    private void run() {
        World world = getServer().getWorlds().get(0);
        Plugin other = getServer().getPluginManager().getPlugin("Hello");

        call("empty", () -> names(world.getPluginChunkTickets(X, Z)) + " " + tickets(world));
        call("loaded before", () -> world.isChunkLoaded(X, Z));
        call("add", () -> world.addPluginChunkTicket(X, Z, this));
        call("loaded after", () -> world.isChunkLoaded(X, Z));
        call("add again", () -> world.addPluginChunkTicket(X, Z, this));
        call("add other", () -> world.addPluginChunkTicket(X, Z, other));
        call("add second chunk", () -> world.addPluginChunkTicket(X + 3, Z, other));
        call("at chunk", () -> names(world.getPluginChunkTickets(X, Z)));
        call("neighbour", () -> names(world.getPluginChunkTickets(X + 1, Z)));
        call("all", () -> tickets(world));
        call("forced", () -> world.isChunkForceLoaded(X, Z));
        call("remove", () -> world.removePluginChunkTicket(X, Z, this));
        call("remove again", () -> world.removePluginChunkTicket(X, Z, this));
        call("add null", () -> world.addPluginChunkTicket(X, Z, null));
        call("remove null", () -> world.removePluginChunkTicket(X, Z, null));
        call("add back", () -> world.addPluginChunkTicket(X, Z, this));
        call(
                "disable",
                () -> {
                    getServer().getPluginManager().disablePlugin(other);
                    return other.isEnabled();
                });
        call("after disable", () -> tickets(world));
        call("add disabled", () -> world.addPluginChunkTicket(X, Z, other));
        call("remove disabled", () -> world.removePluginChunkTicket(X, Z, other));
        call(
                "remove all",
                () -> {
                    world.removePluginChunkTickets(this);
                    return tickets(world);
                });
        say("done");
    }
}
