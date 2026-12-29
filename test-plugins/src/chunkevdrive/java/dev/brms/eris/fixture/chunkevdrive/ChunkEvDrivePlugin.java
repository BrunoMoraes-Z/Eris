// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.chunkevdrive;

import io.papermc.paper.event.packet.PlayerChunkLoadEvent;
import io.papermc.paper.event.packet.PlayerChunkUnloadEvent;
import java.util.ArrayDeque;
import java.util.UUID;
import org.bukkit.Chunk;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.Chest;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.event.world.ChunkPopulateEvent;
import org.bukkit.event.world.ChunkUnloadEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.event.world.EntitiesUnloadEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Loads a new chunk far away, puts a chest and an armor stand in it, lets it unload and loads it
 * again, then takes a player there and away. What it prints is read after each step, so that the
 * two servers may deliver the events at different moments.
 */
public final class ChunkEvDrivePlugin extends JavaPlugin implements Listener {

    private static final int X = 300;
    private static final int Z = 300;

    private final ArrayDeque<Runnable> steps = new ArrayDeque<>();
    private Player bot;
    private World world;
    private UUID stand;
    private Location home;

    private int loads;
    private int newLoads;
    private int oldLoads;
    private int populates;
    private int unloads;
    private boolean saveChunk;
    private int diamondsAtUnload = -1;
    private boolean entitiesLoaded;
    private boolean entitiesUnloaded;
    private boolean neighbour;
    private boolean sent;
    private boolean dropped;

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        // The bot says this when a walk ends.
        getCommand("chunksdone").setExecutor((sender, command, label, args) -> true);
        say("enabled");
    }

    private void say(String text) {
        getServer().getConsoleSender().sendMessage("chunks: " + text);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        bot = event.getPlayer();
        world = bot.getWorld();
        bot.sendMessage("wg: welcome");
        // Without it the client takes one batch of chunks and the game sends no more.
        bot.sendMessage("wg: ack chunks");
        after(40, this::start);
    }

    private void after(int ticks, Runnable step) {
        getServer().getScheduler().runTaskLater(this, step, ticks);
    }

    private static boolean ours(Chunk chunk) {
        return chunk.getX() == X && chunk.getZ() == Z;
    }

    @EventHandler
    public void onLoad(ChunkLoadEvent event) {
        if (!ours(event.getChunk())) {
            return;
        }
        loads++;
        if (event.isNewChunk()) {
            newLoads++;
            neighbour = event.getWorld().getChunkAt(X + 1, Z).getX() == X + 1;
        } else {
            oldLoads++;
        }
    }

    @EventHandler
    public void onPopulate(ChunkPopulateEvent event) {
        if (ours(event.getChunk())) {
            populates++;
        }
    }

    @EventHandler
    public void onUnload(ChunkUnloadEvent event) {
        if (!ours(event.getChunk())) {
            return;
        }
        unloads++;
        saveChunk = event.isSaveChunk();
        Inventory chest = chest();
        diamondsAtUnload = count(chest, Material.DIAMOND);
        if (count(chest, Material.EMERALD) == 0) {
            chest.addItem(new ItemStack(Material.EMERALD));
        }
    }

    @EventHandler
    public void onEntitiesLoad(EntitiesLoadEvent event) {
        if (ours(event.getChunk()) && contains(event.getEntities())) {
            entitiesLoaded = true;
        }
    }

    @EventHandler
    public void onEntitiesUnload(EntitiesUnloadEvent event) {
        if (ours(event.getChunk()) && contains(event.getEntities())) {
            entitiesUnloaded = true;
        }
    }

    @EventHandler
    public void onSent(PlayerChunkLoadEvent event) {
        if (ours(event.getChunk()) && event.getPlayer().equals(bot)) {
            sent = true;
        }
    }

    @EventHandler
    public void onDropped(PlayerChunkUnloadEvent event) {
        if (ours(event.getChunk()) && event.getPlayer().equals(bot)) {
            dropped = true;
        }
    }

    private boolean contains(java.util.List<Entity> entities) {
        return entities.stream().anyMatch(entity -> entity.getUniqueId().equals(stand));
    }

    private void walk(double x, double z) {
        bot.sendMessage("wg: walk " + x + " " + z + " chunksdone");
    }

    private Block chestBlock() {
        return world.getBlockAt((X << 4) + 3, 100, (Z << 4) + 3);
    }

    private Inventory chest() {
        return ((Chest) chestBlock().getState()).getBlockInventory();
    }

    private static int count(Inventory inventory, Material type) {
        int total = 0;
        for (ItemStack item : inventory.getContents()) {
            if (item != null && item.getType() == type) {
                total += item.getAmount();
            }
        }
        return total;
    }

    private void start() {
        home = bot.getLocation();
        world.getChunkAt(X, Z);
        world.setChunkForceLoaded(X, Z, true);
        after(40, this::loaded);
    }

    private void loaded() {
        say("load: events=" + loads + " new=" + newLoads + " populate=" + populates);
        say("load: neighbour from the handler=" + neighbour);
        chestBlock().setType(Material.CHEST);
        chest().addItem(new ItemStack(Material.DIAMOND, 5));
        stand =
                world.spawnEntity(
                                new Location(world, (X << 4) + 8, 102, (Z << 4) + 8),
                                EntityType.ARMOR_STAND)
                        .getUniqueId();
        after(
                40,
                () -> {
                    world.setChunkForceLoaded(X, Z, false);
                    awaitUnload(0);
                });
    }

    private void awaitUnload(int waited) {
        if ((world.isChunkLoaded(X, Z) || !entitiesUnloaded) && waited < 120) {
            after(10, () -> awaitUnload(waited + 1));
            return;
        }
        say(
                "unload: events="
                        + unloads
                        + " save="
                        + saveChunk
                        + " diamonds="
                        + diamondsAtUnload
                        + " gone="
                        + !world.isChunkLoaded(X, Z));
        say("unload: entities had the stand=" + entitiesUnloaded);
        after(60, this::reload);
    }

    private void reload() {
        entitiesLoaded = false;
        world.getChunkAt(X, Z);
        world.setChunkForceLoaded(X, Z, true);
        after(60, this::reloaded);
    }

    private void reloaded() {
        say("reload: old=" + oldLoads + " new=" + newLoads);
        say(
                "reload: diamonds="
                        + count(chest(), Material.DIAMOND)
                        + " emeralds="
                        + count(chest(), Material.EMERALD));
        say("reload: entities had the stand=" + entitiesLoaded);
        bot.setGameMode(GameMode.SPECTATOR);
        bot.teleport(new Location(world, (X << 4) + 8, 150, (Z << 4) + 8));
        // The game moves a player's chunk tickets on a movement packet.
        after(10, () -> walk((X << 4) + 9, (Z << 4) + 8));
        after(
                100,
                () -> {
                    say("player: load=" + sent);
                    bot.teleport(home);
                    after(10, () -> walk(home.getX() + 1, home.getZ()));
                    after(
                            100,
                            () -> {
                                say("player: unload=" + dropped);
                                world.setChunkForceLoaded(X, Z, false);
                                bot.sendMessage("wg: scenario done");
                            });
                });
    }
}
