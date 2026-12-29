// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.raiddrive;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.Difficulty;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Raid;
import org.bukkit.World;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.entity.Raider;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.raid.RaidFinishEvent;
import org.bukkit.event.raid.RaidSpawnWaveEvent;
import org.bukkit.event.raid.RaidStopEvent;
import org.bukkit.event.raid.RaidTriggerEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

/**
 * Fixture (ADR-070 track R): when {@code ErisBot} joins it builds a village (a bed a villager
 * claims), gives the bot Bad Omen and records the raid events: a refused trigger, a raid whose
 * waves the listener kills to a victory and its end, and a raid stopped by peace. It calls no
 * event.
 */
public final class RaidDrivePlugin extends JavaPlugin implements Listener {

    private static final String BOT = "ErisBot";
    private static final int X = 318;
    private static final int Z = 216;

    private final Deque<Consumer<Runnable>> steps = new ArrayDeque<>();
    private final List<String> events = new ArrayList<>();
    private Player bot;
    private World world;
    private int y;
    private Raid current;

    private boolean refuse;
    private Raid waveRaid;
    private List<Raider> waveRaiders = List.of();
    private Raider waveLeader;
    private boolean killWaves;

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        say("enabled");
    }

    private void say(String text) {
        getServer().getConsoleSender().sendMessage("raid: " + text);
    }

    // ---- the record -----------------------------------------------------------------------

    private static String facts(Raid raid) {
        return "status="
                + raid.getStatus()
                + " started="
                + raid.isStarted()
                + " omen="
                + raid.getBadOmenLevel()
                + " spawned="
                + raid.getSpawnedGroups()
                + " waves="
                + raid.getTotalWaves()
                + " groups="
                + raid.getTotalGroups()
                + " heroes="
                + raid.getHeroes().size();
    }

    @EventHandler
    public void on(RaidTriggerEvent event) {
        Raid raid = event.getRaid();
        events.add(
                "trigger "
                        + event.getPlayer().getName()
                        + " "
                        + event.getWorld().getName()
                        + " "
                        + facts(raid));
        if (refuse) {
            event.setCancelled(true);
            return;
        }
        raid.setBadOmenLevel(1);
        current = raid;
    }

    @EventHandler
    public void on(RaidSpawnWaveEvent event) {
        Raid raid = event.getRaid();
        List<Raider> raiders = event.getRaiders();
        Raider leader = event.getPatrolLeader();
        events.add(
                "wave leader="
                        + (leader != null && raiders.contains(leader))
                        + " raiders="
                        + !raiders.isEmpty()
                        + " same="
                        + (current != null && current.getId() == raid.getId())
                        + " alive="
                        + !raid.getRaiders().isEmpty()
                        + " health="
                        + (raid.getTotalHealth() > 0)
                        + " "
                        + facts(raid));
        waveRaid = raid;
        waveRaiders = new ArrayList<>(raiders);
        waveLeader = leader;
        if (killWaves) {
            // The raid's list, not the event's: Paper's event leaves the rider of a ravager out.
            for (Raider raider : new ArrayList<>(raid.getRaiders())) {
                raider.damage(1000, bot);
            }
        }
    }

    @EventHandler
    public void on(RaidFinishEvent event) {
        events.add(
                "finish winners="
                        + event.getWinners().stream().map(Player::getName).toList()
                        + " "
                        + facts(event.getRaid()));
    }

    @EventHandler
    public void on(RaidStopEvent event) {
        events.add("stop " + event.getReason() + " " + facts(event.getRaid()));
    }

    // ---- the scenario ----------------------------------------------------------------------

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
                    bot.setGameMode(GameMode.CREATIVE);
                    y = world.getHighestBlockYAt(X, Z) + 1;
                    for (int x = X - 6; x <= X + 6; x++) {
                        for (int z = Z - 6; z <= Z + 6; z++) {
                            world.getBlockAt(x, y - 1, z).setType(Material.STONE);
                        }
                    }
                    bot.teleport(new Location(world, X + 0.5, y, Z + 0.5));
                });
        then(40, () -> bot.sendMessage("wg: walk " + (X + 1.5) + " " + (Z + 0.5) + " raiddone"));
        for (String command :
                new String[] {
                    "gamerule logAdminCommands false",
                    "gamerule doWeatherCycle false",
                    "gamerule doDaylightCycle false",
                    "gamerule doMobSpawning false",
                    "gamerule disableRaids false",
                    "difficulty normal",
                    "time set 1000"
                }) {
            console(command);
        }
        then(10, () -> {});
        then(
                1,
                () -> {
                    int bedX = X + 2;
                    bot.sendMessage(
                            "wg: console setblock "
                                    + bedX
                                    + " "
                                    + y
                                    + " "
                                    + Z
                                    + " red_bed[part=foot,facing=east]");
                    bot.sendMessage(
                            "wg: console setblock "
                                    + (bedX + 1)
                                    + " "
                                    + y
                                    + " "
                                    + Z
                                    + " red_bed[part=head,facing=east]");
                    bot.sendMessage(
                            "wg: console summon villager "
                                    + (X - 2)
                                    + " "
                                    + y
                                    + " "
                                    + Z
                                    + " {Invulnerable:1b}");
                });
        then(100, () -> {});

        // A refused raid: nothing starts and the omen is gone.
        then(1, () -> refuse = true);
        omen();
        waitFor(() -> events.stream().anyMatch(e -> e.startsWith("trigger")), 3000);
        then(40, () -> {});
        report("refused", () -> "omen=" + bot.hasPotionEffect(PotionEffectType.RAID_OMEN));

        // A raid fought to the end: every wave is killed as it appears.
        then(
                1,
                () -> {
                    refuse = false;
                    killWaves = true;
                });
        omen();
        waitFor(() -> events.stream().anyMatch(e -> e.startsWith("finish")), 3000);
        report(
                "victory",
                () -> "hero=" + bot.hasPotionEffect(PotionEffectType.HERO_OF_THE_VILLAGE));
        waitFor(() -> events.stream().anyMatch(e -> e.startsWith("stop")), 1200);
        report("celebrated", () -> "done");

        // A raid that peace ends.
        then(
                1,
                () -> {
                    killWaves = false;
                    bot.removePotionEffect(PotionEffectType.HERO_OF_THE_VILLAGE);
                });
        omen();
        waitFor(() -> events.stream().anyMatch(e -> e.startsWith("wave")), 3000);
        report("first wave", () -> "done");
        then(1, () -> say("members: " + members()));
        then(1, () -> world.setDifficulty(Difficulty.PEACEFUL));
        waitFor(() -> events.stream().anyMatch(e -> e.startsWith("stop")), 600);
        report("peace", () -> "done");

        then(1, () -> bot.sendMessage("wg: scenario done"));
        later(40, this::run);
    }

    /**
     * Every member of {@code Raider} (ADR-070 Amendment A): the reads of the wave, then each setter
     * on a pillager spawned here and removed in the same tick, so that the raid is not changed.
     */
    private String members() {
        StringBuilder out = new StringBuilder();
        Raider member = waveRaiders.get(0);
        out.append("member raid=")
                .append(member.getRaid() != null && member.getRaid().getId() == waveRaid.getId())
                .append(" wave=")
                .append(member.getWave())
                .append(" leads=")
                .append(waveLeader.isPatrolLeader())
                .append(" join=")
                .append(member.isCanJoinRaid());
        Raider raider =
                (Raider)
                        world.spawnEntity(
                                new Location(world, X + 3.5, y, Z + 3.5), EntityType.PILLAGER);
        out.append(" | raid=").append(raider.getRaid() == null);
        raider.setWave(3);
        out.append(" wave=").append(raider.getWave());
        out.append(" ").append(error(() -> raider.setWave(-1)));
        raider.setTicksOutsideRaid(7);
        out.append(" outside=").append(raider.getTicksOutsideRaid());
        out.append(" ").append(error(() -> raider.setTicksOutsideRaid(-1)));
        for (boolean on : new boolean[] {true, false}) {
            raider.setCanJoinRaid(on);
            raider.setPatrolLeader(on);
            raider.setCelebrating(on);
            out.append(" ")
                    .append(on)
                    .append("->")
                    .append(raider.isCanJoinRaid())
                    .append(raider.isPatrolLeader())
                    .append(raider.isCelebrating());
        }
        raider.setPatrolTarget(world.getBlockAt(X, y, Z));
        out.append(" target=").append(world.getBlockAt(X, y, Z).equals(raider.getPatrolTarget()));
        raider.setPatrolTarget(null);
        out.append(" cleared=").append(raider.getPatrolTarget() == null);
        out.append(" ")
                .append(
                        error(() ->
                                raider.setPatrolTarget(
                                        Bukkit.getWorlds().get(1).getBlockAt(0, 70, 0))));
        raider.setRaid(waveRaid);
        out.append(" set=")
                .append(raider.getRaid() != null && raider.getRaid().getId() == waveRaid.getId())
                .append(" listed=")
                .append(waveRaid.getRaiders().contains(raider));
        raider.setRaid(null);
        out.append(" unset=").append(raider.getRaid() == null);
        out.append(" sound=").append(raider.getCelebrationSound());
        raider.remove();
        return out.toString();
    }

    private static String error(Runnable call) {
        try {
            call.run();
            return "no error";
        } catch (IllegalArgumentException e) {
            return "refused " + e.getMessage();
        }
    }

    private void omen() {
        then(
                1,
                () -> {
                    bot.removePotionEffect(PotionEffectType.BAD_OMEN);
                    bot.addPotionEffect(new PotionEffect(PotionEffectType.BAD_OMEN, 12000, 0));
                });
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

    /** Goes on when the condition holds, or after {@code ticks} with a line saying it did not. */
    private void waitFor(BooleanSupplier condition, int ticks) {
        steps.add(next -> poll(condition, ticks, next));
    }

    private void poll(BooleanSupplier condition, int left, Runnable next) {
        if (condition.getAsBoolean()) {
            later(5, next);
        } else if (left <= 0) {
            say("timed out");
            next.run();
        } else {
            later(5, () -> poll(condition, left - 5, next));
        }
    }

    private void console(String command) {
        then(10, () -> bot.sendMessage("wg: console " + command));
    }

    private void report(String label, java.util.function.Supplier<String> state) {
        then(
                1,
                () -> {
                    say(label + ": " + state.get() + " events=" + events);
                    events.clear();
                });
    }
}
