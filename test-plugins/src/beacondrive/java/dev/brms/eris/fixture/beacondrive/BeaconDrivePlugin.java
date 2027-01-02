// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.beacondrive;

import com.destroystokyo.paper.event.block.BeaconEffectEvent;
import io.papermc.paper.event.block.BeaconActivatedEvent;
import io.papermc.paper.event.block.BeaconDeactivatedEvent;
import io.papermc.paper.event.block.BlockLockCheckEvent;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.Set;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TranslatableComponent;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

/**
 * Fixture (ADR-071 track E6): a beacon that switches on and off while its effects are watched,
 * refused and changed, and a locked chest and beacon the joined client right clicks on cues. Each
 * case prints what the events said, once each and in the order first seen, and what came of it.
 */
public final class BeaconDrivePlugin extends JavaPlugin implements Listener {

    private final Set<String> seen = new LinkedHashSet<>();
    private final Deque<Runnable> cases = new ArrayDeque<>();
    private String mode = "watch";
    private boolean armed;
    private Player player;
    private Block beacon;
    private Block chest;
    private Block lockedBeacon;
    private Block opening;

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        say("enabled");
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        armed = true;
        say("armed");
        return true;
    }

    private void say(String text) {
        Bukkit.getConsoleSender().sendMessage("beacon: " + text);
    }

    private void later(int ticks, Runnable task) {
        getServer().getScheduler().runTaskLater(this, task, ticks);
    }

    private static void data(Block block, String nbt) {
        Bukkit.dispatchCommand(
                Bukkit.getConsoleSender(),
                "minecraft:data merge block "
                        + block.getX()
                        + " "
                        + block.getY()
                        + " "
                        + block.getZ()
                        + " "
                        + nbt);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        if (!armed) {
            return;
        }
        armed = false;
        player = event.getPlayer();
        later(40, this::build);
    }

    private void build() {
        player.setGameMode(GameMode.SURVIVAL);
        player.getInventory().clear();
        Block base = player.getLocation().getBlock();
        chest = base.getRelative(2, 0, 0);
        lockedBeacon = base.getRelative(0, 0, 2);
        chest.setType(Material.CHEST);
        lockedBeacon.setType(Material.BEACON);
        data(chest, "{Lock:\"secret\"}");
        data(lockedBeacon, "{Lock:\"secret\"}");
        beacon = base.getRelative(12, 4, 12);
        for (int layer = 1; layer <= 4; layer++) {
            for (int x = -layer; x <= layer; x++) {
                for (int z = -layer; z <= layer; z++) {
                    beacon.getRelative(x, -layer, z).setType(Material.IRON_BLOCK);
                }
            }
        }
        beacon.setType(Material.BEACON);
        data(
                beacon,
                "{primary_effect:\"minecraft:speed\",secondary_effect:\"minecraft:regeneration\"}");
        cases.add(() -> effects("watch"));
        cases.add(() -> effects("cancel"));
        cases.add(() -> effects("change"));
        cases.add(this::off);
        cases.add(this::removed);
        for (String name :
                new String[] {
                    "watch", "allow", "deny", "custom", "wrong", "hand", "silent", "spectator"
                }) {
            cases.add(() -> lock(name, chest));
        }
        cases.add(() -> lock("watch", lockedBeacon));
        cases.add(() -> lock("allow", lockedBeacon));
        next();
    }

    private void next() {
        Runnable next = cases.poll();
        if (next == null) {
            player.sendMessage("wg: e6 done");
            return;
        }
        later(5, next);
    }

    private void report(String name) {
        for (String line : seen) {
            say("e6 " + name + " event " + line);
        }
        say("e6 " + name + " events " + seen.size());
    }

    // Each case spans two of the beacon's periods of 80 ticks.
    private void effects(String name) {
        mode = name;
        for (PotionEffect effect : player.getActivePotionEffects()) {
            player.removePotionEffect(effect.getType());
        }
        if (!name.equals("watch")) {
            seen.clear();
        }
        later(
                170,
                () -> {
                    report(name);
                    for (PotionEffectType type :
                            new PotionEffectType[] {
                                PotionEffectType.SPEED, PotionEffectType.REGENERATION
                            }) {
                        PotionEffect has = player.getPotionEffect(type);
                        say(
                                "e6 "
                                        + name
                                        + " after "
                                        + type.getKey().getKey()
                                        + " "
                                        + (has == null ? "none" : has.getAmplifier()));
                    }
                    next();
                });
    }

    private void off() {
        mode = "watch";
        seen.clear();
        beacon.getRelative(0, -1, 0).setType(Material.STONE);
        later(
                170,
                () -> {
                    report("off");
                    next();
                });
    }

    private void removed() {
        seen.clear();
        beacon.setType(Material.AIR);
        later(
                5,
                () -> {
                    report("removed");
                    next();
                });
    }

    private static ItemStack named(String name) {
        ItemStack stack = new ItemStack(Material.TRIPWIRE_HOOK);
        ItemMeta meta = stack.getItemMeta();
        meta.displayName(Component.text(name));
        stack.setItemMeta(meta);
        return stack;
    }

    private void lock(String name, Block block) {
        String label = block.equals(chest) ? name : "beacon-" + name;
        mode = name;
        opening = block;
        seen.clear();
        player.closeInventory();
        player.getInventory().clear();
        player.setGameMode(name.equals("spectator") ? GameMode.SPECTATOR : GameMode.SURVIVAL);
        if (name.equals("hand")) {
            player.getInventory().setItemInMainHand(named("secret"));
        }
        later(
                5,
                () -> {
                    player.sendMessage(
                            "wg: use "
                                    + block.getX()
                                    + " "
                                    + block.getY()
                                    + " "
                                    + block.getZ()
                                    + " 1");
                    later(
                            30,
                            () -> {
                                report("lock-" + label);
                                ItemStack hand = player.getInventory().getItemInMainHand();
                                say(
                                        "e6 lock-"
                                                + label
                                                + " after open="
                                                + window(
                                                        player.getOpenInventory()
                                                                .getTopInventory()
                                                                .getType())
                                                + " hand="
                                                + hand.getType()
                                                + "x"
                                                + hand.getAmount());
                                player.closeInventory();
                                next();
                            });
                });
    }

    @EventHandler
    public void onActivated(BeaconActivatedEvent event) {
        if (event.getBlock().equals(beacon)) {
            seen.add("activated " + event.getBlock().getType());
        }
    }

    @EventHandler
    public void onDeactivated(BeaconDeactivatedEvent event) {
        if (event.getBlock().equals(beacon)) {
            seen.add("deactivated " + event.getBlock().getType());
        }
    }

    @EventHandler
    public void onEffect(BeaconEffectEvent event) {
        if (!event.getBlock().equals(beacon)) {
            return;
        }
        PotionEffect effect = event.getEffect();
        seen.add(
                "effect "
                        + effect.getType().getKey().getKey()
                        + " "
                        + effect.getAmplifier()
                        + " "
                        + effect.getDuration()
                        + " primary="
                        + event.isPrimary());
        if (mode.equals("cancel") && event.isPrimary()) {
            event.setCancelled(true);
        } else if (mode.equals("change") && !event.isPrimary()) {
            event.setEffect(new PotionEffect(effect.getType(), effect.getDuration(), 2));
        }
    }

    @EventHandler
    public void onLock(BlockLockCheckEvent event) {
        seen.add(
                "check "
                        + event.getBlock().getType()
                        + " "
                        + event.getResult()
                        + " custom="
                        + event.isUsingCustomKeyItemStack()
                        + " key="
                        + event.getKeyItem().getType()
                        + " message="
                        + (event.getLockedMessage() instanceof TranslatableComponent text
                                ? text.key() + " " + text.arguments().size()
                                : String.valueOf(event.getLockedMessage()))
                        + " sound="
                        + event.getLockedSound().name().asString());
        switch (mode) {
            case "allow" -> event.setResult(Event.Result.ALLOW);
            case "deny" -> event.setResult(Event.Result.DENY);
            case "custom" -> event.setKeyItem(named("secret"));
            case "wrong" -> event.setKeyItem(named("wrong"));
            case "silent" -> {
                event.setLockedMessage(null);
                event.setLockedSound(null);
            }
            default -> {}
        }
    }

    @EventHandler
    public void onOpen(InventoryOpenEvent event) {
        seen.add("open " + window(event.getInventory().getType()));
    }

    // The type of a beacon's window is a known gap of the runtime: only that it opened is compared.
    private String window(InventoryType type) {
        return opening != null && opening.equals(lockedBeacon) && type != InventoryType.CRAFTING
                ? "WINDOW"
                : type.name();
    }
}
