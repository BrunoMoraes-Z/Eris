// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.fireprobe;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.block.BlockSpreadEvent;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * A plain listener for the fire events (ADR-039). Events inside a declared zone are recorded, once
 * per distinct text, in two forms: a summary (event, cause, zone, cancelled) that does not depend
 * on which block the random fire picked, and a detail with every field, for stages where only one
 * block can be picked. Ages of fire are random, so they are never recorded.
 *
 * <p>A zone can also act, the way a protection plugin does: cancel the ignitions of a player,
 * cancel a spread, or replace the new state of a spread.
 */
public final class FireProbePlugin extends JavaPlugin implements Listener {

    private record Zone(String name, int x1, int z1, int x2, int z2) {
        boolean holds(Block block) {
            return block.getX() >= x1
                    && block.getX() <= x2
                    && block.getZ() >= z1
                    && block.getZ() <= z2;
        }
    }

    private record Seen(String zone, String cause, String summary, String detail) {}

    private final List<Zone> zones = new ArrayList<>();
    private final Set<Seen> seen = new java.util.LinkedHashSet<>();

    /** Positions an ignite was fired for, to show that it came before the spread. */
    private final Set<String> ignited = new TreeSet<>();

    private final Set<String> cancelPlayerIgnites = new TreeSet<>();
    private final Set<String> cancelSpreads = new TreeSet<>();
    private final java.util.Map<String, Material> replacements = new java.util.HashMap<>();

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getConsoleSender().sendMessage("fire: probe enabled");
    }

    private Zone zoneOf(Block block) {
        for (Zone zone : zones) {
            if (zone.holds(block)) {
                return zone;
            }
        }
        return null;
    }

    private static String at(Block block) {
        return block == null ? "-" : block.getX() + "," + block.getY() + "," + block.getZ();
    }

    /** Which fireball interfaces the igniting entity answers, as a protection plugin tests. */
    private static String kind(BlockIgniteEvent event) {
        org.bukkit.entity.Entity entity = event.getIgnitingEntity();
        if (entity instanceof org.bukkit.entity.SmallFireball) {
            return entity instanceof org.bukkit.entity.Fireball ? "SmallFireball" : "?";
        }
        if (entity instanceof org.bukkit.entity.LargeFireball) {
            return entity instanceof org.bukkit.entity.Fireball ? "LargeFireball" : "?";
        }
        return entity instanceof org.bukkit.entity.Fireball ? "Fireball" : "-";
    }

    /** Before the recording handlers: what a protection plugin would decide. */
    @EventHandler(priority = EventPriority.NORMAL)
    public void decide(BlockIgniteEvent event) {
        Zone zone = zoneOf(event.getBlock());
        if (zone != null && event.getPlayer() != null && cancelPlayerIgnites.contains(zone.name)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void decide(BlockSpreadEvent event) {
        Zone zone = zoneOf(event.getBlock());
        if (zone == null || event.getNewState().getType() != Material.FIRE) {
            return;
        }
        if (cancelSpreads.contains(zone.name)) {
            event.setCancelled(true);
            // A mark for the driver, so that it can wait for a refusal that leaves no trace.
            event.getBlock().getRelative(0, 10, 0).setType(Material.GOLD_BLOCK);
            return;
        }
        Material replacement = replacements.get(zone.name);
        if (replacement != null) {
            BlockState state = event.getNewState();
            state.setType(replacement);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void on(BlockIgniteEvent event) {
        Zone zone = zoneOf(event.getBlock());
        if (zone == null) {
            return;
        }
        ignited.add(at(event.getBlock()));
        String cause = event.getCause().name();
        String entity =
                event.getIgnitingEntity() == null
                        ? "-"
                        : event.getIgnitingEntity().getType().name();
        String player = event.getPlayer() == null ? "-" : event.getPlayer().getName();
        Block source = event.getIgnitingBlock();
        record(
                zone,
                cause,
                "ignite " + cause + " entity=" + entity + " kind=" + kind(event),
                event.isCancelled(),
                "at="
                        + at(event.getBlock())
                        + " from="
                        + at(source)
                        + " fromType="
                        + (source == null ? "-" : source.getType().name())
                        + " entity="
                        + entity
                        + " player="
                        + player);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void on(BlockBurnEvent event) {
        Zone zone = zoneOf(event.getBlock());
        if (zone == null) {
            return;
        }
        Block source = event.getIgnitingBlock();
        record(
                zone,
                "BURN",
                "burn",
                event.isCancelled(),
                "at="
                        + at(event.getBlock())
                        + " type="
                        + event.getBlock().getType()
                        + " from="
                        + at(source)
                        + " fromType="
                        + (source == null ? "-" : source.getType().name()));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void on(BlockSpreadEvent event) {
        Zone zone = zoneOf(event.getBlock());
        // Paper also reports grass, vines and mushrooms here; only fire is compared.
        if (zone == null || event.getSource().getType() != Material.FIRE) {
            return;
        }
        String state =
                event.getNewState()
                        .getBlockData()
                        .getAsString()
                        .replaceAll("age=\\d+,?", "")
                        .replace("[]", "");
        record(
                zone,
                "SPREAD",
                "spread",
                event.isCancelled(),
                "at="
                        + at(event.getBlock())
                        + " from="
                        + at(event.getSource())
                        + " new="
                        + event.getNewState().getType()
                        + " data="
                        + state
                        + " afterIgnite="
                        + ignited.contains(at(event.getBlock())));
    }

    private void record(Zone zone, String cause, String what, boolean cancelled, String fields) {
        String head = zone.name + " " + what;
        String tail = " cancelled=" + cancelled;
        seen.add(new Seen(zone.name, cause, head + tail, head + " " + fields + tail));
    }

    /**
     * {@code zone name x1 z1 x2 z2}, {@code cancelplayer name}, {@code cancelspread name}, {@code
     * replace name MATERIAL}, {@code clear}, and {@code dump label summary|detail causes zones...}
     * where causes is a comma list or {@code all}.
     */
    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        switch (args[0]) {
            case "zone" ->
                    zones.add(
                            new Zone(
                                    args[1],
                                    Integer.parseInt(args[2]),
                                    Integer.parseInt(args[3]),
                                    Integer.parseInt(args[4]),
                                    Integer.parseInt(args[5])));
            case "cancelplayer" -> cancelPlayerIgnites.add(args[1]);
            case "cancelspread" -> cancelSpreads.add(args[1]);
            case "replace" -> replacements.put(args[1], Material.valueOf(args[2]));
            case "clear" -> {
                seen.clear();
                ignited.clear();
            }
            case "dump" -> dump(args);
            default -> {
                return false;
            }
        }
        return true;
    }

    private void dump(String[] args) {
        boolean detail = args[2].equals("detail");
        List<String> causes = args[3].equals("all") ? null : Arrays.asList(args[3].split(","));
        List<String> wanted = Arrays.asList(args).subList(4, args.length);
        Set<String> lines = new TreeSet<>();
        for (Seen event : seen) {
            if (wanted.contains(event.zone) && (causes == null || causes.contains(event.cause))) {
                lines.add(detail ? event.detail : event.summary);
            }
        }
        getServer()
                .getConsoleSender()
                .sendMessage("fire: events " + args[1] + ": " + String.join(" ; ", lines) + " .");
    }
}
