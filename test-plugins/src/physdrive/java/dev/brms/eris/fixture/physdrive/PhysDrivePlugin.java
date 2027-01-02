// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.physdrive;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.TreeMap;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Item;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockPhysicsEvent;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture (ADR-071 track H1): builds small scenes without updates, changes one block with them and
 * records every {@code BlockPhysicsEvent} inside the scene, once with the listener accepting and
 * once with it cancelling. It calls no event. Identical rows that follow each other are written
 * once: Paper asks twice for one update of {@code updateNeighborsAt}.
 */
public final class PhysDrivePlugin extends JavaPlugin implements Listener {

    private static final int Y = 200;
    private static final int SPAN = 16;

    private record Step(int delay, Runnable run) {}

    private final Deque<Step> steps = new ArrayDeque<>();
    private final List<String> seen = new ArrayList<>();
    private World world;
    private boolean recording;
    private String mode = "accept";
    private int scene;
    private int ox;
    private int oz;

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        say("enabled");
        later(100, this::start);
    }

    private void say(String text) {
        getServer().getConsoleSender().sendMessage("phys: " + text);
    }

    private void later(int ticks, Runnable run) {
        getServer().getScheduler().runTaskLater(this, run, ticks);
    }

    private void then(int delay, Runnable run) {
        steps.add(new Step(delay, run));
    }

    private void next() {
        Step step = steps.poll();
        if (step != null) {
            later(
                    step.delay(),
                    () -> {
                        step.run().run();
                        next();
                    });
        }
    }

    private void start() {
        world = Bukkit.getWorlds().get(0);
        console("gamerule randomTickSpeed 0");
        console("gamerule doMobSpawning false");
        console("weather clear");
        console("forceload add 0 0 127 127");
        for (String mode : new String[] {"accept", "cancel"}) {
            sand(mode);
            torch(mode);
            dust(mode);
            plant(mode);
            portal(mode);
            water(mode);
            rail(mode);
            observer(mode);
        }
        bush("accept");
        door("accept");
        doorHalf("accept");
        bed("accept");
        // Only the neighbour updates refused, then only the sites where a block is its own cause.
        for (String mode : new String[] {"neighbour", "self"}) {
            bush(mode);
            door(mode);
            doorHalf(mode);
            bed(mode);
            plant(mode);
            portal(mode);
            rail(mode);
        }
        then(1, () -> say("done"));
        next();
    }

    private void console(String command) {
        Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command);
    }

    private Block at(int x, int y, int z) {
        return world.getBlockAt(ox + x, Y + y, oz + z);
    }

    /** Places without any update, as the scene's setup. */
    private void put(int x, int y, int z, String data) {
        at(x, y, z).setBlockData(Bukkit.createBlockData("minecraft:" + data), false);
    }

    private void change(int x, int y, int z, String data) {
        at(x, y, z).setBlockData(Bukkit.createBlockData("minecraft:" + data), true);
    }

    private void scene(String mode, String name, Runnable build, Runnable act, String... watch) {
        then(
                2,
                () -> {
                    int index = scene++;
                    ox = 4 + (index % 5) * SPAN;
                    oz = 4 + (index / 5) * SPAN;
                    // Catches what falls, so that a drop is counted on both servers.
                    for (int x = -2; x <= 8; x++) {
                        for (int z = -2; z <= 2; z++) {
                            put(x, -4, z, "stone");
                        }
                    }
                    build.run();
                });
        then(
                5,
                () -> {
                    seen.clear();
                    this.mode = mode;
                    recording = true;
                    act.run();
                });
        then(
                80,
                () -> {
                    recording = false;
                    StringBuilder state = new StringBuilder();
                    for (String spot : watch) {
                        String[] p = spot.split(",");
                        state.append(spot)
                                .append('=')
                                .append(
                                        at(
                                                        Integer.parseInt(p[0]),
                                                        Integer.parseInt(p[1]),
                                                        Integer.parseInt(p[2]))
                                                .getBlockData()
                                                .getAsString())
                                .append(' ');
                    }
                    say(
                            name
                                    + " "
                                    + mode
                                    + ": "
                                    + state
                                    + "drops="
                                    + drops()
                                    + " events="
                                    + seen.size()
                                    + " "
                                    + seen);
                });
    }

    /** What lies in the scene, removed so that no later scene sees it. */
    private String drops() {
        TreeMap<String, Integer> found = new TreeMap<>();
        for (org.bukkit.entity.Entity entity : world.getEntities()) {
            int x = entity.getLocation().getBlockX() - ox;
            int z = entity.getLocation().getBlockZ() - oz;
            if (x < -3 || x > 9 || z < -3 || z > 9) {
                continue;
            }
            if (entity instanceof Item item) {
                found.merge(
                        item.getItemStack().getType().name(),
                        item.getItemStack().getAmount(),
                        Integer::sum);
                entity.remove();
            }
        }
        return found.toString();
    }

    private String spot(Block block) {
        return (block.getX() - ox) + "," + (block.getY() - Y) + "," + (block.getZ() - oz);
    }

    @EventHandler
    public void on(BlockPhysicsEvent event) {
        if (!recording) {
            return;
        }
        Block block = event.getBlock();
        int x = block.getX() - ox;
        int y = block.getY() - Y;
        int z = block.getZ() - oz;
        if (x < -3 || x > 9 || z < -3 || z > 9 || y < -5 || y > 8) {
            return;
        }
        String row =
                event.getChangedType().name()
                        + "@"
                        + spot(block)
                        + "<"
                        + spot(event.getSourceBlock());
        if (seen.isEmpty() || !seen.get(seen.size() - 1).equals(row)) {
            seen.add(row);
        }
        boolean self = event.getSourceBlock().equals(block);
        if (mode.equals("cancel")
                || mode.equals("self") && self
                || mode.equals("neighbour") && !self) {
            event.setCancelled(true);
        }
    }

    // ---- the scenes -------------------------------------------------------------------------

    private void sand(String mode) {
        scene(
                mode,
                "sand",
                () -> {
                    put(0, -3, 0, "stone");
                    put(0, 0, 0, "stone");
                    put(0, 1, 0, "sand");
                },
                () -> change(0, 0, 0, "air"),
                "0,0,0",
                "0,1,0",
                "0,-2,0");
    }

    private void torch(String mode) {
        scene(
                mode,
                "torch",
                () -> {
                    put(0, 0, 0, "stone");
                    put(0, 1, 0, "torch");
                },
                () -> change(0, 0, 0, "air"),
                "0,0,0",
                "0,1,0");
    }

    private void dust(String mode) {
        scene(
                mode,
                "dust",
                () -> {
                    for (int x = 0; x <= 4; x++) {
                        put(x, 0, 0, "stone");
                        if (x > 0) {
                            put(x, 1, 0, "redstone_wire[east=side,west=side]");
                        }
                    }
                },
                () -> change(0, 1, 0, "redstone_block"),
                "1,1,0",
                "4,1,0");
    }

    private void plant(String mode) {
        scene(
                mode,
                "plant",
                () -> {
                    put(0, 0, 0, "grass_block");
                    put(0, 1, 0, "sunflower[half=lower]");
                    put(0, 2, 0, "sunflower[half=upper]");
                },
                () -> change(0, 0, 0, "air"),
                "0,1,0",
                "0,2,0");
    }

    private void portal(String mode) {
        scene(
                mode,
                "portal",
                () -> {
                    for (int x = 0; x <= 3; x++) {
                        for (int y = 0; y <= 4; y++) {
                            boolean edge = x == 0 || x == 3 || y == 0 || y == 4;
                            put(x, y, 0, edge ? "obsidian" : "nether_portal[axis=x]");
                        }
                    }
                },
                () -> change(0, 2, 0, "air"),
                "1,1,0",
                "2,2,0",
                "2,3,0");
    }

    private void water(String mode) {
        scene(
                mode,
                "water",
                () -> {
                    for (int x = -1; x <= 5; x++) {
                        put(x, 0, 0, "stone");
                        put(x, 1, -1, "stone");
                        put(x, 1, 1, "stone");
                    }
                    put(-1, 1, 0, "stone");
                    put(5, 1, 0, "stone");
                },
                () -> change(0, 1, 0, "water"),
                "0,1,0",
                "1,1,0",
                "4,1,0");
    }

    private void rail(String mode) {
        scene(
                mode,
                "rail",
                () -> {
                    for (int x = 0; x <= 2; x++) {
                        put(x, 0, 0, "stone");
                        put(x, 1, 0, "rail[shape=east_west]");
                    }
                },
                () -> change(1, 0, 0, "air"),
                "0,1,0",
                "1,1,0",
                "2,1,0");
    }

    private void observer(String mode) {
        scene(
                mode,
                "observer",
                () -> {
                    put(1, 0, 0, "stone");
                    put(2, 0, 0, "stone");
                    put(1, 1, 0, "observer[facing=west]");
                    put(2, 1, 0, "redstone_lamp");
                },
                () -> change(0, 1, 0, "stone"),
                "1,1,0",
                "2,1,0");
    }

    private void bush(String mode) {
        scene(
                mode,
                "bush",
                () -> {
                    put(0, 0, 0, "grass_block");
                    put(0, 1, 0, "poppy");
                },
                () -> change(0, 0, 0, "air"),
                "0,1,0");
    }

    private void door(String mode) {
        scene(mode, "door", this::standingDoor, () -> change(0, 0, 0, "air"), "0,1,0", "0,2,0");
    }

    private void doorHalf(String mode) {
        scene(mode, "doorhalf", this::standingDoor, () -> change(0, 2, 0, "air"), "0,1,0", "0,2,0");
    }

    private void standingDoor() {
        put(0, 0, 0, "stone");
        put(0, 1, 0, "oak_door[half=lower]");
        put(0, 2, 0, "oak_door[half=upper]");
    }

    private void bed(String mode) {
        scene(
                mode,
                "bed",
                () -> {
                    put(0, 0, 0, "stone");
                    put(1, 0, 0, "stone");
                    put(0, 1, 0, "red_bed[part=foot,facing=east]");
                    put(1, 1, 0, "red_bed[part=head,facing=east]");
                },
                () -> change(0, 1, 0, "air"),
                "0,1,0",
                "1,1,0");
    }
}
