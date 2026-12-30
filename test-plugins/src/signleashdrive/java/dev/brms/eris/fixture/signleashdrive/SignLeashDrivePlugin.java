// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.signleashdrive;

import io.papermc.paper.event.player.PlayerOpenSignEvent;
import io.papermc.paper.event.player.PlayerSignCommandPreprocessEvent;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Sign;
import org.bukkit.block.sign.Side;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Item;
import org.bukkit.entity.LeashHitch;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityUnleashEvent;
import org.bukkit.event.entity.PlayerLeashEntityEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerSignOpenEvent;
import org.bukkit.event.player.PlayerUnleashEntityEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture (ADR-071 track B1): {@code ErisBot} leashes and unleashes a cow by hand, at a fence and
 * at the knot, the game takes leads off by distance and by a gone holder, and the bot opens, places
 * and clicks signs. Each row holds the events heard and the leads there are. No driver calls an
 * event. A refusal at a fence is left out: Paper's own code throws there.
 */
@SuppressWarnings({"deprecation", "removal"}) // PlayerSignOpenEvent
public final class SignLeashDrivePlugin extends JavaPlugin implements Listener {

    private static final String BOT = "ErisBot";
    private static final int X = 418;
    private static final int Y = 120;
    private static final int Z = 316;

    private record Step(int delay, Runnable run, boolean awaitEvent) {}

    private final Deque<Step> steps = new ArrayDeque<>();
    private final List<String> events = new ArrayList<>();
    private Player bot;
    private World world;
    private LivingEntity cow;

    private boolean refuse;
    private Boolean drop;

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        say("enabled");
    }

    private void say(String text) {
        getServer().getConsoleSender().sendMessage("signleash: " + text);
    }

    private void then(int delay, Runnable run) {
        steps.add(new Step(delay, run, false));
    }

    /** Waits until an event was heard, or gives up after ten seconds. */
    private void awaitEvent() {
        steps.add(new Step(1, () -> {}, true));
    }

    private void next() {
        Step step = steps.poll();
        if (step == null) {
            return;
        }
        run(step, 200);
    }

    private void run(Step step, int patience) {
        getServer()
                .getScheduler()
                .runTaskLater(
                        this,
                        () -> {
                            if (step.awaitEvent() && events.isEmpty() && patience > 0) {
                                run(step, patience - 1);
                                return;
                            }
                            try {
                                step.run().run();
                            } catch (Throwable t) {
                                say("failed: " + t);
                            }
                            next();
                        },
                        step.delay());
    }

    // ---- the record -----------------------------------------------------------------------

    @EventHandler
    public void on(PlayerLeashEntityEvent event) {
        events.add(
                "leash "
                        + event.getEntity().getType()
                        + " to "
                        + event.getLeashHolder().getType()
                        + " "
                        + event.getHand());
        event.setCancelled(refuse);
    }

    @EventHandler
    public void on(EntityUnleashEvent event) {
        String hand =
                event instanceof PlayerUnleashEntityEvent player ? " " + player.getHand() : "";
        events.add(
                event.getEventName()
                        + " "
                        + event.getReason()
                        + " drop="
                        + event.isDropLeash()
                        + hand);
        if (drop != null) {
            event.setDropLeash(drop);
        }
        event.setCancelled(refuse);
    }

    @EventHandler
    public void on(PlayerOpenSignEvent event) {
        events.add("open " + event.getCause() + " " + event.getSide());
        event.setCancelled(refuse);
    }

    @EventHandler
    public void on(PlayerSignOpenEvent event) {
        events.add("signopen " + event.getCause() + " " + event.getSide());
    }

    @EventHandler
    public void on(PlayerSignCommandPreprocessEvent event) {
        events.add("command " + event.getSide() + " " + event.getMessage());
        event.setMessage(event.getMessage().replace("stone", "gold_block"));
        event.setCancelled(refuse);
    }

    private long leads() {
        long count = 0;
        for (ItemStack stack : bot.getInventory().getContents()) {
            if (stack != null && stack.getType() == Material.LEAD) {
                count += stack.getAmount();
            }
        }
        for (Entity near : bot.getNearbyEntities(32, 16, 32)) {
            if (near instanceof Item item && item.getItemStack().getType() == Material.LEAD) {
                count += item.getItemStack().getAmount();
            }
        }
        return count;
    }

    private int knots() {
        return world.getEntitiesByClass(LeashHitch.class).size();
    }

    private String holder() {
        return cow.isLeashed() ? cow.getLeashHolder().getType().toString() : "none";
    }

    private void report(String label) {
        then(
                10,
                () -> {
                    say(
                            label
                                    + ": holder="
                                    + holder()
                                    + " leads="
                                    + leads()
                                    + " knots="
                                    + knots()
                                    + " events="
                                    + events);
                    events.clear();
                });
    }

    // ---- the scenario ----------------------------------------------------------------------

    private void click(int delay, boolean refused, Boolean dropLeash, boolean knot) {
        then(
                delay,
                () -> {
                    refuse = refused;
                    drop = dropLeash;
                    Entity target =
                            knot
                                    ? world.getEntitiesByClass(LeashHitch.class).iterator().next()
                                    : cow;
                    bot.sendMessage("wg: click " + target.getEntityId());
                });
        awaitEvent();
    }

    private void use(int delay, boolean refused, int x, int y, int z, int face) {
        then(
                delay,
                () -> {
                    refuse = refused;
                    bot.sendMessage("wg: use " + x + " " + y + " " + z + " " + face);
                });
    }

    private void giveLead() {
        bot.getInventory().clear();
        bot.getInventory().setItem(0, new ItemStack(Material.LEAD, 1));
        bot.getInventory().setHeldItemSlot(0);
    }

    private void clearLeads() {
        bot.getInventory().clear();
        for (Entity near : bot.getNearbyEntities(32, 16, 32)) {
            if (near instanceof Item) {
                near.remove();
            }
        }
    }

    @EventHandler
    public void on(PlayerJoinEvent event) {
        if (!BOT.equals(event.getPlayer().getName())) {
            return;
        }
        bot = event.getPlayer();
        world = bot.getWorld();
        bot.sendMessage("wg: welcome");
        then(
                20,
                () -> {
                    for (String command :
                            new String[] {
                                "gamerule doMobSpawning false",
                                "gamerule doWeatherCycle false",
                                "gamerule logAdminCommands false",
                                "gamerule sendCommandFeedback false"
                            }) {
                        getServer().dispatchCommand(getServer().getConsoleSender(), command);
                    }
                    for (int x = X - 8; x <= X + 24; x++) {
                        for (int z = Z - 6; z <= Z + 6; z++) {
                            world.getBlockAt(x, Y - 1, z).setType(Material.STONE);
                        }
                    }
                    bot.setGameMode(GameMode.SURVIVAL);
                    bot.teleport(new Location(world, X + 0.5, Y, Z + 0.5));
                });
        // The client confirms no teleport; a step of its own moves the chunk tickets.
        then(40, () -> bot.sendMessage("wg: walk " + (X + 1.5) + " " + (Z + 0.5) + " signdone"));
        then(
                40,
                () -> {
                    cow =
                            (LivingEntity)
                                    world.spawnEntity(
                                            new Location(world, X + 2.5, Y, Z + 0.5),
                                            EntityType.COW);
                    cow.setAI(false);
                    giveLead();
                });

        // By hand.
        click(20, true, null, false);
        report("hand refused");
        click(1, false, null, false);
        report("hand");
        click(1, true, null, false);
        report("take refused");
        click(1, false, false, false);
        report("take without drop");
        then(
                1,
                () -> {
                    clearLeads();
                    cow.setLeashHolder(bot);
                });
        click(5, false, null, false);
        report("take");

        // A fence and its knot.
        then(
                1,
                () -> {
                    clearLeads();
                    world.getBlockAt(X, Y, Z + 2).setType(Material.OAK_FENCE);
                    cow.setLeashHolder(bot);
                });
        use(10, false, X, Y, Z + 2, 2);
        report("fence");
        click(1, true, null, true);
        report("knot refused");
        click(1, false, null, true);
        report("knot");

        // Without a player.
        then(
                1,
                () -> {
                    clearLeads();
                    refuse = true;
                    drop = null;
                    cow.setLeashHolder(bot);
                    cow.teleport(new Location(world, X + 16.5, Y, Z + 0.5));
                });
        then(
                10,
                () -> {
                    say("distance refused: holder=" + holder() + " asked=" + !events.isEmpty());
                    say(
                            "diag: ticks="
                                    + cow.getTicksLived()
                                    + " valid="
                                    + cow.isValid()
                                    + " at="
                                    + cow.getLocation().toVector()
                                    + " bot="
                                    + bot.getLocation().toVector());
                    say("distance event: " + (events.isEmpty() ? "" : events.get(0)));
                    events.clear();
                    refuse = false;
                });
        report("distance");
        then(
                1,
                () -> {
                    clearLeads();
                    events.clear();
                    cow.teleport(new Location(world, X + 2.5, Y, Z + 0.5));
                    LivingEntity stand =
                            (LivingEntity)
                                    world.spawnEntity(
                                            new Location(world, X + 3.5, Y, Z + 0.5),
                                            EntityType.ARMOR_STAND);
                    cow.setLeashHolder(stand);
                    refuse = true;
                    stand.remove();
                });
        report("holder gone");

        // Signs: the editor, a placement, and the commands of a waxed sign.
        then(
                1,
                () -> {
                    clearLeads();
                    cow.remove();
                    world.getBlockAt(X - 2, Y, Z).setType(Material.OAK_SIGN);
                });
        use(10, true, X - 2, Y, Z, 4);
        signRow("editor refused");
        use(1, false, X - 2, Y, Z, 4);
        signRow("editor");
        then(
                1,
                () -> {
                    bot.getInventory().setItem(0, new ItemStack(Material.OAK_SIGN, 2));
                    bot.getInventory().setHeldItemSlot(0);
                });
        use(10, false, X - 1, Y - 1, Z + 2, 1);
        signRow("placed");
        then(
                1,
                () -> {
                    bot.getInventory().clear();
                    Sign sign = (Sign) world.getBlockAt(X - 2, Y, Z).getState();
                    for (Side side : Side.values()) {
                        sign.getSide(side).line(0, command("one", X - 4));
                        sign.getSide(side).line(1, command("two", X - 5));
                    }
                    sign.setWaxed(true);
                    sign.update();
                });
        use(10, true, X - 2, Y, Z, 4);
        commandRow("command refused");
        use(1, false, X - 2, Y, Z, 4);
        commandRow("command");

        then(1, () -> bot.sendMessage("wg: scenario done"));
        next();
    }

    private static Component command(String label, int x) {
        return Component.text(label)
                .clickEvent(ClickEvent.runCommand("/setblock " + x + " " + Y + " " + Z + " stone"));
    }

    private void signRow(String label) {
        then(
                10,
                () -> {
                    say(
                            label
                                    + ": placed="
                                    + world.getBlockAt(X - 1, Y, Z + 2).getType()
                                    + " events="
                                    + events);
                    events.clear();
                });
    }

    private void commandRow(String label) {
        then(
                10,
                () -> {
                    say(
                            label
                                    + ": "
                                    + world.getBlockAt(X - 4, Y, Z).getType()
                                    + " "
                                    + world.getBlockAt(X - 5, Y, Z).getType()
                                    + " events="
                                    + events);
                    events.clear();
                });
    }
}
