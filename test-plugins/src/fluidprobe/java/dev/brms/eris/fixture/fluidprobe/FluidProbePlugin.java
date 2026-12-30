// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.fluidprobe;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockFormEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.CauldronLevelChangeEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * A plain listener for the fluid, bucket and block place events (ADR-039). What happens inside a
 * declared zone is recorded once per distinct text, so how often a fluid tried something does not
 * matter. Flow is recorded as a summary (cancelled or not) and as a detail (source, face and what
 * the target was); the other events carry every field.
 *
 * <p>A zone can also act, the way a protection plugin does.
 */
public final class FluidProbePlugin extends JavaPlugin implements Listener {

    private record Zone(String name, int x1, int z1, int x2, int z2) {
        boolean holds(Block block) {
            return block.getX() >= x1
                    && block.getX() <= x2
                    && block.getZ() >= z1
                    && block.getZ() <= z2;
        }
    }

    private record Seen(String zone, String kind, String text) {}

    private final List<Zone> zones = new ArrayList<>();
    private final Set<Seen> seen = new java.util.LinkedHashSet<>();
    private final Set<String> cancelFlows = new TreeSet<>();
    private final Set<String> cancelDownFlows = new TreeSet<>();
    private final Set<String> cancelForms = new TreeSet<>();
    private final Set<String> cancelBuckets = new TreeSet<>();
    private final Set<String> cancelPlaces = new TreeSet<>();
    private final java.util.Map<String, Material> replacements = new java.util.HashMap<>();

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getConsoleSender().sendMessage("fluid: probe enabled");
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
        return block.getX() + "," + block.getY() + "," + block.getZ();
    }

    private static String item(ItemStack stack) {
        return stack == null || stack.getType().isAir()
                ? "-"
                : stack.getType() + "x" + stack.getAmount();
    }

    private static String data(org.bukkit.block.data.BlockData data) {
        return data.getAsString().replace("minecraft:", "");
    }

    // ---- what a protection plugin would decide ------------------------------------------------

    @EventHandler(priority = EventPriority.NORMAL)
    public void decide(BlockFromToEvent event) {
        Zone zone = zoneOf(event.getToBlock());
        if (zone == null) {
            return;
        }
        if (cancelFlows.contains(zone.name)
                || cancelDownFlows.contains(zone.name) && event.getFace() == BlockFace.DOWN) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.NORMAL)
    public void decide(BlockFormEvent event) {
        Zone zone = zoneOf(event.getBlock());
        if (zone == null) {
            return;
        }
        if (cancelForms.contains(zone.name)) {
            event.setCancelled(true);
        }
        Material replacement = replacements.get(zone.name);
        if (replacement != null) {
            event.getNewState().setType(replacement);
        }
    }

    @EventHandler(priority = EventPriority.NORMAL)
    public void decide(PlayerBucketEmptyEvent event) {
        cancelBucket(event);
    }

    @EventHandler(priority = EventPriority.NORMAL)
    public void decide(PlayerBucketFillEvent event) {
        cancelBucket(event);
    }

    private void cancelBucket(PlayerBucketEvent event) {
        Zone zone = zoneOf(event.getBlock());
        if (zone != null && cancelBuckets.contains(zone.name)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.NORMAL)
    public void decide(BlockPlaceEvent event) {
        Zone zone = zoneOf(event.getBlock());
        if (zone != null && cancelPlaces.contains(zone.name)) {
            event.setCancelled(true);
        }
    }

    // ---- cauldrons ----------------------------------------------------------------------------

    /** Whether a bucket event came since the last {@code clear}: the order of the two events. */
    private boolean bucketSeen;

    @EventHandler(priority = EventPriority.MONITOR)
    public void on(CauldronLevelChangeEvent event) {
        Zone zone = zoneOf(event.getBlock());
        if (zone == null) {
            return;
        }
        record(
                zone,
                "cauldron",
                zone.name
                        + " cauldron to="
                        + data(event.getNewState().getBlockData())
                        + " reason="
                        + event.getReason()
                        + " afterBucket="
                        + bucketSeen
                        + " cancelled="
                        + event.isCancelled());
    }

    // ---- what the events carried --------------------------------------------------------------

    @EventHandler(priority = EventPriority.MONITOR)
    public void on(BlockFromToEvent event) {
        Block to = event.getToBlock();
        Zone zone = zoneOf(to);
        if (zone == null) {
            return;
        }
        String cancelled = " cancelled=" + event.isCancelled();
        record(zone, "flow", zone.name + " flow" + cancelled);
        record(
                zone,
                "flowdetail",
                zone.name
                        + " flow "
                        + at(event.getBlock())
                        + " "
                        + event.getBlock().getType()
                        + " "
                        + event.getFace()
                        + " to="
                        + at(to)
                        + " "
                        + to.getType()
                        + cancelled);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void on(BlockFormEvent event) {
        Zone zone = zoneOf(event.getBlock());
        // Snow and ice form here too; only what fluids make is compared.
        if (zone == null) {
            return;
        }
        record(
                zone,
                "form",
                zone.name
                        + " form at="
                        + at(event.getBlock())
                        + " was="
                        + data(event.getBlock().getBlockData())
                        + " new="
                        + data(event.getNewState().getBlockData())
                        + " cancelled="
                        + event.isCancelled());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void on(PlayerBucketEmptyEvent event) {
        bucket("empty", event);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void on(PlayerBucketFillEvent event) {
        bucket("fill", event);
    }

    private void bucket(String kind, PlayerBucketEvent event) {
        bucketSeen = true;
        Zone zone = zoneOf(event.getBlock());
        if (zone == null) {
            return;
        }
        record(
                zone,
                "bucket",
                zone.name
                        + " "
                        + kind
                        + " block="
                        + at(event.getBlock())
                        + " clicked="
                        + at(event.getBlockClicked())
                        + " face="
                        + event.getBlockFace()
                        + " bucket="
                        + event.getBucket()
                        + " item="
                        + item(event.getItemStack())
                        + " hand="
                        + event.getHand()
                        + " main="
                        + item(event.getPlayer().getInventory().getItemInMainHand())
                        + " cancelled="
                        + event.isCancelled());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void on(BlockPlaceEvent event) {
        Zone zone = zoneOf(event.getBlock());
        if (zone == null) {
            return;
        }
        record(
                zone,
                "place",
                zone.name
                        + " place at="
                        + at(event.getBlock())
                        + " new="
                        + data(event.getBlockPlaced().getBlockData())
                        + " replaced="
                        + event.getBlockReplacedState().getType()
                        + " against="
                        + at(event.getBlockAgainst())
                        + " "
                        + event.getBlockAgainst().getType()
                        + " item="
                        + item(event.getItemInHand())
                        + " hand="
                        + event.getHand()
                        + " main="
                        + item(event.getPlayer().getInventory().getItemInMainHand())
                        + " off="
                        + item(event.getPlayer().getInventory().getItemInOffHand())
                        + " canBuild="
                        + event.canBuild()
                        + " cancelled="
                        + event.isCancelled());
    }

    private void record(Zone zone, String kind, String text) {
        seen.add(new Seen(zone.name, kind, text));
    }

    /**
     * {@code zone name x1 z1 x2 z2}, {@code cancel flow|down|form|bucket|place name}, {@code
     * replace name MATERIAL}, {@code clear}, and {@code dump label kinds zones...} where kinds is a
     * comma list of flow, flowdetail, form, bucket and place.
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
            case "cancel" -> cancels(args[1]).add(args[2]);
            case "replace" -> replacements.put(args[1], Material.valueOf(args[2]));
            case "clear" -> {
                seen.clear();
                bucketSeen = false;
            }
            case "dump" -> dump(args);
            default -> {
                return false;
            }
        }
        return true;
    }

    private Set<String> cancels(String what) {
        return switch (what) {
            case "flow" -> cancelFlows;
            case "down" -> cancelDownFlows;
            case "form" -> cancelForms;
            case "bucket" -> cancelBuckets;
            default -> cancelPlaces;
        };
    }

    private void dump(String[] args) {
        List<String> kinds = List.of(args[2].split(","));
        List<String> wanted = List.of(args).subList(3, args.length);
        Set<String> lines = new TreeSet<>();
        for (Seen event : seen) {
            if (wanted.contains(event.zone) && kinds.contains(event.kind)) {
                lines.add(event.text);
            }
        }
        getServer()
                .getConsoleSender()
                .sendMessage("fluid: events " + args[1] + ": " + String.join(" ; ", lines) + " .");
    }
}
