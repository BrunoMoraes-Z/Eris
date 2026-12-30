// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.spawndrive;

import com.destroystokyo.paper.event.entity.EntityAddToWorldEvent;
import com.destroystokyo.paper.event.entity.EntityRemoveFromWorldEvent;
import com.destroystokyo.paper.event.player.PlayerPostRespawnEvent;
import io.papermc.paper.event.player.PlayerTrackEntityEvent;
import io.papermc.paper.event.player.PlayerUntrackEntityEvent;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Item;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityRemoveEvent;
import org.bukkit.event.entity.SpawnerSpawnEvent;
import org.bukkit.event.entity.TrialSpawnerSpawnEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture (ADR-071 track A3): when {@code ErisBot} joins, the game spawns, shows, removes and
 * unloads entities (commands, a mob spawner, a trial spawner, a death of the player), and the
 * plugin records the events of the entities it watches. It calls no event.
 */
public final class SpawnDrivePlugin extends JavaPlugin implements Listener {

    private static final String BOT = "ErisBot";
    private static final int Y = 208;
    private static final int X = 320;
    private static final int Z = 214;

    private final Deque<Consumer<Runnable>> steps = new ArrayDeque<>();
    private final List<String> rows = new ArrayList<>();
    private org.bukkit.entity.Player player;
    private World world;
    private boolean recording;

    /** Whether the place of an entity is not looked at: during a change of dimension. */
    private boolean anywhere;

    private boolean cancelSpawner;
    private boolean cancelTrial;

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        say("enabled");
    }

    private void say(String text) {
        getServer().getConsoleSender().sendMessage("spawn: " + text);
    }

    /**
     * The platform, the stand in the unloaded chunk and the nether's arrival: entities of chunks
     * generated elsewhere are a matter of timing.
     */
    private static boolean placed(Location at) {
        if (at.getWorld().getEnvironment() == World.Environment.NETHER) {
            return Math.abs(at.getX() - 8) < 8 && Math.abs(at.getZ() - 8) < 8;
        }
        return (Math.abs(at.getX() - X) < 20 && Math.abs(at.getZ() - Z) < 20)
                || (Math.abs(at.getX() - 6403) < 8 && Math.abs(at.getZ() - 6403) < 8);
    }

    private static boolean watched(Entity entity) {
        return placed(entity.getLocation())
                && switch (entity.getType()) {
                    case PIG, ITEM, SNOWBALL, ARMOR_STAND, ZOMBIE -> true;
                    default -> false;
                };
    }

    private void record(Entity entity, String text) {
        if (recording && watched(entity) && (anywhere || placed(entity.getLocation()))) {
            rows.add(entity.getType() + " " + text);
        }
    }

    @EventHandler
    public void on(EntityAddToWorldEvent event) {
        record(event.getEntity(), "added");
    }

    @EventHandler
    public void on(EntityRemoveFromWorldEvent event) {
        record(event.getEntity(), "removedFromWorld");
    }

    // Paper marks EntityRemoveEvent for removal and still fires it.
    @SuppressWarnings("removal")
    @EventHandler
    public void on(EntityRemoveEvent event) {
        record(event.getEntity(), "remove " + event.getCause());
    }

    @EventHandler
    public void on(CreatureSpawnEvent event) {
        record(event.getEntity(), "creatureSpawn " + event.getSpawnReason());
    }

    @EventHandler
    public void on(SpawnerSpawnEvent event) {
        record(
                event.getEntity(),
                "spawnerSpawn "
                        + (event.getSpawner() == null
                                ? "null"
                                : event.getSpawner().getBlock().getType()));
        if (cancelSpawner) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void on(TrialSpawnerSpawnEvent event) {
        record(
                event.getEntity(),
                "trialSpawnerSpawn " + event.getTrialSpawner().getBlock().getType());
        if (cancelTrial) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void on(PlayerTrackEntityEvent event) {
        record(event.getEntity(), "track");
        if (event.getEntity().getScoreboardTags().contains("refused")) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void on(PlayerUntrackEntityEvent event) {
        record(event.getEntity(), "untrack");
    }

    @EventHandler
    public void on(PlayerPostRespawnEvent event) {
        if (recording) {
            rows.add(
                    "postRespawn bed="
                            + event.isBedSpawn()
                            + " dead="
                            + event.getPlayer().isDead());
        }
    }

    // ---- the drive ------------------------------------------------------------------------

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        if (!event.getPlayer().getName().equals(BOT) || player != null) {
            return;
        }
        player = event.getPlayer();
        world = player.getWorld();
        player.sendMessage("wg: welcome");
        // Vanilla sends one batch of chunks and waits; entities of the others are not tracked.
        player.sendMessage("wg: ack chunks");
        then(
                20,
                () -> {
                    player.setGameMode(GameMode.CREATIVE);
                    for (int x = 306; x <= 334; x++) {
                        for (int z = 204; z <= 232; z++) {
                            world.getBlockAt(x, Y, z).setType(Material.STONE);
                        }
                    }
                    player.teleport(new Location(world, X + 0.5, Y + 1, 216.5));
                    player.setOp(true);
                });
        then(40, () -> player.sendMessage("wg: walk 321.5 216.5 spawndone"));
        for (String command :
                new String[] {
                    "gamerule logAdminCommands false",
                    "gamerule doMobSpawning false",
                    "gamerule doImmediateRespawn false",
                    "gamerule doMobLoot false",
                    "weather clear",
                    "kill @e[type=!player]"
                }) {
            console(command);
        }
        then(40, () -> {});
        commands();
        items();
        tracking();
        spawners();
        travel();
        unload();
        respawn();
        then(1, () -> player.sendMessage("wg: scenario done"));
        later(40, this::run);
    }

    private Location at(double dx, double dz) {
        return new Location(world, X + dx, Y + 1, Z + dz);
    }

    /** Records what happens during {@code action} and the ticks after it, then says it. */
    private void scene(String label, int ticks, Runnable action) {
        then(
                ticks,
                () -> {
                    rows.clear();
                    recording = true;
                    action.run();
                });
        then(
                5,
                () -> {
                    recording = false;
                    say(label + ": " + (cancelTrial ? new LinkedHashSet<>(rows) : rows));
                });
    }

    private void consoleScene(String label, int ticks, String command) {
        scene(label, ticks, () -> player.sendMessage("wg: console " + command));
    }

    private void clear() {
        then(
                30,
                () ->
                        world.getEntities().stream()
                                .filter(entity -> watched(entity) && placed(entity.getLocation()))
                                .forEach(Entity::remove));
    }

    private void commands() {
        consoleScene("summon", 40, "summon pig 320.5 209 212.5");
        consoleScene("kill", 40, "kill @e[type=pig]");
        clear();
        consoleScene("summon stand", 20, "summon armor_stand 320.5 209 212.5");
        scene(
                "plugin remove",
                10,
                () ->
                        world.getEntitiesByClass(org.bukkit.entity.ArmorStand.class)
                                .forEach(Entity::remove));
        scene("plugin spawn", 10, () -> world.spawnEntity(at(0.5, -1.5), EntityType.PIG));
        clear();
    }

    private void items() {
        scene(
                "merge",
                60,
                () -> {
                    for (int i = 0; i < 2; i++) {
                        Item item = world.dropItem(at(0.5, -5.5), new ItemStack(Material.STICK));
                        item.setVelocity(new org.bukkit.util.Vector());
                    }
                });
        clear();
        consoleScene(
                "despawn",
                30,
                "summon item 320.5 209 208.5 {Item:{id:\"minecraft:stick\"},Age:5995}");
        consoleScene("void", 30, "summon item 320.5 -200 214.5 {Item:{id:\"minecraft:stick\"}}");
        consoleScene("hit", 30, "summon snowball 320.5 212 208.5");
        scene(
                "pickup",
                40,
                () -> {
                    player.getInventory().clear();
                    Item item = world.dropItem(player.getLocation(), new ItemStack(Material.STICK));
                    item.setPickupDelay(0);
                });
        clear();
    }

    private void tracking() {
        consoleScene("refused", 30, "summon armor_stand 320.5 209 212.5 {Tags:[\"refused\"]}");
        scene("leave", 40, () -> player.teleport(new Location(world, X + 600.5, 250, 216.5)));
        // A step after the chunks arrived makes the game pair what it left out meanwhile.
        scene(
                "return",
                60,
                () -> {
                    player.teleport(at(1.5, 2.5));
                    later(40, () -> player.sendMessage("wg: walk 321.5 217.5 spawndone"));
                });
        clear();
    }

    private void spawners() {
        String spawner =
                "setblock 320 209 210 spawner{Delay:5s,MinSpawnDelay:400s,MaxSpawnDelay:400s,"
                        + "SpawnCount:1s,MaxNearbyEntities:6s,RequiredPlayerRange:32s,SpawnRange:1s,"
                        + "SpawnData:{entity:{id:\"minecraft:armor_stand\"}}} replace";
        consoleScene("spawner", 60, spawner);
        console("setblock 320 209 210 air");
        clear();
        then(1, () -> cancelSpawner = true);
        consoleScene("spawner refused", 60, spawner);
        console("setblock 320 209 210 air");
        then(1, () -> cancelSpawner = false);
        clear();
        String trial =
                "setblock 320 209 210 trial_spawner{normal_config:{simultaneous_mobs:1f,"
                        + "total_mobs:1f,spawn_range:2,spawn_potentials:[{weight:1,data:{entity:{"
                        + "id:\"minecraft:armor_stand\"}}}]},required_player_range:14}";
        then(5, () -> player.setGameMode(GameMode.SURVIVAL));
        // A trial spawner does nothing while mobs do not spawn.
        console("gamerule doMobSpawning true");
        consoleScene("trial spawner", 200, trial);
        console("setblock 320 209 210 air");
        clear();
        // Refused, the spawner asks again every tick: each event is said once.
        then(1, () -> cancelTrial = true);
        consoleScene("trial spawner refused", 200, trial);
        console("setblock 320 209 210 air");
        then(1, () -> cancelTrial = false);
        console("gamerule doMobSpawning false");
        clear();
    }

    private void travel() {
        then(5, () -> player.setGameMode(GameMode.CREATIVE));
        consoleScene("summon traveller", 20, "summon armor_stand 320.5 209 212.5");
        then(
                60,
                () -> Bukkit.getWorld(world.getName() + "_nether").setChunkForceLoaded(0, 0, true));
        scene(
                "nether",
                30,
                () -> {
                    anywhere = true;
                    World nether = Bukkit.getWorld(world.getName() + "_nether");
                    world.getEntitiesByClass(org.bukkit.entity.ArmorStand.class)
                            .forEach(stand -> stand.teleport(new Location(nether, 8, 100, 8)));
                });
    }

    private void unload() {
        then(1, () -> anywhere = false);
        int cx = 400;
        then(
                40,
                () -> {
                    world.setChunkForceLoaded(cx, cx, true);
                    world.getChunkAt(cx, cx);
                });
        then(
                40,
                () ->
                        world.spawnEntity(
                                new Location(world, cx * 16 + 3.5, 200, cx * 16 + 3.5),
                                EntityType.ARMOR_STAND));
        scene("unload", 500, () -> world.setChunkForceLoaded(cx, cx, false));
        scene("load", 80, () -> world.setChunkForceLoaded(cx, cx, true));
        then(
                20,
                () ->
                        world.getEntitiesByClass(org.bukkit.entity.ArmorStand.class)
                                .forEach(Entity::remove));
        then(5, () -> world.setChunkForceLoaded(cx, cx, false));
    }

    private void respawn() {
        then(5, () -> player.setGameMode(GameMode.SURVIVAL));
        // No drops: when the game shows them around a respawn is a matter of timing.
        console("gamerule keepInventory true");
        console("spawnpoint " + BOT + " 321 209 217");
        consoleScene("death", 40, "kill " + BOT);
        scene("respawn", 60, () -> player.sendMessage("wg: respawn"));
    }

    @Override
    public boolean onCommand(
            org.bukkit.command.CommandSender sender,
            org.bukkit.command.Command command,
            String label,
            String[] args) {
        return true;
    }

    private void later(int ticks, Runnable action) {
        Bukkit.getScheduler().runTaskLater(this, action, ticks);
    }

    private void run() {
        Consumer<Runnable> step = steps.poll();
        if (step != null) {
            step.accept(this::run);
        }
    }

    private void then(int ticksAfter, Runnable action) {
        steps.add(next -> {
            try {
                action.run();
            } catch (Throwable t) {
                say("step threw " + t);
            }
            later(ticksAfter, next);
        });
    }

    private void console(String command) {
        then(5, () -> player.sendMessage("wg: console " + command));
    }
}
