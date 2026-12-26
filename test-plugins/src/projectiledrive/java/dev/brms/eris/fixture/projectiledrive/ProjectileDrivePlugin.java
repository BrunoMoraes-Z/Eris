// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.projectiledrive;

import com.destroystokyo.paper.event.entity.ThrownEggHatchEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.Container;
import org.bukkit.entity.Egg;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.FallingBlock;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.player.PlayerEggThrowEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Dispensers that fire projectiles, eggs of a real player and falling sand, each once allowed and
 * once refused. No driver calls an event: the game does every action.
 */
public final class ProjectileDrivePlugin extends JavaPlugin implements Listener {

    private static final int Y = 120;
    private static final int STEP = 80;

    private final List<String> events = new ArrayList<>();
    private String label = "";
    private boolean refuseLaunch;
    private boolean refuseTakeOff;
    private boolean refuseLanding;
    private String eggPlan = "game";
    private boolean started;
    private World world;
    private Location base;
    private Player bot;

    @Override
    public void onEnable() {
        Bukkit.getPluginManager().registerEvents(this, this);
        getLogger().info("proj: enabled");
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        if (started) {
            return;
        }
        started = true;
        bot = event.getPlayer();
        bot.sendMessage("wg: welcome");
        world = bot.getWorld();
        Location spawn = world.getSpawnLocation();
        base = new Location(world, spawn.getBlockX(), Y, spawn.getBlockZ());
        later(40, this::run);
    }

    private void later(long ticks, Runnable action) {
        Bukkit.getScheduler().runTaskLater(this, action, ticks);
    }

    private void command(String command) {
        Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command);
    }

    private void run() {
        command("gamerule doDaylightCycle false");
        command("gamerule doMobSpawning false");
        command(
                "forceload add "
                        + base.getBlockX()
                        + " "
                        + base.getBlockZ()
                        + " "
                        + (base.getBlockX() + 8)
                        + " "
                        + (base.getBlockZ() + 8));
        bot.teleport(new Location(world, base.getX() - 6, Y + 1, base.getZ() - 6));
        List<Runnable> cases = new ArrayList<>();
        for (String item : new String[] {"arrow", "snowball", "egg"}) {
            cases.add(() -> dispenser("dispense " + item, item, false));
            cases.add(() -> dispenser("refused dispense " + item, item, true));
        }
        cases.add(() -> falling("sand falls", false, false));
        cases.add(() -> falling("refused take-off", true, false));
        cases.add(() -> falling("refused landing", false, true));
        for (String plan : new String[] {"pigs", "none", "stopped"}) {
            cases.add(() -> egg("egg " + plan, plan));
        }
        int at = 0;
        for (Runnable one : cases) {
            later(at, one);
            at += STEP;
        }
        later(at, () -> bot.sendMessage("wg: scenario done"));
    }

    private void start(String name) {
        label = name;
        events.clear();
        refuseLaunch = false;
        refuseTakeOff = false;
        refuseLanding = false;
        eggPlan = "game";
        for (Entity entity : world.getEntities()) {
            if (!(entity instanceof Player)) {
                entity.remove();
            }
        }
        for (int x = -2; x <= 8; x++) {
            for (int z = -2; z <= 2; z++) {
                for (int y = 0; y <= 6; y++) {
                    block(x, y, z).setType(y == 0 ? Material.STONE : Material.AIR, false);
                }
            }
        }
    }

    private Block block(int x, int y, int z) {
        return world.getBlockAt(base.getBlockX() + x, Y + y, base.getBlockZ() + z);
    }

    private String at(int x, int y, int z) {
        Block block = block(x, y, z);
        return block.getX() + " " + block.getY() + " " + block.getZ();
    }

    private void report(String state) {
        Map<String, Integer> left = new TreeMap<>();
        for (Entity entity : world.getEntities()) {
            if (!(entity instanceof Player)) {
                left.merge(entity.getType().name(), 1, Integer::sum);
            }
        }
        getLogger()
                .info("proj: " + label + ": " + state + " entities=" + left + " events=" + events);
    }

    private void dispenser(String name, String item, boolean refuse) {
        start(name);
        refuseLaunch = refuse;
        command(
                "setblock "
                        + at(0, 2, 0)
                        + " dispenser[facing=east]{Items:[{Slot:0b,id:\""
                        + "minecraft:"
                        + item
                        + "\",count:1}]}");
        later(5, () -> command("setblock " + at(-1, 2, 0) + " redstone_block"));
        // Read before anything lands: eggs break and snowballs vanish.
        later(
                8,
                () -> {
                    Container dispenser = (Container) block(0, 2, 0).getState();
                    int count = 0;
                    for (ItemStack stack : dispenser.getSnapshotInventory().getContents()) {
                        count += stack == null ? 0 : stack.getAmount();
                    }
                    report("in-dispenser=" + count);
                });
    }

    private void falling(String name, boolean takeOff, boolean landing) {
        start(name);
        refuseTakeOff = takeOff;
        refuseLanding = landing;
        command("setblock " + at(0, 5, 0) + " sand");
        later(
                50,
                () -> {
                    report(
                            "top="
                                    + block(0, 5, 0).getType()
                                    + " bottom="
                                    + block(0, 1, 0).getType());
                    block(0, 5, 0).setType(Material.AIR, false);
                });
    }

    private void egg(String name, String plan) {
        start(name);
        eggPlan = plan;
        Egg egg =
                (Egg)
                        world.spawnEntity(
                                block(2, 3, 0).getLocation().add(0.5, 0, 0.5), EntityType.EGG);
        egg.setShooter(bot);
        later(40, () -> report("hit=" + !egg.isValid()));
    }

    @EventHandler
    public void onLaunch(ProjectileLaunchEvent event) {
        events.add("launch " + event.getEntityType().name());
        if (refuseLaunch) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onChange(EntityChangeBlockEvent event) {
        if (!(event.getEntity() instanceof FallingBlock falling)) {
            return;
        }
        boolean takeOff = event.getTo() == Material.AIR;
        events.add(
                "change "
                        + event.getBlock().getType()
                        + "->"
                        + event.getTo()
                        + " carrying "
                        + falling.getBlockData().getMaterial());
        if (takeOff ? refuseTakeOff : refuseLanding) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onEggThrow(PlayerEggThrowEvent event) {
        events.add(
                "throw "
                        + event.getPlayer().getName()
                        + " item="
                        + event.getEgg().getItem().getType());
        // The game's roll is left out of the report: it differs from run to run.
        if (eggPlan.equals("pigs")) {
            event.setHatching(true);
            event.setNumHatches((byte) 2);
            event.setHatchingType(EntityType.PIG);
        } else if (eggPlan.equals("none")) {
            event.setHatching(false);
        } else {
            event.setHatching(true);
            event.setNumHatches((byte) 1);
        }
    }

    @EventHandler
    public void onHatch(ThrownEggHatchEvent event) {
        events.add(
                "hatch "
                        + event.isHatching()
                        + (event.isHatching()
                                ? " " + event.getNumHatches() + " " + event.getHatchingType()
                                : ""));
        if (eggPlan.equals("stopped")) {
            event.setHatching(false);
        }
    }
}
