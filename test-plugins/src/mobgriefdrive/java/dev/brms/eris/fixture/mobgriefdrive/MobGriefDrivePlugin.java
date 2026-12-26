// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.mobgriefdrive;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Enderman;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.entity.Snowman;
import org.bukkit.entity.Wither;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.EntityBlockFormEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityInteractEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture (ADR-045): when {@code ErisBot} joins it builds two sets of sealed bedrock pens, one in a
 * protected area and one outside it, and lets the game act in each: mobs summoned from the console
 * and a client that falls and walks. It calls no event. It reports for every pen whether the blocks
 * ever changed, and, at monitor priority, the first event of each class and actor it saw there. The
 * scenario is read from {@code plugins/MobGriefDrive/scenario.txt}: {@code worldguard} or {@code
 * griefprevention}.
 */
public final class MobGriefDrivePlugin extends JavaPlugin implements Listener {

    private static final String BOT = "ErisBot";

    /** The floor of every pen. */
    private static final int Y = 120;

    /** The mobs act for at least this long, and at most four times as long. */
    private static final int WINDOW = 2400;

    private static final String[] NAMES = {
        "wither",
        "enderman takes",
        "enderman leaves",
        "zombie door",
        "ravager crops",
        "ravager leaves",
        "rabbit",
        "sheep",
        "silverfish",
        "cow farmland",
        "cow eggs",
        "player farmland",
        "player eggs",
        "snow golem",
        "wither rose",
        "frost walker",
        "fox berries",
        "silverfish merge",
        "zombie eggs"
    };

    private final Deque<Consumer<Runnable>> steps = new ArrayDeque<>();
    private final List<Pen> pens = new ArrayList<>();
    private Player bot;
    private World world;

    /** A control the plugin under test refuses everywhere, so it is not waited for. */
    private String neverMoves = "";

    /** A protected pen the plugin under test never asks about, so no event is waited for. */
    private String neverAsks = "";

    /** The cues of the last second before the client was lost are sent again when it is back. */
    private static final int REPLAY_TICKS = 20;

    private final Deque<Cue> recent = new ArrayDeque<>();
    private int ticks;
    private int lostAt;

    private record Cue(int at, String text) {}

    private static final class Pen {
        final String area;
        final String name;
        final int x;
        final int z;
        final Map<String, String> events = new LinkedHashMap<>();
        int initial;
        boolean changed;

        Pen(String area, String name, int x, int z) {
            this.area = area;
            this.name = name;
            this.x = x;
            this.z = z;
        }

        String label() {
            return area + " " + name;
        }
    }

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getScheduler().runTaskTimer(this, () -> ticks++, 1, 1);
        say("enabled");
    }

    private void say(String text) {
        getServer().getConsoleSender().sendMessage("grief: " + text);
    }

    // ---- what was asked -------------------------------------------------------------------------

    @EventHandler(priority = EventPriority.MONITOR)
    public void onChange(EntityChangeBlockEvent event) {
        record(
                event,
                event.getEntity(),
                event.getBlock(),
                "to=" + event.getTo(),
                event.isCancelled());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onUse(EntityInteractEvent event) {
        record(event, event.getEntity(), event.getBlock(), "", event.isCancelled());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onForm(EntityBlockFormEvent event) {
        record(
                event,
                event.getEntity(),
                event.getBlock(),
                "to=" + event.getNewState().getType(),
                event.isCancelled());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPhysical(PlayerInteractEvent event) {
        if (event.getAction() == Action.PHYSICAL && event.getClickedBlock() != null) {
            record(
                    event,
                    event.getPlayer(),
                    event.getClickedBlock(),
                    "item="
                            + event.getItem()
                            + " hand="
                            + event.getHand()
                            + " face="
                            + event.getBlockFace(),
                    event.useInteractedBlock() == Event.Result.DENY);
        }
    }

    private void record(Event event, Entity actor, Block block, String detail, boolean cancelled) {
        for (Pen pen : pens) {
            if (Math.abs(block.getX() - pen.x) <= 4 && Math.abs(block.getZ() - pen.z) <= 4) {
                String kind =
                        actor instanceof Enderman
                                ? "+Enderman"
                                : actor instanceof Snowman
                                        ? "+Snowman"
                                        : actor instanceof Wither ? "+Wither" : "";
                String key = event.getEventName() + " " + actor.getType() + kind;
                pen.events.putIfAbsent(key, key + " " + detail + " cancelled=" + cancelled);
                return;
            }
        }
    }

    // ---- the script -----------------------------------------------------------------------------

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        if (!event.getPlayer().getName().equals(BOT)) {
            return;
        }
        if (bot != null) {
            reconnected(event.getPlayer());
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
        for (int i = 0; i < NAMES.length; i++) {
            int column = i % 4;
            int row = i / 4;
            pens.add(new Pen("inside", NAMES[i], 200 + column * 16, 200 + row * 16));
            pens.add(new Pen("outside", NAMES[i], 296 + column * 16, 200 + row * 16));
        }
        then(10, () -> bot.setOp(true));
        for (String command :
                new String[] {
                    "gamerule logAdminCommands false",
                    "gamerule sendCommandFeedback false",
                    "gamerule doWeatherCycle false",
                    "gamerule doDaylightCycle false",
                    "gamerule doMobSpawning false",
                    "gamerule randomTickSpeed 0",
                    "gamerule maxEntityCramming 0",
                    "weather clear",
                    "time set midnight",
                    "difficulty hard",
                }) {
            console(command);
        }
        // A few chunks at a time: one command for the whole area generates them all in one tick,
        // long enough on a loaded machine for the server to time the client out.
        for (int x = 176; x < 368; x += 16) {
            for (int z = 176; z < 272; z += 48) {
                console("forceload add " + x + " " + z + " " + (x + 15) + " " + (z + 47));
                then(20, () -> {});
            }
        }
        then(
                10,
                () -> {
                    bot.setGameMode(GameMode.CREATIVE);
                    bot.teleport(new Location(world, 272.5, Y + 8, 232.5));
                });
        steps.add(this::awaitLoaded);
        console("fill 188 " + Y + " 188 198 " + Y + " 198 minecraft:bedrock");
        console("fill 250 " + Y + " 268 260 " + Y + " 278 minecraft:bedrock");
        then(40, () -> {});
        if (scenario.equals("worldguard")) {
            worldGuard();
        } else {
            // GriefPrevention lets no mob turn farmland to dirt, claimed or not.
            neverMoves = "cow farmland";
            // It refuses the wither's damage, so nothing dies and no rose is asked about.
            neverAsks = "wither rose";
            griefPrevention();
        }
        for (Pen pen : pens) {
            build(pen);
        }
        then(
                40,
                () -> {
                    for (Pen pen : pens) {
                        pen.initial = measure(pen);
                    }
                    bot.setOp(false);
                });
        // WorldGuard caches the bypass permission of an operator for a moment.
        then(100, () -> {});
        for (Pen pen : pens) {
            if (pen.name.startsWith("player ")) {
                falls(pen);
            } else if (pen.name.equals("frost walker")) {
                frostWalk(pen);
            }
        }
        then(
                10,
                () -> {
                    bot.setGameMode(GameMode.CREATIVE);
                    bot.teleport(new Location(world, 272.5, Y + 8, 232.5));
                });
        for (Pen pen : pens) {
            summon(pen);
        }
        then(
                20,
                () -> {
                    for (Pen pen : pens) {
                        if (pen.name.equals("wither rose")) {
                            cue(
                                    "wg: console damage "
                                            + select("pig", pen, 3)
                                            + " 100 minecraft:mob_attack by "
                                            + select("wither", pen, 5));
                        }
                    }
                });
        steps.add(next -> act(0, next));
        then(1, this::report);
        then(1, () -> cue("wg: scenario done"));
        later(40, this::run);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        if (event.getPlayer().getName().equals(BOT)) {
            lostAt = ticks;
        }
    }

    /**
     * The harness joins again after a lost connection, which the client gives up when the server
     * stalls. The script goes on with the new player, which has heard nothing yet. The client acts
     * on a cue as it reads it, so only the cues sent just before the loss can be unanswered.
     */
    private void reconnected(Player player) {
        say("the bot joined again");
        bot = player;
        List<Cue> lost = recent.stream().filter(cue -> cue.at() >= lostAt - REPLAY_TICKS).toList();
        recent.clear();
        bot.sendMessage("wg: welcome");
        lost.forEach(cue -> cue(cue.text()));
    }

    private void cue(String text) {
        // Room for every cue of a second and the steps paused behind them.
        if (recent.size() >= 64) {
            recent.removeFirst();
        }
        recent.addLast(new Cue(ticks, text));
        bot.sendMessage(text);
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

    /** A forceloaded chunk is promoted asynchronously: a marker proves each pen is there. */
    private void awaitLoaded(Runnable next) {
        int missing = 0;
        List<Entity> entities = world.getEntities();
        for (Pen pen : pens) {
            boolean there =
                    entities.stream()
                            .anyMatch(e ->
                                    e.getType() == EntityType.MARKER
                                            && e.getLocation().getBlockX() == pen.x
                                            && e.getLocation().getBlockZ() == pen.z);
            if (!there) {
                missing++;
                cue(
                        "wg: console execute if loaded "
                                + pen.x
                                + " "
                                + Y
                                + " "
                                + pen.z
                                + " run summon minecraft:marker "
                                + pen.x
                                + " "
                                + Y
                                + " "
                                + pen.z);
            }
        }
        if (missing == 0) {
            next.run();
        } else {
            later(60, () -> awaitLoaded(next));
        }
    }

    // ---- protection -----------------------------------------------------------------------------

    private void worldGuard() {
        command("/pos1 188,100,188");
        command("/pos2 260,150,278");
        command("rg define inside");
        for (String flag :
                new String[] {"block-break", "block-place", "interact", "use", "wither-damage"}) {
            command("rg flag inside " + flag + " deny");
        }
    }

    private void griefPrevention() {
        command("adminclaims");
        then(5, () -> bot.getInventory().setItemInMainHand(new ItemStack(Material.GOLDEN_SHOVEL)));
        corner(190, 190);
        corner(258, 276);
        command("basicclaims");
        then(5, () -> bot.getInventory().clear());
    }

    private void corner(int x, int z) {
        then(20, () -> bot.teleport(new Location(world, x - 1.5, Y + 1, z + 0.5, -90f, 30f)));
        then(20, () -> cue("wg: use " + x + " " + Y + " " + z + " 1"));
    }

    // ---- pens -----------------------------------------------------------------------------------

    private void fill(Pen pen, int x1, int y1, int z1, int x2, int y2, int z2, String block) {
        console(
                "fill "
                        + (pen.x + x1)
                        + " "
                        + (Y + y1)
                        + " "
                        + (pen.z + z1)
                        + " "
                        + (pen.x + x2)
                        + " "
                        + (Y + y2)
                        + " "
                        + (pen.z + z2)
                        + " minecraft:"
                        + block);
    }

    private void build(Pen pen) {
        fill(pen, -4, 0, -4, 4, 6, 4, "bedrock hollow");
        fill(pen, -3, 6, -3, 3, 6, 3, "barrier");
        for (int[] corner : new int[][] {{-3, -3}, {-3, 3}, {3, -3}, {3, 3}}) {
            fill(pen, corner[0], 4, corner[1], corner[0], 4, corner[1], "sea_lantern");
        }
        switch (pen.name) {
            case "wither" -> {
                fill(pen, -1, 1, -1, 1, 3, 1, "dirt");
                fill(pen, 0, 1, 0, 0, 3, 0, "air");
            }
            case "enderman takes" -> fill(pen, -3, 1, -3, -1, 1, 3, "dirt");
            case "enderman leaves" -> fill(pen, -3, 0, -3, 3, 0, 3, "stone");
            case "zombie door" -> {
                fill(pen, -3, 1, -3, 3, 5, -1, "bedrock");
                fill(pen, -3, 1, 1, 3, 5, 3, "bedrock");
                fill(pen, 0, 3, 0, 0, 5, 0, "bedrock");
                fill(pen, 0, 1, 0, 0, 1, 0, "oak_door[half=lower,facing=east]");
                fill(pen, 0, 2, 0, 0, 2, 0, "oak_door[half=upper,facing=east]");
            }
            case "ravager crops" -> {
                fill(pen, -3, 0, -3, 3, 0, 3, "farmland[moisture=7]");
                fill(pen, -3, 1, -3, 3, 1, 3, "wheat[age=7]");
            }
            case "ravager leaves" -> fill(pen, 1, 1, -3, 1, 3, 3, "oak_leaves[persistent=true]");
            case "rabbit" -> {
                fill(pen, -3, 0, -3, 3, 0, 3, "farmland[moisture=7]");
                fill(pen, -3, 1, 0, 3, 1, 3, "carrots[age=7]");
            }
            case "sheep" -> fill(pen, -3, 0, -3, 3, 0, 3, "grass_block");
            case "silverfish" -> {
                for (int[] at : new int[][] {{-2, 0}, {2, 0}, {0, -2}, {0, 2}}) {
                    fill(pen, at[0], 1, at[1], at[0], 1, at[1], "infested_stone");
                }
            }
            case "cow farmland", "player farmland" ->
                    fill(pen, -3, 0, -3, 3, 0, 3, "farmland[moisture=7]");
            case "cow eggs", "player eggs" -> {
                fill(pen, -3, 0, -3, 3, 0, 3, "sandstone");
                fill(pen, -3, 1, -3, 3, 1, 3, "turtle_egg[eggs=4]");
            }
            case "wither rose" -> fill(pen, 0, 0, 0, 0, 0, 0, "grass_block");
            case "frost walker" -> {
                fill(pen, -3, 1, -3, 3, 1, 3, "water");
                fill(pen, -3, 1, 0, 3, 1, 0, "stone");
            }
            case "fox berries" -> {
                fill(pen, -3, 0, -3, 3, 0, 3, "grass_block");
                fill(pen, -2, 1, -2, 2, 1, 2, "sweet_berry_bush[age=3]");
                fill(pen, 0, 1, 0, 0, 1, 0, "air");
            }
            // A cell one block wide: whichever side the silverfish picks is stone.
            case "silverfish merge" -> {
                fill(pen, -1, 1, -1, 1, 2, 1, "stone");
                fill(pen, 0, 1, 0, 0, 2, 0, "air");
            }
            case "zombie eggs" -> {
                fill(pen, -3, 0, -3, 3, 0, 3, "sandstone");
                fill(pen, 2, 1, 0, 2, 1, 0, "turtle_egg[eggs=1]");
            }
            default -> {}
        }
    }

    private void mob(Pen pen, String type, double dx, double dy, double dz, String data) {
        console(
                "summon minecraft:"
                        + type
                        + " "
                        + (pen.x + 0.5 + dx)
                        + " "
                        + (Y + 1 + dy)
                        + " "
                        + (pen.z + 0.5 + dz)
                        + " {PersistenceRequired:1b"
                        + data
                        + "}");
    }

    private static String select(String type, Pen pen, int distance) {
        return "@e[type=minecraft:"
                + type
                + ",x="
                + pen.x
                + ",y="
                + (Y + 1)
                + ",z="
                + pen.z
                + ",distance=.."
                + distance
                + ",limit=1]";
    }

    private void summon(Pen pen) {
        switch (pen.name) {
            // Hurt at once: it digs a second later, long before its first random skull, whose
            // explosion would move the blocks without the event.
            case "wither" -> {
                mob(pen, "wither", 0, 0, 0, "");
                console("damage " + select("wither", pen, 6) + " 1 minecraft:generic");
            }
            case "enderman takes" -> {
                for (int i = 0; i < 6; i++) {
                    mob(pen, "enderman", 1 + i % 2, 0, -2 + i % 3 * 2, "");
                }
            }
            case "enderman leaves" -> {
                for (int i = 0; i < 20; i++) {
                    mob(
                            pen,
                            "enderman",
                            -2 + i % 5,
                            0,
                            -2 + i / 5,
                            ",carriedBlockState:{Name:\"minecraft:dirt\"}");
                }
            }
            case "zombie door" -> {
                mob(pen, "villager", 2, 0, 0, ",NoAI:1b,Invulnerable:1b");
                mob(pen, "zombie", -2, 0, 0, ",CanBreakDoors:1b");
            }
            case "ravager crops" -> mob(pen, "ravager", 0, 0, 0, "");
            case "ravager leaves" -> mob(pen, "ravager", -1, 0, 0, ",Motion:[1.0d,0.0d,0.0d]");
            case "rabbit" -> {
                for (int i = 0; i < 8; i++) {
                    mob(pen, "rabbit", -2 + i % 4, 0, -2 + i / 4, ",RabbitType:0");
                }
            }
            case "sheep" -> {
                for (int i = 0; i < 8; i++) {
                    mob(pen, "sheep", -2 + i % 4, 0, -2 + i / 4, ",Age:-24000");
                }
            }
            case "silverfish" -> mob(pen, "silverfish", 0, 0, 0, "");
            case "cow farmland" -> {
                for (int i = 0; i < 4; i++) {
                    mob(pen, "cow", -1.5 + i % 2 * 3, 3, -1.5 + i / 2 * 3, "");
                }
            }
            case "cow eggs" -> {
                for (int i = 0; i < 9; i++) {
                    mob(pen, "cow", -2 + i % 3 * 2, 3, -2 + i / 3 * 2, "");
                }
            }
            case "snow golem" -> mob(pen, "snow_golem", 0, 0, 0, ",NoAI:1b");
            case "wither rose" -> {
                mob(pen, "pig", 0, 0, 0, ",NoAI:1b");
                mob(pen, "wither", -2, 0, 0, ",NoAI:1b,Invulnerable:1b");
            }
            case "fox berries" -> mob(pen, "fox", 0, 0, 0, "");
            case "silverfish merge" -> mob(pen, "silverfish", 0, 0, 0, "");
            case "zombie eggs" -> mob(pen, "zombie", -2, 0, 0, "");
            default -> {}
        }
    }

    /** The bot, a stranger in survival, is lifted and lands again, a real fall. */
    private void falls(Pen pen) {
        boolean eggs = pen.name.equals("player eggs");
        // A trampled egg breaks on a third of the landings.
        for (int i = 0; i < (eggs ? 16 : 3); i++) {
            then(
                    5,
                    () -> {
                        bot.setGameMode(GameMode.SURVIVAL);
                        bot.teleport(new Location(world, pen.x + 0.5, Y + 4, pen.z + 0.5));
                    });
            then(
                    20,
                    () -> {
                        // Onto the eggs while there are some, else onto the floor: a client left
                        // hovering is kicked for flying.
                        boolean egg =
                                world.getBlockAt(pen.x, Y + 1, pen.z).getType()
                                        == Material.TURTLE_EGG;
                        double floor = egg ? Y + 1.4375 : eggs ? Y + 1.0 : Y + 0.9375;
                        cue("wg: fall " + floor);
                    });
            then(
                    15,
                    () -> {
                        // Creative is never kicked for floating.
                        bot.setGameMode(GameMode.CREATIVE);
                        sample(pen);
                    });
        }
    }

    private void frostWalk(Pen pen) {
        then(
                10,
                () -> {
                    bot.setGameMode(GameMode.SURVIVAL);
                    bot.teleport(new Location(world, pen.x - 2.5, Y + 2, pen.z + 0.5));
                });
        // Not the /item command: chat turns its "armor.feet" into a link and cuts the cue.
        then(
                5,
                () -> {
                    ItemStack boots = new ItemStack(Material.DIAMOND_BOOTS);
                    boots.addUnsafeEnchantment(Enchantment.FROST_WALKER, 2);
                    bot.getInventory().setBoots(boots);
                });
        then(20, () -> cue("wg: walk " + (pen.x + 2.5) + " " + (pen.z + 0.5) + " griefdone"));
        then(20, () -> sample(pen));
        then(20, () -> sample(pen));
        then(5, () -> bot.getInventory().setBoots(null));
    }

    // ---- the window -----------------------------------------------------------------------------

    private void act(int ticks, Runnable next) {
        boolean all = true;
        for (Pen pen : pens) {
            sample(pen);
            // A control has to change; a protected pen has to have been asked about.
            if (pen.area.equals("outside")
                    ? !pen.changed && !pen.name.equals(neverMoves)
                    : pen.events.isEmpty() && !pen.name.equals(neverAsks)) {
                all = false;
            }
        }
        if (ticks >= 4 * WINDOW || (all && ticks >= WINDOW)) {
            next.run();
            return;
        }
        if (ticks % 200 == 100) {
            for (Pen pen : pens) {
                if (pen.changed) {
                    continue;
                }
                if (pen.name.equals("silverfish")) {
                    cue(
                            "wg: console damage "
                                    + select("silverfish", pen, 6)
                                    + " 0.1 minecraft:magic");
                } else if (pen.name.equals("wither")) {
                    cue("wg: console damage " + select("wither", pen, 6) + " 1 minecraft:generic");
                } else if (pen.name.equals("ravager leaves")) {
                    cue(
                            "wg: console data merge entity "
                                    + select("ravager", pen, 6)
                                    + " {Motion:[1.0d,0.0d,0.0d]}");
                }
            }
        }
        later(10, () -> act(ticks + 10, next));
    }

    /** A number that moves when the pen's action happened. */
    private int measure(Pen pen) {
        return switch (pen.name) {
            case "wither", "enderman takes", "enderman leaves" -> count(pen, 1, 5, Material.DIRT);
            case "zombie door" -> count(pen, 1, 2, Material.OAK_DOOR);
            case "ravager crops" -> count(pen, 1, 1, Material.WHEAT);
            case "ravager leaves" -> count(pen, 1, 3, Material.OAK_LEAVES);
            case "rabbit" -> states(pen, 1, Material.CARROTS, "age=");
            case "sheep" -> count(pen, 0, 0, Material.GRASS_BLOCK);
            case "silverfish" -> count(pen, 1, 5, Material.INFESTED_STONE);
            case "cow farmland", "player farmland" -> count(pen, 0, 0, Material.FARMLAND);
            case "cow eggs", "player eggs" -> states(pen, 1, Material.TURTLE_EGG, "eggs=");
            case "snow golem" -> count(pen, 1, 1, Material.SNOW);
            case "wither rose" -> count(pen, 1, 1, Material.WITHER_ROSE);
            case "frost walker" -> count(pen, 1, 1, Material.FROSTED_ICE);
            case "fox berries" -> states(pen, 1, Material.SWEET_BERRY_BUSH, "age=");
            case "silverfish merge" -> count(pen, 1, 2, Material.INFESTED_STONE);
            case "zombie eggs" -> states(pen, 1, Material.TURTLE_EGG, "eggs=");
            default -> 0;
        };
    }

    private void sample(Pen pen) {
        pen.changed |= measure(pen) != pen.initial;
    }

    private int count(Pen pen, int from, int to, Material material) {
        int found = 0;
        for (int x = pen.x - 3; x <= pen.x + 3; x++) {
            for (int z = pen.z - 3; z <= pen.z + 3; z++) {
                for (int y = Y + from; y <= Y + to; y++) {
                    if (world.getBlockAt(x, y, z).getType() == material) {
                        found++;
                    }
                }
            }
        }
        return found;
    }

    /** The sum of one numeric property over the blocks of a material in one layer. */
    private int states(Pen pen, int layer, Material material, String property) {
        int sum = 0;
        for (int x = pen.x - 3; x <= pen.x + 3; x++) {
            for (int z = pen.z - 3; z <= pen.z + 3; z++) {
                Block block = world.getBlockAt(x, Y + layer, z);
                if (block.getType() == material) {
                    String state = block.getBlockData().getAsString();
                    int at = state.indexOf(property) + property.length();
                    sum += 1 + Character.digit(state.charAt(at), 10);
                }
            }
        }
        return sum;
    }

    private void report() {
        for (Pen pen : pens) {
            List<String> events = new ArrayList<>(pen.events.values());
            // The order of the events matters where one act asks twice (farmland).
            if (!pen.name.endsWith("farmland")) {
                events.sort(null);
            }
            String drops = "";
            if (pen.name.equals("wither rose")) {
                drops =
                        " roseItem="
                                + world.getEntities().stream()
                                        .anyMatch(e ->
                                                e instanceof Item item
                                                        && item.getItemStack().getType()
                                                                == Material.WITHER_ROSE
                                                        && Math.abs(
                                                                        e.getLocation().getBlockX()
                                                                                - pen.x)
                                                                <= 4
                                                        && Math.abs(
                                                                        e.getLocation().getBlockZ()
                                                                                - pen.z)
                                                                <= 4);
            }
            say(pen.label() + ": changed=" + pen.changed + drops + " events=" + events);
        }
    }

    // ---- the step queue -------------------------------------------------------------------------

    /** The script waits while the client is gone. */
    private void later(int ticks, Runnable action) {
        Bukkit.getScheduler()
                .runTaskLater(
                        this,
                        () -> {
                            if (bot.isOnline()) {
                                action.run();
                            } else {
                                later(20, action);
                            }
                        },
                        ticks);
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
        then(3, () -> cue("wg: console " + command));
    }

    private void command(String line) {
        then(10, () -> bot.performCommand(line));
    }
}
