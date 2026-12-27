// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.spigotdrive;

import net.md_5.bungee.api.chat.BaseComponent;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Item;
import org.bukkit.entity.LightningStrike;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.spigotmc.CustomTimingsHandler;
import org.spigotmc.event.player.PlayerSpawnLocationEvent;

/**
 * Fixture: calls the {@code spigot()} members and the {@code org.spigotmc} classes once {@code
 * ErisBot} has joined, and reports what they answer. It also sends {@code ErisMover} to the nether
 * at login, and respawns ErisBot, at once after a death and from inside the death event.
 */
@SuppressWarnings({"deprecation", "removal"})
public final class SpigotDrivePlugin extends JavaPlugin implements Listener {

    private static final String BOT = "ErisBot";
    private static final String MOVER = "ErisMover";

    private boolean respawnInDeath;

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        say("enabled");
    }

    private void say(String text) {
        getServer().getConsoleSender().sendMessage("sg: " + text);
    }

    @EventHandler
    public void on(PlayerSpawnLocationEvent event) {
        String name = event.getPlayer().getName();
        Location at = event.getSpawnLocation();
        say(
                "spawn event "
                        + name
                        + ": world="
                        + at.getWorld().getEnvironment()
                        + " online="
                        + (Bukkit.getPlayerExact(name) != null));
        if (name.equals(MOVER)) {
            // In place on purpose: plugins change the Location they were given.
            at.setWorld(
                    Bukkit.getWorlds().stream()
                            .filter(w -> w.getEnvironment() == World.Environment.NETHER)
                            .findFirst()
                            .orElseThrow());
            at.setX(8.5);
            at.setY(100);
            at.setZ(8.5);
        }
    }

    @EventHandler
    public void on(PlayerRespawnEvent event) {
        say("respawn reason=" + event.getRespawnReason());
    }

    @EventHandler
    public void on(PlayerDeathEvent event) {
        event.setDeathMessage(null);
        if (respawnInDeath) {
            respawnInDeath = false;
            event.getEntity().spigot().respawn();
        }
    }

    @EventHandler
    public void on(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        if (player.getName().equals(MOVER)) {
            Location at = player.getLocation();
            say(
                    "mover joined: world="
                            + player.getWorld().getEnvironment()
                            + " at="
                            + at.getBlockX()
                            + ","
                            + at.getBlockY()
                            + ","
                            + at.getBlockZ());
            player.setAllowFlight(true);
            player.setFlying(true);
            Bukkit.getScheduler().runTaskLater(this, () -> player.sendMessage("sg: moved"), 20);
        }
        if (player.getName().equals(BOT)) {
            Bukkit.getScheduler().runTaskLater(this, () -> drive(player), 20);
        }
    }

    private void drive(Player player) {
        Bukkit.spigot().broadcast(new TextComponent("sg: broadcast one"));
        Bukkit.spigot()
                .broadcast(
                        new BaseComponent[] {
                            new TextComponent("sg: broadcast "), new TextComponent("two")
                        });

        say("hidden=" + player.spigot().getHiddenPlayers().size());
        say("hidden read only=" + outcome(() -> player.spigot().getHiddenPlayers().clear()));

        World world = player.getWorld();
        // High above the ground, so the real strike sets nothing on fire and hurts nobody.
        Location at = player.getLocation().add(0, 60, 0);
        for (boolean silent : new boolean[] {true, false}) {
            report("strike " + silent, world.spigot().strikeLightning(at, silent));
            report("effect " + silent, world.spigot().strikeLightningEffect(at, silent));
        }

        say(
                "timings="
                        + outcome(() -> {
                            CustomTimingsHandler handler = new CustomTimingsHandler("sg");
                            handler.startTiming();
                            handler.stopTiming();
                        }));
        say("spawn location event=" + PlayerSpawnLocationEvent.class.getName());
        int ping = player.getPing();
        say("ping in range=" + (ping >= 0 && ping < 60_000));
        say("ping same=" + (ping == player.spigot().getPing()));
        say("alive respawn=" + outcome(() -> player.spigot().respawn()));
        player.getInventory().clear();
        player.getInventory().addItem(new ItemStack(Material.STONE, 3));
        player.setHealth(0);
        say("dead=" + player.isDead());
        Bukkit.getScheduler().runTaskLater(this, () -> respawn(player), 2);
    }

    private void respawn(Player player) {
        player.spigot().respawn();
        report("after respawn", player);
        Location up = player.getLocation().add(0, 3, 0);
        say("teleport after respawn=" + player.teleport(up));
        say("moved=" + (player.getLocation().getBlockY() == up.getBlockY()));
        Bukkit.getScheduler().runTaskLater(this, () -> dieAndAnswer(player), 70);
    }

    private void dieAndAnswer(Player player) {
        // What the first death left on the ground must not count, nor be picked up.
        player.getWorld().getEntitiesByClass(Item.class).forEach(Item::remove);
        player.getInventory().clear();
        player.getInventory().addItem(new ItemStack(Material.STONE, 3));
        respawnInDeath = true;
        player.setHealth(0);
        Bukkit.getScheduler()
                .runTaskLater(
                        this,
                        () -> {
                            report("settled", player);
                            // Wherever the three stones are now, there must be exactly three.
                            int stone = 0;
                            for (ItemStack stack : player.getInventory().getContents()) {
                                stone += stack == null ? 0 : stack.getAmount();
                            }
                            for (Item item : player.getWorld().getEntitiesByClass(Item.class)) {
                                if (item.getItemStack().getType() == Material.STONE) {
                                    stone += item.getItemStack().getAmount();
                                }
                            }
                            say("stone in all=" + stone);
                            player.sendMessage("sg: done");
                            say("done");
                        },
                        10);
    }

    private void report(String label, Player player) {
        int stone = 0;
        for (ItemStack stack : player.getInventory().getContents()) {
            stone += stack == null ? 0 : stack.getAmount();
        }
        say(
                label
                        + ": dead="
                        + player.isDead()
                        + " health="
                        + player.getHealth()
                        + " items="
                        + stone);
    }

    private void report(String label, LightningStrike bolt) {
        say(
                label
                        + ": effect="
                        + bolt.isEffect()
                        + " silent="
                        + bolt.spigot().isSilent()
                        + " message="
                        + outcome(() -> bolt.spigot().sendMessage(new TextComponent("x"))));
    }

    private static String outcome(Runnable call) {
        try {
            call.run();
            return "ok";
        } catch (RuntimeException failed) {
            return failed.getClass().getSimpleName();
        }
    }
}
