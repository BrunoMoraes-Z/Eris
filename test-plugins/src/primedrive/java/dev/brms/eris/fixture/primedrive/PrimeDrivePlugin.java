// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.primedrive;

import io.papermc.paper.event.block.BlockBreakProgressUpdateEvent;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.List;
import java.util.TreeSet;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Instrument;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Note;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.EntityType;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BellResonateEvent;
import org.bukkit.event.block.BellRingEvent;
import org.bukkit.event.block.BlockCanBuildEvent;
import org.bukkit.event.block.NotePlayEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture (ADR-071 track B6): when {@code ErisBot} joins, the game primes TNT (redstone, lighter,
 * explosion, arrow, dispenser), rings a bell, plays a note block, checks placements and breaks a
 * block, and the plugin records the events and what is left. It calls no event.
 */
@SuppressWarnings({"deprecation", "removal"}) // events Paper deprecated and still fires
public final class PrimeDrivePlugin extends JavaPlugin implements Listener {

    private static final String BOT = "ErisBot";
    private static final int Y = 208;
    private static final int CX = 320;
    private static final int CZ = 214;

    private final Deque<Consumer<Runnable>> steps = new ArrayDeque<>();

    /** Distinct texts: how often a random tick repeats itself is a matter of chance. */
    private final Collection<String> seen = new TreeSet<>();

    private org.bukkit.entity.Player player;
    private World world;
    private String refuse = "";

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        say("enabled");
    }

    private void say(String text) {
        getServer().getConsoleSender().sendMessage("prime: " + text);
    }

    private static String at(Block block) {
        return block == null ? "null" : block.getX() + "," + block.getY() + "," + block.getZ();
    }

    private static String type(org.bukkit.entity.Entity entity) {
        return entity == null ? "null" : entity.getType().name();
    }

    @EventHandler
    public void on(org.bukkit.event.block.TNTPrimeEvent event) {
        seen.add(
                "bukkit "
                        + at(event.getBlock())
                        + " cause="
                        + event.getCause()
                        + " entity="
                        + type(event.getPrimingEntity())
                        + " source="
                        + at(event.getPrimingBlock()));
        if (refuse.equals("bukkit")) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void on(com.destroystokyo.paper.event.block.TNTPrimeEvent event) {
        seen.add(
                "paper "
                        + at(event.getBlock())
                        + " reason="
                        + event.getReason()
                        + " entity="
                        + type(event.getPrimerEntity()));
        if (refuse.equals("paper")) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void on(BellRingEvent event) {
        seen.add(
                "ring "
                        + event.getClass().getSimpleName()
                        + " face="
                        + event.getDirection()
                        + " entity="
                        + type(event.getEntity()));
        if (refuse.equals("ring")) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void on(BellResonateEvent event) {
        seen.add("resonate " + event.getResonatedEntities().size());
    }

    @EventHandler
    public void on(io.papermc.paper.event.block.BellRevealRaiderEvent event) {
        seen.add("reveal " + type(event.getEntity()));
        if (refuse.equals("reveal")) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void on(NotePlayEvent event) {
        seen.add("note " + event.getInstrument() + " " + event.getNote().getId());
        if (refuse.equals("note")) {
            event.setCancelled(true);
        } else if (refuse.equals("edit")) {
            event.setInstrument(Instrument.BELL);
            event.setNote(new Note(7));
        }
    }

    @EventHandler
    public void on(BlockCanBuildEvent event) {
        seen.add(
                "canbuild "
                        + at(event.getBlock())
                        + " "
                        + event.getMaterial()
                        + " buildable="
                        + event.isBuildable()
                        + " player="
                        + (event.getPlayer() == null ? "null" : event.getPlayer().getName())
                        + " hand="
                        + event.getHand());
        if (refuse.equals("build")) {
            event.setBuildable(false);
        }
    }

    @EventHandler
    public void on(BlockBreakProgressUpdateEvent event) {
        // The number of updates follows the client's timing: the first and the reset only.
        float progress = event.getProgress();
        if (progress == 0.1F || progress == 0.0F) {
            seen.add(
                    "progress "
                            + at(event.getBlock())
                            + " "
                            + progress
                            + " "
                            + type(event.getEntity()));
        }
    }

    // ---- the drive ------------------------------------------------------------------------

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        if (!event.getPlayer().getName().equals(BOT)) {
            return;
        }
        player = event.getPlayer();
        world = player.getWorld();
        player.sendMessage("wg: welcome");
        then(
                20,
                () -> {
                    player.setGameMode(GameMode.CREATIVE);
                    for (int x = 306; x <= 334; x++) {
                        for (int z = 204; z <= 232; z++) {
                            world.getBlockAt(x, Y, z).setType(Material.STONE);
                        }
                    }
                    player.teleport(new Location(world, CX + 0.5, Y + 1, 216.5));
                    player.setOp(true);
                });
        // A real walk: the game moves the player's chunk tickets with its movement packets.
        then(40, () -> player.sendMessage("wg: walk 321.5 216.5 primedone"));
        for (String command :
                new String[] {
                    "gamerule logAdminCommands false",
                    "gamerule doMobSpawning false",
                    "gamerule randomTickSpeed 0",
                    "weather clear"
                }) {
            console(command);
        }
        then(20, () -> player.setGameMode(GameMode.SURVIVAL));
        redstone();
        lighter();
        explosion();
        arrow();
        dispenser();
        bell();
        note();
        placing();
        breaking();
        then(1, () -> player.sendMessage("wg: scenario done"));
        later(40, this::run);
    }

    private static String pos(int x, int z) {
        return x + " " + (Y + 1) + " " + z;
    }

    /** Primed entities are counted and removed, so no row sees another row's. */
    private int primed() {
        int found = 0;
        for (org.bukkit.entity.Entity entity : world.getEntities()) {
            if (entity.getType() == EntityType.TNT) {
                found++;
                entity.remove();
            }
        }
        return found;
    }

    private String block(int x, int z) {
        return world.getBlockAt(x, Y + 1, z).getType().name();
    }

    private void events(String label, java.util.function.Supplier<String> state) {
        then(
                1,
                () -> {
                    say(label + ": " + state.get() + " events=" + seen);
                    seen.clear();
                });
    }

    private void start(String refused) {
        then(
                2,
                () -> {
                    seen.clear();
                    refuse = refused;
                });
    }

    private void reset() {
        console("fill 317 " + (Y + 1) + " 209 323 " + (Y + 2) + " 213 air");
        console("kill @e[type=tnt]");
        console("kill @e[type=item]");
    }

    private void redstone() {
        for (String act : new String[] {"none", "bukkit", "paper"}) {
            reset();
            start(act);
            console("setblock " + pos(320, 212) + " tnt");
            console("setblock " + pos(321, 212) + " redstone_block");
            then(5, () -> {});
            events("redstone " + act, () -> block(320, 212) + " primed=" + primed());
        }
    }

    private void hold(Material material) {
        player.getInventory().clear();
        player.getInventory().setHeldItemSlot(0);
        player.getInventory().setItemInMainHand(new ItemStack(material));
    }

    private String inventory() {
        List<String> found = new ArrayList<>();
        for (ItemStack item : player.getInventory().getContents()) {
            if (item != null && !item.getType().isAir()) {
                int damage =
                        item.getItemMeta() instanceof org.bukkit.inventory.meta.Damageable tool
                                ? tool.getDamage()
                                : 0;
                found.add(item.getType() + "x" + item.getAmount() + "/" + damage);
            }
        }
        found.sort(null);
        return found.toString();
    }

    private void use(int x, int y, int z, int face) {
        then(10, () -> player.sendMessage("wg: use " + x + " " + y + " " + z + " " + face));
        then(20, () -> {});
    }

    private void lighter() {
        for (String act : new String[] {"none", "bukkit", "paper"}) {
            reset();
            console("setblock " + pos(320, 214) + " tnt");
            then(5, () -> hold(Material.FLINT_AND_STEEL));
            start(act);
            use(320, Y + 1, 214, 1);
            events(
                    "lighter " + act,
                    () -> block(320, 214) + " primed=" + primed() + " inventory=" + inventory());
            console("setblock " + pos(320, 214) + " air");
        }
    }

    private void explosion() {
        for (String act : new String[] {"none", "bukkit"}) {
            reset();
            start(act);
            // In a far corner: the crater it digs must not reach the floor of the later rows.
            console("setblock " + pos(310, 228) + " tnt");
            console("summon tnt 311.5 " + (Y + 1) + " 228.5 {fuse:2}");
            then(10, () -> {});
            events("explosion " + act, () -> block(310, 228) + " primed=" + Math.min(primed(), 1));
            console("kill @e[type=tnt]");
            console("fill 306 " + (Y + 1) + " 222 316 " + (Y + 2) + " 232 air");
            console("fill 306 " + Y + " 222 316 " + Y + " 232 stone");
            console("kill @e[type=item]");
        }
    }

    private void arrow() {
        for (String act : new String[] {"none", "bukkit", "paper"}) {
            reset();
            start(act);
            console("setblock " + pos(320, 210) + " tnt");
            console("summon arrow 320.5 " + (Y + 3) + " 210.5 {Fire:200s,Motion:[0.0,-1.0,0.0]}");
            then(20, () -> {});
            events("arrow " + act, () -> block(320, 210) + " primed=" + primed());
            console("kill @e[type=arrow]");
        }
    }

    private void dispenser() {
        for (String act : new String[] {"none", "bukkit"}) {
            reset();
            start(act);
            console("setblock " + pos(319, 212) + " dispenser[facing=east]");
            console("item replace block " + pos(319, 212) + " container.0 with flint_and_steel");
            console("setblock " + pos(320, 212) + " tnt");
            console("setblock " + pos(318, 212) + " redstone_block");
            then(20, () -> {});
            events(
                    "dispenser " + act,
                    () -> {
                        org.bukkit.block.Container container =
                                (org.bukkit.block.Container)
                                        world.getBlockAt(319, Y + 1, 212).getState();
                        ItemStack tool = container.getInventory().getItem(0);
                        int damage =
                                tool.getItemMeta()
                                                instanceof org.bukkit.inventory.meta.Damageable worn
                                        ? worn.getDamage()
                                        : -1;
                        return block(320, 212) + " primed=" + primed() + " damage=" + damage;
                    });
        }
    }

    private void bell() {
        reset();
        console("setblock " + pos(320, 212) + " bell[attachment=floor,facing=north]");
        then(5, () -> hold(Material.STICK));
        for (String act : new String[] {"none", "ring"}) {
            start(act);
            // The north face of a floor bell that faces north rings.
            use(320, Y + 1, 212, 2);
            events("bell " + act, () -> block(320, 212));
            then(60, () -> {});
        }
        for (String act : new String[] {"none", "reveal"}) {
            console("summon pillager 320.5 " + (Y + 1) + " 209.5 {NoAI:1b,Tags:[\"raid\"]}");
            then(5, () -> {});
            start(act);
            console("setblock " + pos(321, 212) + " redstone_block");
            then(80, () -> {});
            events(
                    "resonate " + act,
                    () -> {
                        boolean glowing = false;
                        for (org.bukkit.entity.Entity entity : world.getEntities()) {
                            if (entity instanceof org.bukkit.entity.Raider raider) {
                                glowing |=
                                        raider.hasPotionEffect(
                                                org.bukkit.potion.PotionEffectType.GLOWING);
                            }
                        }
                        return "glowing=" + glowing;
                    });
            console("setblock " + pos(321, 212) + " air");
            console("kill @e[tag=raid]");
            then(80, () -> {});
        }
    }

    private void note() {
        for (String act : new String[] {"none", "note", "edit"}) {
            reset();
            console("setblock " + pos(320, 212) + " note_block");
            then(5, () -> hold(Material.STICK));
            start(act);
            use(320, Y + 1, 212, 1);
            events(
                    "note " + act,
                    () ->
                            world.getBlockAt(320, Y + 1, 212)
                                    .getBlockData()
                                    .getAsString()
                                    .replace("minecraft:", ""));
        }
    }

    private void placing() {
        for (String act : new String[] {"none", "build"}) {
            for (Material material : new Material[] {Material.STONE, Material.TORCH}) {
                reset();
                then(5, () -> hold(material));
                start(act);
                use(320, Y, 213, 1);
                events(
                        "place " + material + " " + act,
                        () -> block(320, 213) + " inventory=" + inventory());
                console("setblock " + pos(320, 213) + " air");
            }
        }
    }

    private void breaking() {
        reset();
        console("setblock " + pos(320, 213) + " oak_planks");
        then(5, () -> hold(Material.STICK));
        start("none");
        then(5, () -> player.sendMessage("wg: dig 320 " + (Y + 1) + " 213"));
        then(100, () -> {});
        events("dig", () -> block(320, 213));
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

    private void console(String command) {
        then(1, () -> Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command));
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
}
