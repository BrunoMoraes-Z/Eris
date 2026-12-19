// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.worlds;

import java.util.List;
import java.util.stream.Collectors;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture (M2): when {@code ErisBot} joins it walks through a scripted scenario and reports every
 * observation as a console line {@code worlds: ...} (or a chat line to the player). The scenario
 * covers the world directory, the player's world and location, a same-world and a cross-world
 * teleport, an asynchronous teleport, asynchronous chunk loads, the thread guards, the events of
 * all of it and a death. Spawn and death events of an entity are reported only for a mob named
 * {@code probe}, which the test script summons and kills with vanilla commands, so natural spawns
 * never make two servers differ. Nothing printed depends on a seed, a UUID or a time.
 */
public final class WorldsPlugin extends JavaPlugin implements Listener {

    private static final String BOT = "ErisBot";

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        say("enabled");
    }

    private void say(String text) {
        getServer().getConsoleSender().sendMessage("worlds: " + text);
    }

    private static String position(Player player) {
        Location at = player.getLocation();
        return "world="
                + at.getWorld().getName()
                + " x="
                + at.getX()
                + " y="
                + at.getY()
                + " z="
                + at.getZ();
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        if (!player.getName().equals(BOT)) {
            return;
        }
        player.sendMessage("worlds: welcome world=" + player.getWorld().getName());
        Bukkit.getScheduler().runTaskLater(this, () -> dump(player), 10L);
        Bukkit.getScheduler().runTaskLater(this, () -> sameWorld(player), 20L);
        Bukkit.getScheduler().runTaskLater(this, () -> crossWorld(player), 30L);
        Bukkit.getScheduler().runTaskLater(this, () -> asyncTeleport(player), 40L);
        Bukkit.getScheduler().runTaskLater(this, () -> chunks(player), 70L);
        Bukkit.getScheduler().runTaskLater(this, () -> guards(player), 100L);
        Bukkit.getScheduler().runTaskLater(this, () -> die(player), 130L);
    }

    private void dump(Player player) {
        List<World> worlds = Bukkit.getWorlds();
        say("list=" + worlds.stream().map(World::getName).collect(Collectors.joining(",")));
        say(
                "env="
                        + worlds.stream()
                                .map(w -> w.getEnvironment().name())
                                .collect(Collectors.joining(",")));
        say(
                "keys="
                        + worlds.stream()
                                .map(w -> w.getKey().toString())
                                .collect(Collectors.joining(",")));
        say(
                "heights="
                        + worlds.stream()
                                .map(w -> w.getMinHeight() + ".." + w.getMaxHeight())
                                .collect(Collectors.joining(",")));
        World first = worlds.get(0);
        say(
                "lookup="
                        + (Bukkit.getWorld("WORLD") == first)
                        + "/"
                        + (Bukkit.getWorld(first.getUID()) == first)
                        + "/"
                        + (Bukkit.getWorld(first.getKey()) == first)
                        + "/"
                        + Bukkit.getWorld("no_such_world"));
        say(
                "rules doDaylightCycle="
                        + first.getGameRuleValue("doDaylightCycle")
                        + " randomTickSpeed="
                        + first.getGameRuleValue("randomTickSpeed"));
        say("spawn world=" + first.getSpawnLocation().getWorld().getName());
        say(
                "players="
                        + first.getPlayers().size()
                        + " contains="
                        + first.getPlayers().contains(player)
                        + " entity="
                        + (first.getEntity(player.getUniqueId()) == player));
        say(
                "player type="
                        + player.getType()
                        + " gamemode="
                        + player.getGameMode()
                        + " food="
                        + player.getFoodLevel()
                        + " health="
                        + player.getHealth()
                        + " flight="
                        + player.getAllowFlight()
                        + "/"
                        + player.isFlying());
        say("display name=" + player.getDisplayName());
        say("end");
    }

    private void sameWorld(Player player) {
        World world = player.getWorld();
        boolean ok = player.teleport(new Location(world, 5.5, 100, 5.5, 90f, 10f));
        say("tp1 ok=" + ok + " " + position(player));
    }

    private void crossWorld(Player player) {
        World nether = Bukkit.getWorld("world_nether");
        boolean ok = player.teleport(new Location(nether, 10.5, 80, 10.5));
        say("tp2 ok=" + ok + " " + position(player));
        say(
                "tp2 worlds nether="
                        + nether.getPlayers().contains(player)
                        + " overworld="
                        + Bukkit.getWorlds().get(0).getPlayers().contains(player));
    }

    private void asyncTeleport(Player player) {
        World world = Bukkit.getWorlds().get(0);
        say("tp3 start main=" + Bukkit.isPrimaryThread());
        player.teleportAsync(new Location(world, 0.5, 100, 0.5))
                .thenAccept(
                        ok ->
                                say(
                                        "tp3 ok="
                                                + ok
                                                + " main="
                                                + Bukkit.isPrimaryThread()
                                                + " "
                                                + position(player)));
    }

    private void chunks(Player player) {
        World world = Bukkit.getWorlds().get(0);
        world.getChunkAtAsync(40, 40)
                .thenAccept(
                        chunk ->
                                say(
                                        "chunk x="
                                                + chunk.getX()
                                                + " z="
                                                + chunk.getZ()
                                                + " loaded="
                                                + chunk.isLoaded()
                                                + " main="
                                                + Bukkit.isPrimaryThread()
                                                + " world="
                                                + chunk.getWorld().getName()));
        world.getChunkAtAsync(90000, 90000, false)
                .thenAccept(chunk -> say("chunk without generation: " + chunk));
        org.bukkit.Chunk sync = world.getChunkAt(2, 2);
        say("chunk sync x=" + sync.getX() + " z=" + sync.getZ() + " loaded=" + sync.isLoaded());
    }

    private void guards(Player player) {
        World world = Bukkit.getWorlds().get(0);
        Bukkit.getScheduler()
                .runTaskAsynchronously(
                        this,
                        () -> {
                            say("async main=" + Bukkit.isPrimaryThread());
                            try {
                                world.loadChunk(3, 3);
                                say("async loadChunk allowed");
                            } catch (IllegalStateException e) {
                                say("async loadChunk " + e.getMessage());
                            }
                            try {
                                player.kickPlayer("never");
                                say("async kick allowed");
                            } catch (IllegalStateException e) {
                                say("async kick " + e.getMessage());
                            }
                            // Unguarded reads never throw off the server thread.
                            say(
                                    "async reads world="
                                            + player.getWorld().getName()
                                            + " players="
                                            + world.getPlayers().size());
                        });
    }

    private void die(Player player) {
        say("health before=" + player.getHealth());
        player.setHealth(0);
        player.sendMessage("worlds: scenario done");
    }

    @EventHandler
    public void onTeleport(PlayerTeleportEvent event) {
        say(
                "PlayerTeleportEvent cause="
                        + event.getCause()
                        + " from="
                        + event.getFrom().getWorld().getName()
                        + " to="
                        + event.getTo().getWorld().getName());
    }

    @EventHandler
    public void onChangedWorld(PlayerChangedWorldEvent event) {
        say(
                "PlayerChangedWorldEvent from="
                        + event.getFrom().getName()
                        + " to="
                        + event.getPlayer().getWorld().getName());
    }

    @EventHandler
    public void onSpawn(CreatureSpawnEvent event) {
        if ("probe".equals(event.getEntity().getCustomName())) {
            say("spawn type=" + event.getEntityType() + " name=probe");
        }
    }

    @EventHandler
    public void onEntityDeath(EntityDeathEvent event) {
        if (!(event instanceof PlayerDeathEvent) && "probe".equals(event.getEntity().getCustomName())) {
            say("entity-death type=" + event.getEntityType() + " name=probe");
        }
    }

    @EventHandler
    public void onPlayerDeath(PlayerDeathEvent event) {
        // Listed separately: PlayerDeathEvent has its own handler list.
        say("PlayerDeathEvent player=" + event.getEntity().getName());
    }
}
