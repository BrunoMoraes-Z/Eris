// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.firedrive;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture (ADR-039): when {@code ErisBot} joins it stages fire on a stone platform in the sky and
 * reports what is left. It calls no event. Fire and lava are placed with the console {@code
 * /setblock}, lightning and fireballs with {@code /summon}, and flint and steel, fire charges and
 * the GriefPrevention claim corners are real right clicks of the client; both are asked of the
 * harness through chat cues ({@code wg: console ...}, {@code wg: use ...}). The blocks of the stage
 * itself are set with the API. The {@code fireprobe} fixture records the events.
 *
 * <p>The scenario is read from {@code plugins/FireDrive/scenario.txt}: {@code worldguard}, {@code
 * griefprevention} or {@code fields}.
 *
 * <p>Fire is random, so a stage is never judged by a time: the driver waits until the unprotected
 * stages have visibly burned (with a bound) and then as long again as a protected stage needs.
 */
public final class FireDrivePlugin extends JavaPlugin implements Listener {

    private static final String BOT = "ErisBot";
    private static final int Y = 208;

    /** The row of the protected stages: fire sources at this z, what they threaten behind it. */
    private static final int IN = 200;

    /** The same stages again, unprotected. */
    private static final int OUT = 232;

    private final Deque<Consumer<Runnable>> steps = new ArrayDeque<>();
    private Player bot;
    private World world;

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        say("enabled");
    }

    private void say(String text) {
        getServer().getConsoleSender().sendMessage("fire: " + text);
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
                    bot.teleport(new Location(world, 260.5, Y + 1, 216.5));
                    bot.setOp(true);
                });
        settle();
        // Fire only; nothing else in the world may change a stage.
        for (String command :
                new String[] {
                    "gamerule logAdminCommands false",
                    "gamerule doFireTick true",
                    "gamerule doWeatherCycle false",
                    "gamerule doDaylightCycle false",
                    "gamerule doMobSpawning false",
                    // Lava lights fire on random ticks; fire itself runs on scheduled ticks.
                    "gamerule randomTickSpeed 300",
                    "weather clear",
                    "time set noon",
                    "difficulty hard"
                }) {
            console(command);
        }
        switch (scenario) {
            case "worldguard" -> worldGuard();
            case "griefprevention" -> griefPrevention();
            default -> fields();
        }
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

    // ---- the step queue -------------------------------------------------------------------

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

    /** Waits until {@code done} or {@code maxTicks}, whichever comes first. */
    private void await(int maxTicks, BooleanSupplier done) {
        steps.add(
                new Consumer<Runnable>() {
                    private int waited;

                    @Override
                    public void accept(Runnable next) {
                        if (waited >= maxTicks || done.getAsBoolean()) {
                            next.run();
                            return;
                        }
                        waited += 20;
                        later(20, () -> accept(next));
                    }
                });
    }

    private void console(String command) {
        then(6, () -> bot.sendMessage("wg: console " + command));
    }

    private void command(String line) {
        then(10, () -> bot.performCommand(line));
    }

    private void probe(String line) {
        then(2, () -> Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "fireprobe " + line));
    }

    private void zone(String name, int x1, int z1, int x2, int z2) {
        probe("zone " + name + " " + x1 + " " + z1 + " " + x2 + " " + z2);
    }

    // ---- blocks ----------------------------------------------------------------------------

    private Block block(int x, int y, int z) {
        return world.getBlockAt(x, y, z);
    }

    private void set(int x, int y, int z, Material material) {
        block(x, y, z).setType(material);
    }

    private void floor() {
        for (int x = 194; x <= 345; x++) {
            for (int z = 192; z <= 262; z++) {
                set(x, Y, z, Material.STONE);
            }
        }
    }

    private int count(Material material, int x1, int x2, int y1, int y2, int z1, int z2) {
        int found = 0;
        for (int x = x1; x <= x2; x++) {
            for (int y = y1; y <= y2; y++) {
                for (int z = z1; z <= z2; z++) {
                    if (block(x, y, z).getType() == material) {
                        found++;
                    }
                }
            }
        }
        return found;
    }

    private void light(int x, int z) {
        console("setblock " + x + " " + (Y + 1) + " " + z + " fire");
    }

    private void netherrack(int x, int z) {
        set(x, Y, z, Material.NETHERRACK);
    }

    // ---- the stages of the two protection scenarios ----------------------------------------

    /** Fire sources next to a wall of wool. */
    private void burnStage(int z) {
        for (int x = 200; x <= 202; x++) {
            netherrack(x, z);
            for (int y = Y + 1; y <= Y + 2; y++) {
                set(x, y, z + 1, Material.WHITE_WOOL);
                set(x, y, z + 2, Material.WHITE_WOOL);
            }
        }
    }

    /** Fire sources with a gap before the wool: fire must first spread into the gap. */
    private void spreadStage(int z) {
        for (int x = 212; x <= 214; x++) {
            netherrack(x, z);
            set(x, Y + 1, z + 2, Material.WHITE_WOOL);
            set(x, Y + 2, z + 2, Material.WHITE_WOOL);
        }
    }

    private void tntStage(int z) {
        netherrack(224, z);
        set(224, Y + 1, z + 1, Material.TNT);
    }

    /** A lava source in a stone basin under a wool ceiling. */
    private void lavaStage(int z) {
        set(239, Y + 1, z + 4, Material.STONE);
        set(241, Y + 1, z + 4, Material.STONE);
        set(240, Y + 1, z + 3, Material.STONE);
        set(240, Y + 1, z + 5, Material.STONE);
        for (int x = 239; x <= 241; x++) {
            for (int dz = 3; dz <= 5; dz++) {
                set(x, Y + 3, z + dz, Material.WHITE_WOOL);
            }
        }
    }

    private int burnWool(int z) {
        return count(Material.WHITE_WOOL, 200, 202, Y + 1, Y + 2, z + 1, z + 2);
    }

    private int spreadWool(int z) {
        return count(Material.WHITE_WOOL, 212, 214, Y + 1, Y + 2, z + 2, z + 2);
    }

    private int lavaWool(int z) {
        return count(Material.WHITE_WOOL, 239, 241, Y + 3, Y + 3, z + 3, z + 5);
    }

    private void fireStages() {
        then(
                10,
                () -> {
                    for (int z : new int[] {IN, OUT}) {
                        burnStage(z);
                        spreadStage(z);
                        tntStage(z);
                        lavaStage(z);
                    }
                    netherrack(230, IN + 6);
                    netherrack(230, OUT + 8);
                    netherrack(236, IN + 6);
                    netherrack(236, OUT + 8);
                });
    }

    private void lightAndReport() {
        then(
                1,
                () ->
                        getLogger()
                                .info(
                                        "stand at="
                                                + bot.getLocation().getBlockX()
                                                + ","
                                                + bot.getLocation().getBlockZ()
                                                + " loaded="
                                                + world.isChunkLoaded(12, 12)));
        for (int z : new int[] {IN, OUT}) {
            for (int x = 200; x <= 202; x++) {
                light(x, z);
            }
            for (int x = 212; x <= 214; x++) {
                light(x, z);
            }
            light(224, z);
            console("setblock 240 " + (Y + 1) + " " + (z + 4) + " lava");
        }
        await(
                4800,
                () ->
                        burnWool(OUT) < 12
                                && spreadWool(OUT) < 6
                                && block(224, Y + 1, OUT + 1).getType() != Material.TNT
                                && lavaWool(OUT) < 9);
        // The protected stages have had all that time already; a little more for the last ones.
        then(600, () -> {});
        then(
                10,
                () -> {
                    say("control burn: burnt=" + (burnWool(OUT) < 12));
                    say("control spread: burnt=" + (spreadWool(OUT) < 6));
                    say(
                            "control tnt: gone="
                                    + (block(224, Y + 1, OUT + 1).getType() != Material.TNT));
                    say("control lava: burnt=" + (lavaWool(OUT) < 9));
                    say("protected burn: wool=" + burnWool(IN) + "/12");
                    say("protected spread: wool=" + spreadWool(IN) + "/6");
                    say("protected tnt: " + block(224, Y + 1, IN + 1).getType());
                    say("protected lava: wool=" + lavaWool(IN) + "/9");
                    say(
                            "protected fire blocks="
                                    + count(
                                            Material.FIRE,
                                            195,
                                            250,
                                            Y + 1,
                                            Y + 6,
                                            IN + 1,
                                            IN + 10));
                });
        probe("dump fire summary all inside outside");
        probe("clear");
    }

    // ---- lightning, fireballs, players ------------------------------------------------------

    private void strike(int x, int z) {
        console("summon lightning_bolt " + x + ".5 " + (Y + 1) + " " + z + ".5");
    }

    private void fireball(int x, int z, boolean owned) {
        steps.add(next -> {
            String owner = owned ? ",Owner:" + uuidArray(bot.getUniqueId()) : "";
            bot.sendMessage(
                    "wg: console summon small_fireball "
                            + x
                            + ".5 "
                            + (Y + 3)
                            + " "
                            + z
                            + ".5 {Motion:[0.0,-0.5,0.0]"
                            + owner
                            + "}");
            later(30, next);
        });
    }

    private static String uuidArray(UUID id) {
        long most = id.getMostSignificantBits();
        long least = id.getLeastSignificantBits();
        return "[I;"
                + (int) (most >> 32)
                + ","
                + (int) most
                + ","
                + (int) (least >> 32)
                + ","
                + (int) least
                + "]";
    }

    private void above(String label, int x, int z) {
        then(1, () -> say(label + ": " + block(x, Y + 1, z).getType()));
    }

    private void give(ItemStack item) {
        then(5, () -> bot.getInventory().setItemInMainHand(item));
    }

    /** Stands the bot two blocks west of a floor block and right clicks its top face. */
    private void click(int x, int z) {
        then(20, () -> bot.teleport(new Location(world, x - 1.5, Y + 1, z + 0.5, -90f, 30f)));
        then(20, () -> bot.sendMessage("wg: use " + x + " " + Y + " " + z + " 1"));
    }

    /** A flint and steel on one netherrack block and a fire charge on another. */
    private void uses(String who, int x, int z) {
        then(
                1,
                () -> {
                    netherrack(x, z);
                    netherrack(x, z + 2);
                });
        give(new ItemStack(Material.FLINT_AND_STEEL));
        click(x, z);
        then(
                30,
                () ->
                        say(
                                who
                                        + " flint: above="
                                        + block(x, Y + 1, z).getType()
                                        + " damage="
                                        + damage(bot.getInventory().getItemInMainHand())));
        give(new ItemStack(Material.FIRE_CHARGE, 4));
        click(x, z + 2);
        then(
                30,
                () ->
                        say(
                                who
                                        + " charge: above="
                                        + block(x, Y + 1, z + 2).getType()
                                        + " count="
                                        + bot.getInventory().getItemInMainHand().getAmount()));
    }

    private static int damage(ItemStack item) {
        return item.getItemMeta() instanceof Damageable meta ? meta.getDamage() : 0;
    }

    /**
     * One real step of the client. The game moves a player's chunk tickets when a movement packet
     * arrives, which a real client sends after every teleport and the test client only when it
     * walks: without it the chunks around the stages do not count as loaded.
     */
    private void settle() {
        then(40, () -> bot.sendMessage("wg: walk 261.5 216.5 firedone"));
    }

    private void safeSpot() {
        then(10, () -> bot.teleport(new Location(world, 260.5, Y + 1, 216.5)));
    }

    // ---- WorldGuard -------------------------------------------------------------------------

    private void region(String name, int x1, int z1, int x2, int z2) {
        command("/pos1 " + x1 + "," + Y + "," + z1);
        command("/pos2 " + x2 + "," + (Y + 20) + "," + z2);
        command("rg define " + name);
    }

    private void worldGuard() {
        fireStages();
        region("test", 195, IN + 1, 250, IN + 10);
        command("rg flag test fire-spread deny");
        command("rg flag test lava-fire deny");
        command("rg flag test ghast-fireball deny");
        region("storm", 270, 200, 276, 206);
        command("rg flag storm lightning deny");
        region("mine", 300, 200, 306, 206);
        region("nolighter", 320, 200, 326, 208);
        command("rg flag nolighter lighter deny");
        then(
                20,
                () -> {
                    bot.performCommand("rg addmember mine uuid:" + bot.getUniqueId());
                    bot.performCommand("rg addmember nolighter uuid:" + bot.getUniqueId());
                });
        zone("inside", 195, IN + 1, 250, IN + 10);
        zone("outside", 195, OUT - 2, 250, OUT + 18);
        zone("storm", 270, 200, 276, 206);
        zone("mine", 300, 200, 306, 206);
        zone("nolighter", 320, 200, 326, 208);
        zone("open", 336, 200, 344, 206);
        // WorldGuard caches the bypass permission of an operator for a moment.
        then(80, () -> bot.setOp(false));
        lightAndReport();
        then(1, () -> netherrack(273, 203));
        strike(230, IN + 6);
        strike(230, OUT + 8);
        strike(273, 203);
        then(20, () -> {});
        above("lightning inside", 230, IN + 6);
        above("lightning outside", 230, OUT + 8);
        above("lightning denied region", 273, 203);
        probe("dump lightning summary LIGHTNING inside outside storm");
        probe("clear");
        then(1, () -> netherrack(323, 203));
        fireball(236, IN + 6, false);
        above("fireball inside", 236, IN + 6);
        fireball(236, OUT + 8, false);
        above("fireball outside", 236, OUT + 8);
        fireball(323, 203, true);
        above("fireball of the bot, lighter denied", 323, 203);
        probe("dump fireball summary FIREBALL inside outside nolighter");
        probe("clear");
        uses("stranger", 248, IN + 5);
        uses("member", 303, 201);
        uses("member without lighter", 323, 205);
        uses("outside", 340, 201);
        probe("dump uses summary FLINT_AND_STEEL,FIREBALL inside mine nolighter open");
        safeSpot();
    }

    // ---- GriefPrevention --------------------------------------------------------------------

    private void claim(int x1, int z1, int x2, int z2) {
        give(new ItemStack(Material.GOLDEN_SHOVEL));
        click(x1, z1);
        click(x2, z2);
    }

    private void griefPrevention() {
        fireStages();
        command("adminclaims");
        claim(195, IN + 1, 250, IN + 10);
        command("basicclaims");
        claim(300, 200, 309, 209);
        then(1, () -> bot.getInventory().setItemInMainHand(null));
        safeSpot();
        zone("inside", 195, IN + 1, 250, IN + 10);
        zone("outside", 195, OUT - 2, 250, OUT + 18);
        zone("mine", 300, 200, 309, 209);
        zone("open", 336, 200, 344, 206);
        then(80, () -> bot.setOp(false));
        lightAndReport();
        strike(230, IN + 6);
        strike(230, OUT + 8);
        then(20, () -> {});
        above("lightning inside", 230, IN + 6);
        above("lightning outside", 230, OUT + 8);
        probe("dump lightning summary LIGHTNING inside outside");
        probe("clear");
        then(1, () -> netherrack(303, 207));
        fireball(236, IN + 6, false);
        above("fireball inside", 236, IN + 6);
        fireball(236, OUT + 8, false);
        above("fireball outside", 236, OUT + 8);
        fireball(303, 207, true);
        above("fireball of the bot, own claim", 303, 207);
        probe("dump fireball summary FIREBALL inside outside mine");
        probe("clear");
        uses("stranger", 248, IN + 5);
        uses("member", 303, 201);
        uses("outside", 340, 201);
        probe("dump uses summary FLINT_AND_STEEL,FIREBALL inside mine open");
        safeSpot();
    }

    // ---- the fields: one block can be picked in every stage ----------------------------------

    /**
     * A fire on netherrack, a gap, and one wool block closed in on every other side: the gap is the
     * only block fire can spread to, and the only one that can burn the wool.
     */
    private void oneCandidate(int x) {
        netherrack(x, 200);
        // Under the gap too: a fire that never goes out is certain to burn the wool in the end.
        netherrack(x + 1, 200);
        set(x + 2, Y + 1, 200, Material.WHITE_WOOL);
        set(x + 2, Y + 2, 200, Material.STONE);
        set(x + 2, Y + 1, 199, Material.STONE);
        set(x + 2, Y + 1, 201, Material.STONE);
        set(x + 3, Y + 1, 200, Material.STONE);
    }

    private void fields() {
        then(
                10,
                () -> {
                    oneCandidate(200);
                    // Lava: the one block under the ceiling wool.
                    set(211, Y + 1, 200, Material.STONE);
                    set(213, Y + 1, 200, Material.STONE);
                    set(212, Y + 1, 199, Material.STONE);
                    set(212, Y + 1, 201, Material.STONE);
                    set(212, Y + 3, 200, Material.WHITE_WOOL);
                    set(211, Y + 3, 200, Material.STONE);
                    set(213, Y + 3, 200, Material.STONE);
                    set(212, Y + 3, 199, Material.STONE);
                    set(212, Y + 3, 201, Material.STONE);
                    set(212, Y + 4, 200, Material.STONE);
                    // Lightning: a pocket, so that only the struck block can take fire.
                    netherrack(224, 200);
                    for (int x = 223; x <= 225; x++) {
                        for (int z = 199; z <= 201; z++) {
                            if (x != 224 || z != 200) {
                                set(x, Y + 1, z, Material.STONE);
                            }
                            set(x, Y + 2, z, Material.STONE);
                        }
                    }
                    netherrack(231, 200);
                    netherrack(237, 200);
                    // An exploding fireball on an obsidian floor.
                    for (int x = 247; x <= 249; x++) {
                        for (int z = 199; z <= 201; z++) {
                            set(x, Y, z, Material.OBSIDIAN);
                        }
                    }
                    oneCandidate(272);
                    oneCandidate(282);
                });
        zone("spread", 196, 196, 206, 204);
        zone("lava", 209, 196, 215, 204);
        zone("bolt", 221, 196, 227, 204);
        zone("ball", 229, 196, 233, 204);
        zone("owned", 235, 196, 239, 204);
        zone("blast", 245, 196, 251, 204);
        zone("flint", 254, 196, 258, 204);
        zone("cancel", 262, 196, 266, 204);
        zone("glass", 270, 196, 276, 204);
        zone("nospread", 280, 196, 286, 204);
        probe("replace glass GLASS");
        probe("cancelspread nospread");
        probe("cancelplayer cancel");
        then(20, () -> bot.setOp(false));
        then(
                1,
                () ->
                        getLogger()
                                .info(
                                        "stand at="
                                                + bot.getLocation().getBlockX()
                                                + ","
                                                + bot.getLocation().getBlockZ()
                                                + " loaded="
                                                + world.isChunkLoaded(12, 12)));
        light(200, 200);
        light(272, 200);
        light(282, 200);
        console("setblock 212 " + (Y + 1) + " 200 lava");
        await(
                4800,
                () ->
                        block(202, Y + 1, 200).getType() != Material.WHITE_WOOL
                                && block(212, Y + 3, 200).getType() != Material.WHITE_WOOL
                                && block(273, Y + 1, 200).getType() == Material.GLASS
                                && block(283, Y + 11, 200).getType() == Material.GOLD_BLOCK);
        then(600, () -> {});
        then(
                1,
                () -> {
                    say(
                            "spread wool gone="
                                    + (block(202, Y + 1, 200).getType() != Material.WHITE_WOOL));
                    say(
                            "lava wool gone="
                                    + (block(212, Y + 3, 200).getType() != Material.WHITE_WOOL));
                    say(
                            "replaced spread: "
                                    + block(273, Y + 1, 200).getType()
                                    + " wool="
                                    + block(274, Y + 1, 200).getType());
                    say(
                            "cancelled spread: "
                                    + block(283, Y + 1, 200).getType()
                                    + " wool="
                                    + block(284, Y + 1, 200).getType());
                });
        probe("dump spread detail all spread");
        probe("dump lava detail all lava");
        probe("dump replaced detail SPREAD glass");
        probe("dump refused summary all nospread");
        strike(224, 200);
        fireball(231, 200, false);
        fireball(237, 200, true);
        then(20, () -> {});
        probe("dump bolt detail LIGHTNING bolt");
        probe("dump ball detail FIREBALL ball");
        probe("dump owned detail FIREBALL owned");
        // Paper lets an explosion set fire only where it broke a block (its block list leaves
        // out what was air before), so each fireball gets a fresh ring of dirt to break.
        for (int i = 0; i < 16; i++) {
            then(
                    2,
                    () -> {
                        for (int x = 247; x <= 249; x++) {
                            for (int z = 199; z <= 201; z++) {
                                if (x != 248 || z != 200) {
                                    set(x, Y + 1, z, Material.DIRT);
                                }
                            }
                        }
                    });
            console(
                    "summon fireball 248.5 "
                            + (Y + 1)
                            + ".5 200.5 {ExplosionPower:1b,Motion:[0.0,-0.5,0.0]}");
        }
        then(20, () -> {});
        probe("dump blast summary EXPLOSION blast");
        uses("player", 256, 198);
        probe("dump flint detail FLINT_AND_STEEL,FIREBALL flint");
        uses("refused by the listener", 264, 198);
        probe("dump cancel detail FLINT_AND_STEEL,FIREBALL cancel");
        safeSpot();
    }
}
