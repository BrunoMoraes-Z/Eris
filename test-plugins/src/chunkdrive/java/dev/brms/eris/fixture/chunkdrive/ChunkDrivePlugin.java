// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.chunkdrive;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import org.bukkit.GameRule;
import org.bukkit.World;
import org.bukkit.entity.Animals;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Generates a square of new chunks, one a tick, while its creature spawn handler loads a chunk that
 * does not exist yet. A server that asks it from inside a chunk load hangs there. Afterwards a
 * spawned cow shows that the handler is asked and that its load completes.
 */
public final class ChunkDrivePlugin extends JavaPlugin implements Listener {

    private static final int FROM = 100;
    private static final int SIDE = 16;
    private static final int FAR = 1000;

    private final Set<UUID> animals = new HashSet<>();
    private int asked;
    private int far = FAR;
    private int next;
    private boolean loading;

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getScheduler().runTaskLater(this, this::start, 20);
    }

    private void start() {
        World world = getServer().getWorlds().get(0);
        world.setGameRule(GameRule.DO_MOB_SPAWNING, false);
        getServer()
                .getScheduler()
                .runTaskTimer(
                        this,
                        task -> {
                            if (next < SIDE * SIDE) {
                                world.getChunkAt(FROM + next % SIDE, FROM + next / SIDE)
                                        .getBlock(0, 0, 0);
                                // Counted at once: nothing keeps the chunk loaded.
                                count(world);
                                next++;
                                return;
                            }
                            task.cancel();
                            report(world);
                        },
                        1,
                        1);
    }

    private void count(World world) {
        for (Entity entity : world.getEntities()) {
            if (entity instanceof Animals && generated(entity)) {
                animals.add(entity.getUniqueId());
            }
        }
    }

    private void report(World world) {
        getLogger().info("generated animals=" + animals.size() + " asked=" + asked);
        int before = far;
        Entity cow = world.spawnEntity(world.getSpawnLocation().add(0, 2, 0), EntityType.COW);
        getLogger().info("control asked=" + (far > before) + " spawned=" + cow.isValid());
    }

    private static boolean generated(Entity entity) {
        int x = entity.getLocation().getBlockX() >> 4;
        int z = entity.getLocation().getBlockZ() >> 4;
        return x >= FROM && x < FROM + SIDE && z >= FROM && z < FROM + SIDE;
    }

    @EventHandler
    public void onSpawn(CreatureSpawnEvent event) {
        if (generated(event.getEntity())) {
            asked++;
        }
        // Once at a time: the load may bring spawns of its own.
        if (loading) {
            return;
        }
        loading = true;
        try {
            event.getEntity().getWorld().getChunkAt(far, far).getBlock(0, 0, 0);
            far += 8;
        } finally {
            loading = false;
        }
    }
}
