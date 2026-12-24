// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.hangingdrive;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture (ADR-039 T4): when {@code ErisBot} joins it stages hangings, armor stands and end
 * crystals on a stone platform in the sky, in a protected area and in an unprotected one, and
 * reports what is left. It calls no event. Entities are summoned from the console; placing, hitting
 * and shooting are real packets of the client, asked of the harness through chat cues ({@code wg:
 * use}, {@code wg: attack}, {@code wg: shoot}); explosions are primed TNT and the support is
 * removed with {@code /setblock}. The scenario is read from {@code
 * plugins/HangingDrive/scenario.txt}: {@code worldguard} or {@code griefprevention}.
 */
public final class HangingDrivePlugin extends JavaPlugin implements Listener {

    private static final String BOT = "ErisBot";
    private static final int Y = 208;

    /** The wall of the cases inside the area, and the wall outside it. */
    private static final int INSIDE = 220;

    private static final int OUTSIDE = 250;

    private final Deque<Consumer<Runnable>> steps = new ArrayDeque<>();
    private Player bot;
    private World world;

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        say("enabled");
    }

    private void say(String text) {
        getServer().getConsoleSender().sendMessage("hanging: " + text);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        if (!event.getPlayer().getName().equals(BOT)) {
            return;
        }
        bot = event.getPlayer();
        world = bot.getWorld();
        bot.sendMessage("wg: welcome");
        String scenario;
        try {
            scenario = Files.readString(Path.of(getDataFolder().getPath(), "scenario.txt")).trim();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        then(
                20,
                () -> {
                    bot.setGameMode(GameMode.SURVIVAL);
                    floor();
                    bot.teleport(new Location(world, 236.5, Y + 1, 186.5));
                    bot.setOp(true);
                });
        // One real step of the client, so that the chunks around the stages count as loaded.
        then(40, () -> bot.sendMessage("wg: walk 237.5 186.5 hangingdone"));
        for (String command :
                new String[] {
                    "gamerule logAdminCommands false",
                    "gamerule doWeatherCycle false",
                    "gamerule doDaylightCycle false",
                    "gamerule doMobSpawning false",
                    "gamerule randomTickSpeed 0",
                    "weather clear",
                    "time set noon",
                    "difficulty normal"
                }) {
            console(command);
        }
        if (scenario.equals("worldguard")) {
            worldGuard();
        } else {
            griefPrevention();
        }
        // Before the other cases: the last of those kills the bot.
        if (scenario.equals("worldguard")) {
            tntCases();
        }
        cases("inside", INSIDE);
        cases("outside", OUTSIDE);
        then(1, () -> bot.sendMessage("wg: scenario done"));
        // Not from inside the join event: the stage starts once the player is settled.
        later(40, this::run);
    }

    /** The walking client reports that its step ended. */
    @Override
    public boolean onCommand(
            org.bukkit.command.CommandSender sender,
            org.bukkit.command.Command command,
            String label,
            String[] args) {
        return true;
    }

    // ---- the step queue -----------------------------------------------------------------------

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
                getLogger().log(java.util.logging.Level.WARNING, "step", t);
            }
            later(ticksAfter, next);
        });
    }

    private void console(String command) {
        then(6, () -> bot.sendMessage("wg: console " + command));
    }

    private void command(String line) {
        then(10, () -> bot.performCommand(line));
    }

    // ---- protection -----------------------------------------------------------------------------

    private void floor() {
        for (int x = 200; x <= 270; x++) {
            for (int z = 180; z <= 300; z++) {
                world.getBlockAt(x, Y - 1, z).setType(Material.OBSIDIAN);
                world.getBlockAt(x, Y, z).setType(Material.OBSIDIAN);
            }
        }
    }

    /** A second floor for the TNT stages, far enough apart that no blast reaches another. */
    private void tntFloor() {
        for (int x = 280; x <= 325; x++) {
            for (int z = 190; z <= 330; z++) {
                world.getBlockAt(x, Y - 1, z).setType(Material.OBSIDIAN);
                world.getBlockAt(x, Y, z).setType(Material.OBSIDIAN);
            }
        }
    }

    private void region(String name, int z) {
        command("/pos1 300," + (Y - 1) + "," + (z - 4));
        command("/pos2 310," + (Y + 10) + "," + (z + 4));
        command("rg define " + name);
    }

    private void tntRegions() {
        region("mine", 200);
        region("border", 230);
        region("theirs", 260);
        region("summoned", 320);
        // Lets a stranger light the TNT; not "tnt allow", which the break check reads too.
        command("rg flag theirs interact allow");
        for (String mine : new String[] {"mine", "border", "summoned"}) {
            then(
                    10,
                    () ->
                            bot.performCommand(
                                    "rg addmember " + mine + " uuid:" + bot.getUniqueId()));
        }
    }

    private void worldGuard() {
        command("/pos1 210," + (Y - 1) + ",190");
        command("/pos2 228," + (Y + 10) + ",300");
        command("rg define inside");
        command("rg flag inside other-explosion deny");
        // Only a filled frame reaches this flag; without its item a visitor would be refused.
        command("rg flag inside item-frame-rotation allow");
        then(1, this::tntFloor);
        tntRegions();
        // WorldGuard caches the bypass permission of an operator for a moment.
        then(80, () -> bot.setOp(false));
    }

    private void griefPrevention() {
        command("adminclaims");
        then(5, () -> bot.getInventory().setItemInMainHand(new ItemStack(Material.GOLDEN_SHOVEL)));
        corner(210, 190);
        corner(228, 300);
        command("basicclaims");
        then(80, () -> bot.setOp(false));
    }

    private void corner(int x, int z) {
        then(20, () -> bot.teleport(new Location(world, x - 1.5, Y + 1, z + 0.5, -90f, 30f)));
        then(20, () -> bot.sendMessage("wg: use " + x + " " + Y + " " + z + " 1"));
    }

    // ---- TNT (ADR-039 section 5) ----------------------------------------------------------------

    private void tntCases() {
        light("tnt member own region", 303, 200);
        // TNT one block outside the region, the weak block just inside it.
        light("tnt member beside border", 299, 230);
        light("tnt stranger interact allow", 303, 260);
        light("tnt stranger outside", 303, 290);
        summoned("tnt summoned in region", 303, 320);
    }

    /** TNT with one weak block right beside it, east. */
    private void charge(int x, int z, boolean placeTnt) {
        then(
                10,
                () -> {
                    if (placeTnt) {
                        world.getBlockAt(x, Y + 1, z).setType(Material.TNT);
                    }
                    world.getBlockAt(x + 1, Y + 1, z).setType(Material.DIRT);
                });
    }

    /**
     * Twelve blocks west of the stage, out of harm, with a movement packet so that the server ticks
     * the chunks of the stage.
     */
    private void retreat(int x, int z) {
        then(10, () -> bot.teleport(new Location(world, x - 12.5, Y + 1, z + 0.5)));
        then(
                10,
                () -> bot.sendMessage("wg: walk " + (x - 11.5) + " " + (z + 0.5) + " hangingdone"));
    }

    /** The bot lights the TNT with flint and steel, a real right click. */
    private void light(String label, int x, int z) {
        retreat(x, z);
        charge(x, z, true);
        then(
                30,
                () -> {
                    bot.getInventory().clear();
                    bot.getInventory().setItemInMainHand(new ItemStack(Material.FLINT_AND_STEEL));
                    bot.teleport(new Location(world, x - 2.5, Y + 1, z + 0.5, -90f, 30f));
                });
        then(10, () -> bot.sendMessage("wg: use " + x + " " + (Y + 1) + " " + z + " 1"));
        then(
                10,
                () ->
                        say(
                                label
                                        + " lit: "
                                        + (world.getBlockAt(x, Y + 1, z).getType()
                                                != Material.TNT)));
        retreat(x, z);
        // Longer than the fuse of eighty ticks.
        then(130, () -> {});
        blast(label, x, z);
    }

    /** TNT nobody lit: the console summons it inside the member's region. */
    private void summoned(String label, int x, int z) {
        retreat(x, z);
        charge(x, z, false);
        console("summon minecraft:tnt " + x + " " + (Y + 1) + " " + z + " {fuse:20}");
        then(130, () -> {});
        blast(label, x, z);
    }

    private void blast(String label, int x, int z) {
        then(
                2,
                () -> {
                    int left = 0;
                    for (Entity entity : near(x, z)) {
                        if (entity.getType() == EntityType.TNT) {
                            left++;
                        }
                    }
                    say(
                            label
                                    + ": unexploded="
                                    + left
                                    + " block="
                                    + (world.getBlockAt(x + 1, Y + 1, z).getType() == Material.DIRT
                                            ? "stays"
                                            : "broken"));
                });
    }

    // ---- cases ----------------------------------------------------------------------------------

    private void cases(String area, int wall) {
        int z = 194;
        place(area + " place frame", wall, z, Material.ITEM_FRAME);
        place(area + " place painting", wall, z += 8, Material.PAINTING);
        hit(area + " hit empty frame", wall, z += 8, "item_frame", "", 1);
        hit(area + " hit framed item", wall, z += 8, "item_frame", framed(), 1);
        rotate(area, wall, z += 8);
        hit(area + " hit painting", wall, z += 8, "painting", "", 1);
        shoot(area + " shoot framed item", wall, z += 8, "item_frame", framed());
        shoot(area + " shoot painting", wall, z += 8, "painting", "");
        hit(area + " hit stand", wall, z += 8, "armor_stand", "", 2);
        support(area + " support removed", wall, z += 8);
        explosion(area + " explosion", wall, z += 10);
        hit(area + " hit crystal", wall, z + 14, "end_crystal", "", 1);
    }

    private static String framed() {
        return "Item:{id:\"minecraft:diamond\",count:1},";
    }

    /** A wall three wide and four high at {@code x}, facing the bot in the west. */
    private void wall(int x, int z) {
        park(z);
        then(
                2,
                () -> {
                    for (int dz = -1; dz <= 1; dz++) {
                        for (int y = Y + 1; y <= Y + 4; y++) {
                            world.getBlockAt(x, y, z + dz).setType(Material.OBSIDIAN);
                        }
                    }
                });
    }

    private void clear(int x, int z) {
        then(
                5,
                () -> {
                    for (Entity entity : near(x, z)) {
                        entity.remove();
                    }
                });
    }

    /** Summons a hanging on the west face of the wall, or a stand or crystal in front of it. */
    private void summon(String type, int x, int z, String data) {
        String at = (x - 1) + " " + (Y + 2) + " " + z;
        String tile = "TileX:" + (x - 1) + ",TileY:" + (Y + 2) + ",TileZ:" + z;
        String nbt =
                switch (type) {
                    case "item_frame" -> "{" + data + "Facing:4b," + tile + "}";
                    case "painting" -> "{variant:\"minecraft:kebab\",facing:1b," + tile + "}";
                    default -> "{}";
                };
        if (type.equals("armor_stand") || type.equals("end_crystal")) {
            at = (x - 1) + " " + (Y + 1) + " " + z;
        }
        console("summon minecraft:" + type + " " + at + " " + nbt);
    }

    private void stand(int x, int z, String item) {
        then(
                20,
                () -> {
                    bot.getInventory().clear();
                    if (item != null) {
                        bot.getInventory()
                                .setItemInMainHand(new ItemStack(Material.matchMaterial(item)));
                    }
                    bot.teleport(new Location(world, x - 3.5, Y + 1, z + 0.5, -90f, 0f));
                });
    }

    /**
     * Out of pickup and blast range but beside the case: the harness simulates four chunks, so
     * entities far from the bot would not tick and a summon there could not find its chunk. The
     * step after the teleport is a real movement packet, as a vanilla client sends one: without it
     * a headless client leaves the server's idea of which chunks to tick behind.
     */
    private void park(int z) {
        then(30, () -> bot.teleport(new Location(world, 236.5, Y + 1, z + 0.5)));
        then(30, () -> bot.sendMessage("wg: walk 237.5 " + (z + 0.5) + " hangingdone"));
    }

    private void place(String label, int x, int z, Material material) {
        wall(x, z);
        clear(x, z);
        stand(x, z, material.getKey().toString());
        then(15, () -> bot.sendMessage("wg: use " + x + " " + (Y + 2) + " " + z + " 4"));
        then(2, () -> say(label + " hand: " + bot.getInventory().getItemInMainHand().getAmount()));
        park(z);
        report(label, x, z);
    }

    private void hit(String label, int x, int z, String type, String data, int times) {
        wall(x, z);
        clear(x, z);
        summon(type, x, z, data);
        stand(x, z, null);
        then(
                8,
                () -> {
                    Entity target = target(x, z, type);
                    if (target == null) {
                        say(label + ": no target");
                        return;
                    }
                    bot.sendMessage("wg: attack " + target.getEntityId() + " " + times);
                });
        // The client reads for a quarter of a second before its first click.
        then(20, () -> {});
        park(z);
        report(label, x, z);
    }

    /**
     * Right clicks a filled frame. The console asks the game whether the item turned, since the API
     * under test has no rotation accessor, and the answer is broadcast.
     */
    private void rotate(String area, int x, int z) {
        String label = area + " rotate framed item";
        wall(x, z);
        clear(x, z);
        summon("item_frame", x, z, framed());
        stand(x, z, null);
        then(
                8,
                () -> {
                    Entity target = target(x, z, "item_frame");
                    if (target == null) {
                        say(label + ": no target");
                        return;
                    }
                    bot.sendMessage("wg: click " + target.getEntityId());
                });
        then(20, () -> {});
        String frame =
                "@e[type=minecraft:item_frame,x="
                        + (x - 1)
                        + ",y="
                        + (Y + 2)
                        + ",z="
                        + z
                        + ",distance=..1.5,nbt={ItemRotation:1b}]";
        console("execute if entity " + frame + " run tellraw @a \"turned_" + area + "\"");
        console("execute unless entity " + frame + " run tellraw @a \"unturned_" + area + "\"");
        park(z);
        report(label, x, z);
    }

    private void shoot(String label, int x, int z, String type, String data) {
        wall(x, z);
        clear(x, z);
        summon(type, x, z, data);
        then(
                20,
                () -> {
                    bot.getInventory().clear();
                    bot.getInventory().setItemInMainHand(new ItemStack(Material.BOW));
                    bot.getInventory().setItem(9, new ItemStack(Material.ARROW, 4));
                    bot.teleport(new Location(world, x - 4.5, Y + 1, z + 0.5, -90f, 0f));
                });
        // A full draw, the release and the flight.
        then(60, () -> bot.sendMessage("wg: shoot -90 0"));
        park(z);
        report(label, x, z);
    }

    private void support(String label, int x, int z) {
        wall(x, z);
        clear(x, z);
        summon("item_frame", x, z, framed());
        console("setblock " + x + " " + (Y + 2) + " " + z + " air");
        // The game tests the support of a hanging every hundred ticks.
        then(130, () -> {});
        report(label, x, z);
    }

    private void explosion(String label, int x, int z) {
        wall(x, z);
        clear(x, z);
        summon("item_frame", x, z, framed());
        then(
                5,
                () -> {
                    Location at = new Location(world, x - 1.5, Y + 1, z + 1.5);
                    world.getBlockAt(x - 1, Y + 1, z + 1).setType(Material.AIR);
                    say(label + " primed at " + at.getBlockX() + " " + at.getBlockZ());
                });
        console("summon minecraft:tnt " + (x - 2) + " " + (Y + 1) + " " + (z + 1) + " {fuse:10}");
        then(40, () -> {});
        report(label, x, z);
    }

    // ---- observation ----------------------------------------------------------------------------

    private List<Entity> near(int x, int z) {
        List<Entity> found = new ArrayList<>();
        for (Entity entity : world.getEntities()) {
            if (entity.equals(bot)) {
                continue;
            }
            Location at = entity.getLocation();
            if (Math.abs(at.getX() - x) < 6 && Math.abs(at.getZ() - z - 0.5) < 3.5) {
                found.add(entity);
            }
        }
        return found;
    }

    private Entity target(int x, int z, String type) {
        for (Entity entity : near(x, z)) {
            if (entity.getType().getKey().getKey().equals(type)) {
                return entity;
            }
        }
        return null;
    }

    private void report(String label, int x, int z) {
        then(
                2,
                () -> {
                    int frames = 0;
                    int paintings = 0;
                    int stands = 0;
                    int crystals = 0;
                    List<String> items = new ArrayList<>();
                    for (Entity entity : near(x, z)) {
                        EntityType type = entity.getType();
                        if (type == EntityType.ITEM_FRAME) {
                            frames++;
                        } else if (type == EntityType.PAINTING) {
                            paintings++;
                        } else if (type == EntityType.ARMOR_STAND) {
                            stands++;
                        } else if (type == EntityType.END_CRYSTAL) {
                            crystals++;
                        } else if (entity instanceof Item item) {
                            ItemStack stack = item.getItemStack();
                            items.add(
                                    stack.getType().name().toLowerCase(Locale.ROOT)
                                            + "x"
                                            + stack.getAmount());
                        }
                    }
                    items.sort(null);
                    say(
                            label
                                    + ": frames="
                                    + frames
                                    + " paintings="
                                    + paintings
                                    + " stands="
                                    + stands
                                    + " crystals="
                                    + crystals
                                    + " drops="
                                    + items);
                });
    }
}
