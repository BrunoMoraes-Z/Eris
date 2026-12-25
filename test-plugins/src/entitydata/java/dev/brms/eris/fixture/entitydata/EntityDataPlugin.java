// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.entitydata;

import java.util.StringJoiner;
import java.util.TreeMap;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Writes entity persistent data in the places where it could get lost (spawn event, death event,
 * quit event, {@code onDisable} and another thread while stopping) and prints it.
 */
public final class EntityDataPlugin extends JavaPlugin implements Listener {

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        getLogger().info("entitydata: enabled");
    }

    @Override
    public void onDisable() {
        for (Entity allay : allays()) {
            write(allay, "disable");
            Thread other = new Thread(() -> write(allay, "async"));
            other.start();
            try {
                other.join();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    @EventHandler
    public void onSpawn(CreatureSpawnEvent event) {
        if (event.getEntityType() == EntityType.ALLAY) {
            write(event.getEntity(), "spawn");
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        getLogger().info("entitydata: join = " + print(event.getPlayer()));
        event.getPlayer().sendMessage("entitydata: welcome");
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        write(event.getEntity(), "death");
        getLogger().info("entitydata: death = " + print(event.getEntity()));
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        write(event.getPlayer(), "quit");
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        for (Entity player : Bukkit.getOnlinePlayers()) {
            getLogger().info("entitydata: player " + args[0] + " = " + print(player));
        }
        for (Entity allay : allays()) {
            getLogger().info("entitydata: allay " + args[0] + " = " + print(allay));
        }
        return true;
    }

    private static java.util.List<Entity> allays() {
        return Bukkit.getWorlds().get(0).getEntities().stream()
                .filter(entity -> entity.getType() == EntityType.ALLAY)
                .toList();
    }

    private void write(Entity entity, String key) {
        entity.getPersistentDataContainer()
                .set(new NamespacedKey(this, key), PersistentDataType.STRING, "yes");
    }

    private static String print(Entity entity) {
        PersistentDataContainer data = entity.getPersistentDataContainer();
        TreeMap<String, String> entries = new TreeMap<>();
        for (NamespacedKey key : data.getKeys()) {
            entries.put(key.getKey(), data.get(key, PersistentDataType.STRING));
        }
        StringJoiner text = new StringJoiner(", ", "{", "}");
        entries.forEach((key, value) -> text.add(key + "=" + value));
        return text.toString();
    }
}
