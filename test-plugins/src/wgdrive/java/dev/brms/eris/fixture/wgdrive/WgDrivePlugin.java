// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.wgdrive;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockMultiPlaceEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture (M4): when {@code ErisBot} joins it defines two WorldGuard regions with WorldEdit
 * selections as an operator, sets flags, drops the operator status and then, as a plain non-member,
 * tries what the flags guard: break, place, open a chest, use a door, a button and a lever, enter
 * and leave a region, walk into a greeting region, hit another player, spawn a mob. Every outcome
 * is a console line {@code wg: ...} that carries the event's cancel state and what WorldGuard told
 * the player; the last lines carry the normalised {@code regions.yml}.
 *
 * <p>Only one real client exists, so most steps call the Bukkit events themselves (as the {@code
 * protdrive} fixture does). Movement is real since ADR-030: the bot client walks on a chat cue with
 * movement packets (enter and leave a region, greeting, farewell, entry and exit deny) and answers
 * {@code /wgdone}; teleports into a denied region go through the plugin's own {@code
 * Player#teleport} and the vanilla {@code /tp}. The PvP step has the proxy hit the real bot
 * (WorldGuard needs attacker and victim to differ). The last steps place beds and doors with real
 * right clicks (the {@code wg: use} cue).
 */
@SuppressWarnings({"deprecation", "removal"})
public final class WgDrivePlugin extends JavaPlugin implements Listener {

    private static final String BOT = "ErisBot";
    // WorldGuard sends one denial message per 500 ms (RegionProtectionListener), so a step is
    // longer.
    private static final long GAP = 20L;
    private static final int Y = 208;

    private Player bot;
    private Player actor;
    private long clock;
    private final List<String> heard = new ArrayList<>();
    private int notices;
    private final List<String> placed = new ArrayList<>();
    private final List<String> spawnReasons = new ArrayList<>();

    private final Player.Spigot recorder =
            new Player.Spigot() {
                @Override
                public void sendMessage(net.md_5.bungee.api.chat.BaseComponent component) {
                    heard.add(net.md_5.bungee.api.chat.TextComponent.toLegacyText(component));
                }

                @Override
                public void sendMessage(net.md_5.bungee.api.chat.BaseComponent... components) {
                    heard.add(net.md_5.bungee.api.chat.TextComponent.toLegacyText(components));
                }
            };

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        say("enabled");
    }

    private void say(String text) {
        getServer().getConsoleSender().sendMessage("wg: " + text);
    }

    /** What WorldGuard's own listeners decided about a creature spawn, seen last. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onSpawn(CreatureSpawnEvent event) {
        if (event.getEntityType() == EntityType.ZOMBIE) {
            spawnReasons.add(
                    event.getSpawnReason() + (event.isCancelled() ? ":cancelled" : ":kept"));
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        if (!event.getPlayer().getName().equals(BOT)) {
            return;
        }
        bot = event.getPlayer();
        actor = proxy(bot, null);
        bot.sendMessage("wg: welcome");
        clock = 20L;
        World world = bot.getWorld();

        // ---- Stage: the platform, the regions and their flags, as an operator ----------------
        at(() -> {
            bot.setGameMode(GameMode.SURVIVAL);
            buildPlatform(world);
            bot.setOp(true);
            say("ready op=" + bot.isOp() + " world=" + world.getName());
        });
        at(() -> {
            bot.teleport(new Location(world, 95.5, Y + 1, 105.5));
            say("stand at=" + blockOf(bot.getLocation()));
        });
        command("pos1 test", "/pos1 100,208,100");
        command("pos2 test", "/pos2 110,214,110");
        command("define test", "rg define test");
        command("flag build", "rg flag test build deny");
        command("flag use", "rg flag test use deny");
        command("flag pvp", "rg flag test pvp deny");
        command("flag entry", "rg flag test entry deny");
        command("flag exit", "rg flag test exit deny");
        command("flag mob-spawning", "rg flag test mob-spawning deny");
        command("flag chest-access", "rg flag test chest-access deny");
        command("pos1 hall", "/pos1 120,208,100");
        command("pos2 hall", "/pos2 130,214,110");
        command("define hall", "rg define hall");
        command("flag greeting", "rg flag hall greeting Welcome to the hall");
        command("flag farewell", "rg flag hall farewell Goodbye from the hall");
        command("info test", "rg info test");
        command("list", "rg list");

        // ---- Stage: a plain player. WorldGuard caches the bypass permission for two seconds ---
        at(() -> {
            bot.setOp(false);
            say("deopped op=" + bot.isOp());
        });
        clock += 50L;
        at(() ->
                say(
                        "permissions bypass="
                                + bot.hasPermission("worldguard.region.bypass.world")
                                + " define="
                                + bot.hasPermission("worldguard.region.define")));

        // ---- Build, use, containers -----------------------------------------------------------
        at(() -> {
            BlockBreakEvent inside = new BlockBreakEvent(block(102, Y + 1, 108), actor);
            call(inside);
            report("break inside", inside.isCancelled(), "");
        });
        at(() -> {
            BlockBreakEvent outside = new BlockBreakEvent(block(90, Y + 1, 108), actor);
            call(outside);
            report("break outside", outside.isCancelled(), "");
        });
        at(() -> {
            Block target = block(104, Y + 1, 108);
            BlockPlaceEvent place =
                    new BlockPlaceEvent(
                            target,
                            target.getState(),
                            block(104, Y, 108),
                            new ItemStack(Material.DIRT),
                            actor,
                            true,
                            EquipmentSlot.HAND);
            call(place);
            report("place inside", place.isCancelled(), " canBuild=" + place.canBuild());
        });
        at(() -> {
            Block target = block(91, Y + 1, 108);
            BlockPlaceEvent place =
                    new BlockPlaceEvent(
                            target,
                            target.getState(),
                            block(91, Y, 108),
                            new ItemStack(Material.DIRT),
                            actor,
                            true,
                            EquipmentSlot.HAND);
            call(place);
            report("place outside", place.isCancelled(), " canBuild=" + place.canBuild());
        });
        at(() -> click("chest inside", block(102, Y + 1, 102)));
        at(() -> click("chest outside", block(90, Y + 1, 102)));
        at(() -> click("door inside", block(104, Y + 1, 102)));
        at(() -> click("button inside", block(106, Y + 1, 102)));
        at(() -> click("lever inside", block(108, Y + 1, 102)));
        at(() -> click("button outside", block(92, Y + 1, 102)));

        // ---- PvP: the attacker and the victim stand inside, then outside --------------------
        at(() -> bot.teleport(new Location(world, 106.5, Y + 1, 106.5)));
        at(() -> {
            EntityDamageByEntityEvent hit =
                    new EntityDamageByEntityEvent(
                            actor, bot, EntityDamageEvent.DamageCause.ENTITY_ATTACK, 2.0);
            call(hit);
            report("hit player inside", hit.isCancelled(), "");
        });
        at(() -> bot.teleport(new Location(world, 92.5, Y + 1, 106.5)));
        at(() -> {
            EntityDamageByEntityEvent hit =
                    new EntityDamageByEntityEvent(
                            actor, bot, EntityDamageEvent.DamageCause.ENTITY_ATTACK, 2.0);
            call(hit);
            report("hit player outside", hit.isCancelled(), "");
        });

        at(() -> {
            // Diagnostics for the PvP rows: identity as WorldGuard compares it, and a plain
            // animal hit inside (build deny covers it), which shows the damage path works.
            say(
                    "pvp identity actorEqualsBot="
                            + actor.equals(bot)
                            + " botEqualsActor="
                            + bot.equals(actor)
                            + " sameName="
                            + actor.getName().equals(bot.getName()));
            bot.teleport(new Location(world, 106.5, Y + 1, 106.5));
        });
        at(() -> {
            Entity cow = world.spawnEntity(new Location(world, 93.5, Y + 1, 93.5), EntityType.COW);
            cow.teleport(new Location(world, 106.5, Y + 1, 107.5));
            EntityDamageByEntityEvent hit =
                    new EntityDamageByEntityEvent(
                            actor, cow, EntityDamageEvent.DamageCause.ENTITY_ATTACK, 2.0);
            call(hit);
            report("hit cow inside", hit.isCancelled(), "");
            cow.remove();
        });
        // ---- Mobs of ADR-071 W2: what a stranger may do to them inside a region ----------------
        at(() -> mob("strider saddle inside", world, EntityType.STRIDER, false, Material.SADDLE));
        at(() -> mob("strider ride inside", world, EntityType.STRIDER, true, Material.AIR));
        at(() -> mob("sheep shears inside", world, EntityType.SHEEP, false, Material.SHEARS));
        at(() -> mob("horse saddle inside", world, EntityType.HORSE, false, Material.SADDLE));
        at(() -> {
            Entity strider =
                    world.spawnEntity(new Location(world, 93.5, Y + 1, 93.5), EntityType.STRIDER);
            alone(strider);
            strider.teleport(new Location(world, 106.5, Y + 1, 107.5));
            EntityDamageByEntityEvent hit =
                    new EntityDamageByEntityEvent(
                            actor, strider, EntityDamageEvent.DamageCause.ENTITY_ATTACK, 2.0);
            call(hit);
            report("strider hit inside", hit.isCancelled(), "");
            strider.remove();
        });

        // ---- A rocket without a shooter, as a dispenser's: WorldGuard asks who spawned it
        // --------
        at(() -> unowned("firework hit inside", world, 106.5, 107.5));
        at(() -> unowned("firework hit outside", world, 93.5, 105.5));

        // ---- Mob spawning ---------------------------------------------------------------------
        at(() -> spawn("spawn inside", new Location(world, 105.5, Y + 1, 105.5)));
        at(() -> spawn("spawn outside", new Location(world, 93.5, Y + 1, 105.5)));
        at(() -> {
            // A natural spawn: the entity is made outside, moved in and then offered to the
            // event, because only the listeners can be driven with a synthesised reason.
            Entity zombie =
                    world.spawnEntity(new Location(world, 93.5, Y + 1, 93.5), EntityType.ZOMBIE);
            zombie.teleport(new Location(world, 106.5, Y + 1, 106.5));
            CreatureSpawnEvent natural =
                    new CreatureSpawnEvent(
                            (LivingEntity) zombie, CreatureSpawnEvent.SpawnReason.NATURAL);
            call(natural);
            report("natural spawn inside", natural.isCancelled(), "");
            zombie.remove();
        });

        // ---- Real movement (ADR-030). The bot client walks with movement packets on the cue
        // below and answers with /wgdone; each step then reports where the server holds the
        // player. Greeting and farewell first, from outside: WorldGuard's exit handler keeps the
        // flag value it saw on entering, so exit is tested last and never "allowed" from inside.
        // The strip z = 99 lies outside both regions (they start at z = 100), so the walk to the
        // hall does not cross the denied region. The chest at (102, 102) blocks a walk through
        // the middle of the test region, so the walks into it keep to z = 100.
        at(() -> teleportBot(world, 95.5, 105.5));
        later(next -> walk("settle outside", 96.5, 99.5, next));
        later(next -> walk("walk to hall edge", 118.5, 99.5, next));
        later(next -> walk("enter hall (greeting)", 121.5, 105.5, next));
        later(next -> walk("inside hall", 123.5, 105.5, next));
        later(next -> walk("leave hall (farewell)", 118.5, 99.5, next));
        later(next -> walk("back to the start", 96.5, 99.5, next));
        // ---- Entry deny, then entry allowed, then exit deny ----------------------------------
        later(next -> walk("enter test (entry deny)", 105.5, 100.5, next));
        later(next -> flagThen("allow entry", "rg flag test entry", next));
        later(next -> walk("enter test (entry allowed)", 105.5, 100.5, next));
        later(next -> walk("leave test (exit deny)", 96.5, 99.5, next));
        // ---- Teleports into the region, entry denied again. Paper: WorldGuard cancels the
        // PlayerTeleportEvent (testMoveTo with MOVE_TYPE TELEPORT). Eris: the plugin decides
        // last, so the same cancel must stop the plugin's own teleport and the vanilla /tp.
        later(next -> flagThen("deny entry again", "rg flag test entry deny", next));
        later(next -> {
            teleportBot(world, 95.5, 105.5);
            say("teleport out of test at=" + blockOf(bot.getLocation()));
            next.run();
        });
        later(next -> {
            bot.teleport(new Location(world, 105.5, Y + 1, 105.5));
            say("teleport into test at=" + blockOf(bot.getLocation()));
            next.run();
        });
        // A real vanilla /tp, typed on the console by the harness on the cue: Bukkit's
        // dispatchCommand does not reach vanilla commands on Eris. The first one is the control:
        // it lands outside the region, so the refused one below is known to run.
        later(next -> consoleTp("tp outside (control)", 97.5, next));
        later(next -> consoleTp("tp into test", 105.5, next));
        // ---- Placements of two blocks by real right clicks (BlockMultiPlaceEvent). The bot faces
        // east. The first bed has its foot outside the test region and its head inside.
        later(next -> place("bed across border", Material.RED_BED, 99, 105, 1, 0, next));
        later(next -> place("bed outside", Material.RED_BED, 93, 105, 1, 0, next));
        later(next -> place("door outside", Material.OAK_DOOR, 93, 108, 0, 1, next));
        later(next -> {
            tallGrass(95, 108);
            place("door over grass", Material.OAK_DOOR, 95, 108, 0, 1, next);
        });
        at(this::runTail);
    }

    // ---- the tail of the scenario: steps that wait for the bot client ---------------------------

    private final java.util.ArrayDeque<java.util.function.Consumer<Runnable>> tail =
            new java.util.ArrayDeque<>();
    private Runnable walkDone;
    private int walkSerial;

    private void later(java.util.function.Consumer<Runnable> step) {
        tail.add(step);
    }

    /** Runs the next tail step; each step calls its argument when it is over. */
    private void runTail() {
        java.util.function.Consumer<Runnable> step = tail.poll();
        if (step == null) {
            finishScenario();
            return;
        }
        Runnable next = () -> Bukkit.getScheduler().runTaskLater(this, this::runTail, GAP);
        try {
            step.accept(next);
        } catch (Throwable t) {
            say("step threw " + t.getClass().getSimpleName() + " " + t.getMessage());
            next.run();
        }
    }

    private void consoleTp(String label, double x, Runnable next) {
        bot.sendMessage("wg: console tp " + BOT + " " + x + " " + (Y + 1) + " 105.5");
        Bukkit.getScheduler()
                .runTaskLater(
                        this,
                        () -> {
                            say(label + " at=" + blockOf(bot.getLocation()));
                            next.run();
                        },
                        40L);
    }

    /**
     * Has the bot right click the top of the floor at {@code (x, z)} with {@code item} and prints
     * the place event and what is left at the two positions, the second one being {@code dx} east
     * and {@code dy} up of the first.
     */
    private void place(String label, Material item, int x, int z, int dx, int dy, Runnable next) {
        bot.getInventory().setHeldItemSlot(0);
        bot.getInventory().setItem(0, new ItemStack(item));
        bot.teleport(new Location(bot.getWorld(), x - 2.5, Y + 1, z + 0.5, -90f, 45f));
        Bukkit.getScheduler()
                .runTaskLater(
                        this,
                        () -> {
                            placed.clear();
                            bot.sendMessage("wg: use " + x + " " + Y + " " + z + " 1");
                        },
                        20L);
        Bukkit.getScheduler()
                .runTaskLater(
                        this,
                        () -> {
                            ItemStack held = bot.getInventory().getItem(0);
                            say(
                                    label
                                            + " cancelled="
                                            + placed
                                            + " after="
                                            + block(x, Y + 1, z).getType()
                                            + ","
                                            + block(x + dx, Y + 1 + dy, z).getType()
                                            + " held="
                                            + (held == null ? 0 : held.getAmount()));
                            next.run();
                        },
                        60L);
    }

    private void tallGrass(int x, int z) {
        block(x, Y, z).setType(Material.DIRT, false);
        for (String half : new String[] {"lower", "upper"}) {
            block(x, half.equals("lower") ? Y + 1 : Y + 2, z)
                    .setBlockData(
                            Bukkit.createBlockData("minecraft:tall_grass[half=" + half + "]"),
                            false);
        }
    }

    /** The place events of the bot's own clicks, as the last listeners saw them. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlace(BlockPlaceEvent event) {
        if (event.getPlayer() == actor) {
            return;
        }
        List<String> replaced = new ArrayList<>();
        if (event instanceof BlockMultiPlaceEvent multi) {
            multi.getReplacedBlockStates()
                    .forEach(state -> replaced.add(describe(state.getLocation(), state.getType())));
        }
        placed.add(
                event.isCancelled()
                        + " event="
                        + event.getEventName()
                        + " block="
                        + describe(event.getBlock().getLocation(), event.getBlock().getType())
                        + " was="
                        + event.getBlockReplacedState().getType()
                        + " against="
                        + blockOf(event.getBlockAgainst().getLocation())
                        + " item="
                        + event.getItemInHand().getType()
                        + " hand="
                        + event.getHand()
                        + " states="
                        + replaced);
    }

    private static String describe(Location at, Material type) {
        return blockOf(at) + ":" + type;
    }

    private void teleportBot(World world, double x, double z) {
        bot.teleport(new Location(world, x, Y + 1, z));
    }

    /** A flag command as an operator, then the next step once the status is dropped again. */
    private void flagThen(String label, String line, Runnable next) {
        clock = 20L;
        flagAsOperator(label, line);
        at(next);
    }

    /**
     * Cues the bot client to walk to {@code (x, z)} with real movement packets; when it reports
     * back with {@code /wgdone} the server's own view of the player is printed. A walk that never
     * ends is reported after 20 seconds.
     */
    private void walk(String label, double x, double z, Runnable next) {
        Location from = bot.getLocation();
        int serial = ++walkSerial;
        walkDone =
                () -> {
                    walkDone = null;
                    Location now = bot.getLocation();
                    // The server moved the player short of the target: something put it back.
                    boolean pushedBack =
                            Math.abs(now.getX() - x) > 0.75 || Math.abs(now.getZ() - z) > 0.75;
                    say(
                            label
                                    + " cancelled="
                                    + pushedBack
                                    + " from="
                                    + blockOf(from)
                                    + " at="
                                    + blockOf(now)
                                    + " region="
                                    + regionOf(now));
                    next.run();
                };
        bot.sendMessage("wg: walk " + x + " " + z + " wgdone");
        Bukkit.getScheduler()
                .runTaskLater(
                        this,
                        () -> {
                            if (walkDone != null && walkSerial == serial) {
                                Runnable done = walkDone;
                                say(label + " timed out waiting for the client");
                                done.run();
                            }
                        },
                        400L);
    }

    private static String regionOf(Location at) {
        int x = at.getBlockX();
        int z = at.getBlockZ();
        if (z >= 100 && z <= 110) {
            if (x >= 100 && x <= 110) {
                return "test";
            }
            if (x >= 120 && x <= 130) {
                return "hall";
            }
        }
        return "none";
    }

    @Override
    public boolean onCommand(
            org.bukkit.command.CommandSender sender,
            org.bukkit.command.Command command,
            String label,
            String[] args) {
        if (command.getName().equals("wgdone")
                && sender instanceof Player who
                && who.getName().equals(BOT)
                && walkDone != null) {
            // The server thread, after the last movement packet of the walk was processed.
            Runnable done = walkDone;
            Bukkit.getScheduler().runTaskLater(this, done, 5L);
            return true;
        }
        return false;
    }

    private void finishScenario() {
        clock = 20L;
        at(() -> {
            bot.setOp(true);
        });
        command("save", "rg save");
        clock += 40L;
        at(this::reportRegionsFile);
        at(() -> say("adapter notices=" + notices));
        at(() -> bot.sendMessage("wg: scenario done"));
        say("scheduled until tick " + clock);
    }

    private void buildPlatform(World world) {
        // The sky at this height is air; only the floor is laid.
        for (int x = 88; x <= 132; x++) {
            for (int z = 98; z <= 110; z++) {
                block(x, Y, z).setType(Material.STONE, false);
            }
        }
        for (int x : new int[] {102, 90}) {
            block(x, Y + 1, 102)
                    .setBlockData(Bukkit.createBlockData("minecraft:chest[facing=north]"), false);
        }
        block(102, Y + 1, 108).setType(Material.STONE, false);
        block(90, Y + 1, 108).setType(Material.STONE, false);
        block(104, Y + 1, 102)
                .setBlockData(
                        Bukkit.createBlockData(
                                "minecraft:oak_door[half=lower,facing=north,open=false,hinge=left,powered=false]"),
                        false);
        block(104, Y + 2, 102)
                .setBlockData(
                        Bukkit.createBlockData(
                                "minecraft:oak_door[half=upper,facing=north,open=false,hinge=left,powered=false]"),
                        false);
        for (int x : new int[] {106, 92}) {
            block(x, Y + 1, 102)
                    .setBlockData(
                            Bukkit.createBlockData("minecraft:oak_button[face=floor,facing=north]"),
                            false);
        }
        block(108, Y + 1, 102)
                .setBlockData(
                        Bukkit.createBlockData("minecraft:lever[face=floor,facing=north]"), false);
        say(
                "platform chest="
                        + block(102, Y + 1, 102).getType()
                        + " door="
                        + block(104, Y + 1, 102).getType()
                        + " button="
                        + block(106, Y + 1, 102).getType()
                        + " lever="
                        + block(108, Y + 1, 102).getType());
    }

    // ---- probes ------------------------------------------------------------------------------

    private void click(String label, Block clicked) {
        PlayerInteractEvent event =
                new PlayerInteractEvent(
                        actor,
                        Action.RIGHT_CLICK_BLOCK,
                        null,
                        clicked,
                        BlockFace.UP,
                        EquipmentSlot.HAND);
        call(event);
        report(
                label,
                event.isCancelled(),
                " useBlock=" + event.useInteractedBlock() + " useItem=" + event.useItemInHand());
    }

    /**
     * A rocket nobody set off, as a dispenser's is to WorldGuard (it has no spawning entity), and a
     * hit of it on a cow at {@code (x, z)}.
     */
    private void unowned(String label, World world, double x, double z) {
        org.bukkit.entity.Firework rocket =
                (org.bukkit.entity.Firework)
                        world.spawnEntity(
                                new Location(world, 114.5, Y + 3, 99.5),
                                EntityType.FIREWORK_ROCKET);
        Entity cow = world.spawnEntity(new Location(world, 93.5, Y + 1, 93.5), EntityType.COW);
        cow.teleport(new Location(world, x, Y + 1, z));
        EntityDamageByEntityEvent hit =
                new EntityDamageByEntityEvent(
                        rocket, cow, EntityDamageEvent.DamageCause.ENTITY_EXPLOSION, 2.0);
        call(hit);
        report(label, hit.isCancelled(), " shooter=" + rocket.getShooter());
        cow.remove();
        rocket.remove();
    }

    /**
     * Takes the jockey a spawn may have rolled off {@code mob}: an entity with a passenger is not
     * teleported.
     */
    private static void alone(Entity mob) {
        mob.getPassengers().forEach(Entity::remove);
        mob.eject();
    }

    /** A right click on a mob standing inside the test region, holding {@code held}. */
    private void mob(String label, World world, EntityType type, boolean saddled, Material held) {
        Entity mob = world.spawnEntity(new Location(world, 93.5, Y + 1, 93.5), type);
        alone(mob);
        mob.teleport(new Location(world, 106.5, Y + 1, 107.5));
        if (mob instanceof org.bukkit.entity.Steerable steerable) {
            steerable.setSaddle(saddled);
        }
        bot.getInventory().setItemInMainHand(new ItemStack(held));
        org.bukkit.event.player.PlayerInteractEntityEvent click =
                new org.bukkit.event.player.PlayerInteractEntityEvent(
                        actor, mob, EquipmentSlot.HAND);
        call(click);
        report(label, click.isCancelled(), "");
        bot.getInventory().setItemInMainHand(null);
        mob.remove();
    }

    private void spawn(String label, Location where) {
        spawnReasons.clear();
        String outcome;
        try {
            Entity spawned = where.getWorld().spawnEntity(where, EntityType.ZOMBIE);
            outcome =
                    "entity="
                            + (spawned != null)
                            + (spawned != null ? " valid=" + spawned.isValid() : "");
            if (spawned != null) {
                spawned.remove();
            }
        } catch (Throwable t) {
            outcome = "threw " + t.getClass().getSimpleName();
        }
        say(label + " " + outcome + " events=" + spawnReasons);
    }

    /**
     * The stored regions, parsed with Bukkit's YAML loader and printed as sorted {@code key=value}
     * pairs per region: the layout of the file, the order of its flag map (a hash map: it varies on
     * Paper itself) and the line wrapping do not matter, the values do, including values that
     * contain a comma.
     */
    private void reportRegionsFile() {
        Path file =
                getServer()
                        .getPluginsFolder()
                        .toPath()
                        .resolve("WorldGuard/worlds/world/regions.yml");
        if (!Files.isRegularFile(file)) {
            say("regions.yml absent");
            return;
        }
        org.bukkit.configuration.file.YamlConfiguration yaml =
                org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(file.toFile());
        org.bukkit.configuration.ConfigurationSection regions =
                yaml.getConfigurationSection("regions");
        if (regions == null) {
            say("regions.yml has no regions");
            return;
        }
        List<String> names = new ArrayList<>(regions.getKeys(false));
        java.util.Collections.sort(names);
        say("regions.yml regions=" + names);
        for (String name : names) {
            java.util.Map<String, Object> values = new java.util.TreeMap<>();
            for (java.util.Map.Entry<String, Object> entry :
                    regions.getConfigurationSection(name).getValues(true).entrySet()) {
                if (!(entry.getValue() instanceof org.bukkit.configuration.ConfigurationSection)) {
                    values.put(entry.getKey(), entry.getValue());
                }
            }
            say("regions.yml " + name + " " + values);
        }
    }

    // ---- plumbing ----------------------------------------------------------------------------

    private void report(String label, boolean cancelled, String extra) {
        say(label + " cancelled=" + cancelled + extra + " heard=" + heardNow());
    }

    private List<String> heardNow() {
        List<String> out = new ArrayList<>();
        for (String line : heard) {
            String plain = line.replaceAll("\u00a7.", "");
            // WorldEdit tells an operator once that it runs without its version adapter: a
            // documented difference of the adapter-less path, counted apart (see the wedrive
            // fixture) so the other lines compare like for like.
            if (plain.startsWith("This WorldEdit version does not fully support your version")) {
                notices++;
                continue;
            }
            out.add(plain);
        }
        return out;
    }

    private void call(Event event) {
        heard.clear();
        Bukkit.getPluginManager().callEvent(event);
    }

    private Block block(int x, int y, int z) {
        return bot.getWorld().getBlockAt(x, y, z);
    }

    private static String blockOf(Location location) {
        return location.getBlockX() + "," + location.getBlockY() + "," + location.getBlockZ();
    }

    /**
     * A view of the bot that records what plugins tell it. With {@code identity} set it is a
     * different player: its own id and name, equal only to itself, standing where the bot stands.
     */
    private Player proxy(Player target, UUID identity) {
        Object[] self = new Object[1];
        Player made =
                (Player)
                        java.lang.reflect.Proxy.newProxyInstance(
                                getClass().getClassLoader(),
                                new Class<?>[] {Player.class},
                                (proxy, method, args) -> {
                                    String name = method.getName();
                                    if (name.equals("sendMessage")
                                            && args != null
                                            && args.length > 0) {
                                        if (identity == null) {
                                            heard.add(text(args));
                                        }
                                        return null;
                                    }
                                    if (name.equals("spigot") && identity == null) {
                                        return recorder;
                                    }
                                    if (name.equals("equals") && args != null && args.length == 1) {
                                        return proxy == args[0];
                                    }
                                    if (name.equals("hashCode")) {
                                        return System.identityHashCode(proxy);
                                    }
                                    if (identity != null && name.equals("getUniqueId")) {
                                        return identity;
                                    }
                                    if (identity != null
                                            && (name.equals("getName")
                                                    || name.equals("getDisplayName")
                                                    || name.equals("getPlayerListName"))) {
                                        return "Victim";
                                    }
                                    try {
                                        return method.invoke(target, args);
                                    } catch (java.lang.reflect.InvocationTargetException e) {
                                        throw e.getCause();
                                    }
                                });
        self[0] = made;
        return made;
    }

    private static String text(Object[] args) {
        for (Object arg : args) {
            if (arg instanceof Component component) {
                return LegacyComponentSerializer.legacySection().serialize(component);
            }
        }
        Object last = args[args.length - 1];
        if (last instanceof String[] many) {
            return String.join("|", many);
        }
        return String.valueOf(last);
    }

    private void at(Runnable action) {
        Bukkit.getScheduler()
                .runTaskLater(
                        this,
                        () -> {
                            try {
                                action.run();
                            } catch (Throwable t) {
                                say(
                                        "step threw "
                                                + t.getClass().getSimpleName()
                                                + " "
                                                + t.getMessage());
                            }
                        },
                        clock);
        clock += GAP;
    }

    /** Runs a flag command as an operator, then drops the status and outwaits the bypass cache. */
    private void flagAsOperator(String label, String line) {
        at(() -> bot.setOp(true));
        command(label, line);
        at(() -> bot.setOp(false));
        clock += 50L;
    }

    private void command(String label, String line) {
        long start = clock;
        Bukkit.getScheduler()
                .runTaskLater(
                        this,
                        () -> {
                            heard.clear();
                            boolean ok;
                            try {
                                ok = Bukkit.dispatchCommand(actor, line);
                            } catch (Throwable t) {
                                ok = false;
                                say(label + " threw " + t.getClass().getSimpleName());
                            }
                            boolean ran = ok;
                            Bukkit.getScheduler()
                                    .runTaskLater(
                                            this,
                                            () ->
                                                    say(
                                                            label
                                                                    + " ran="
                                                                    + ran
                                                                    + " heard="
                                                                    + heardNow()),
                                            GAP / 2);
                        },
                        start);
        clock += GAP + GAP / 2;
    }
}
