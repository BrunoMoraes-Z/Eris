// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.blockdata;

import java.util.StringJoiner;
import java.util.TreeMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.Sign;
import org.bukkit.block.TileState;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.SignChangeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Writes block entity persistent data (ADR-019 Amendment A) on a sign, a chest and a hopper of
 * chunk 50 50 and prints it. It also walks the players of the sign scenarios through their clicks:
 * a player named {@code Editor} edits the sign, {@code Signer} creates an EssentialsX trade sign
 * or, if it exists, clicks it, and {@code Stranger} only clicks it.
 */
@SuppressWarnings("deprecation")
public final class BlockDataPlugin extends JavaPlugin implements Listener {

    private static final int[] SIGN = {800, 100, 800};
    private static final int[] CHEST = {802, 100, 800};
    private static final int[] HOPPER = {804, 100, 800};
    private static final int[] TRADE = {800, 100, 804};

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        getLogger().info("blockdata: enabled");
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        switch (args[0]) {
            case "write" -> write(args[1]);
            case "read" -> read(args[1]);
            case "cycle" -> cycle();
            case "loaded" ->
                    getLogger()
                            .info(
                                    "blockdata: loaded "
                                            + args[1]
                                            + " = "
                                            + world().isChunkLoaded(SIGN[0] >> 4, SIGN[2] >> 4));
            default -> throw new IllegalArgumentException(args[0]);
        }
        return true;
    }

    @EventHandler
    public void onSignChange(SignChangeEvent event) {
        if (!event.getPlayer().getName().equals("Editor")) {
            return;
        }
        Block block = event.getBlock();
        TileState snapshot = (TileState) block.getState();
        put(snapshot.getPersistentDataContainer(), "event", "yes");
        boolean updated = snapshot.update();
        put(((TileState) block.getState(false)).getPersistentDataContainer(), "eventlive", "yes");
        getLogger()
                .info("blockdata: sign change updated=" + updated + " line0=" + event.getLine(0));
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        switch (player.getName()) {
            case "Editor" -> visit(player, SIGN, "Hello|World||");
            case "Signer" -> {
                Sign sign = (Sign) at(TRADE).getState();
                visit(player, TRADE, sign.getLine(0).isEmpty() ? "[Trade]|1 dirt|$5:5|" : null);
            }
            case "Stranger" -> visit(player, TRADE, null);
            default -> {}
        }
    }

    /** Puts the player in front of the sign, right clicks it and, with {@code lines}, edits it. */
    private void visit(Player player, int[] sign, String lines) {
        String position = sign[0] + " " + sign[1] + " " + sign[2];
        later(
                20,
                () ->
                        player.teleport(
                                new Location(
                                        world(),
                                        sign[0] + 0.5,
                                        sign[1],
                                        sign[2] + 2.5,
                                        180f,
                                        20f)));
        later(60, () -> player.sendMessage("wg: use " + position + " 3"));
        int done = 80;
        if (lines != null) {
            later(80, () -> player.sendMessage("wg: sign " + position + " " + lines));
            done = 100;
        }
        later(done + 20, () -> player.sendMessage("blockdata: visit done"));
    }

    private void later(long ticks, Runnable task) {
        getServer().getScheduler().runTaskLater(this, task, ticks);
    }

    private void write(String tag) {
        for (int[] position : new int[][] {SIGN, CHEST, HOPPER}) {
            Block block = at(position);
            TileState snapshot = (TileState) block.getState();
            put(snapshot.getPersistentDataContainer(), "snap_" + tag, "yes");
            boolean updated = snapshot.update();
            put(
                    ((TileState) block.getState(false)).getPersistentDataContainer(),
                    "live_" + tag,
                    "yes");
            getLogger()
                    .info(
                            "blockdata: wrote "
                                    + tag
                                    + " "
                                    + block.getType()
                                    + " updated="
                                    + updated);
        }
    }

    private void read(String label) {
        for (int[] position : new int[][] {SIGN, CHEST, HOPPER}) {
            read(label, at(position));
        }
    }

    private void read(String label, Block block) {
        BlockState state = block.getState();
        String text = "blockdata: " + label + " " + block.getType();
        if (state instanceof TileState tile) {
            text +=
                    " snapshot="
                            + print(tile.getPersistentDataContainer())
                            + " live="
                            + print(
                                    ((TileState) block.getState(false))
                                            .getPersistentDataContainer());
        }
        if (state instanceof Sign sign) {
            text += " line0=" + sign.getLine(0);
        }
        getLogger().info(text);
    }

    private void cycle() {
        // A state kept while the block is broken still reads its data, and update(true) restores.
        Block chest = at(CHEST);
        TileState kept = (TileState) chest.getState();
        chest.setType(Material.AIR);
        getLogger().info("blockdata: broken kept=" + print(kept.getPersistentDataContainer()));
        getLogger().info("blockdata: restore chest updated=" + kept.update(true));
        read("restored", chest);

        // A new block of the same type starts empty; an old state writes its data back onto it.
        Block hopper = at(HOPPER);
        BlockState old = hopper.getState();
        hopper.setType(Material.AIR);
        hopper.setType(Material.HOPPER);
        read("replaced", hopper);
        getLogger().info("blockdata: restore hopper updated=" + old.update());
        read("restored", hopper);

        // Onto another type an unforced update writes nothing.
        BlockState stale = hopper.getState();
        hopper.setType(Material.CHEST);
        getLogger().info("blockdata: onto a chest updated=" + stale.update());
        read("other", hopper);
        hopper.setType(Material.HOPPER);
        getLogger().info("blockdata: back to hopper updated=" + stale.update());
        read("back", hopper);

        // A copy has a container of its own.
        BlockState original = hopper.getState();
        BlockState copy = original.copy();
        put(((TileState) copy).getPersistentDataContainer(), "copy", "yes");
        getLogger()
                .info(
                        "blockdata: copy original="
                                + print(((TileState) original).getPersistentDataContainer())
                                + " copy="
                                + print(((TileState) copy).getPersistentDataContainer()));
    }

    private World world() {
        return getServer().getWorlds().get(0);
    }

    private Block at(int[] position) {
        return world().getBlockAt(position[0], position[1], position[2]);
    }

    private void put(PersistentDataContainer data, String key, String value) {
        data.set(new NamespacedKey(this, key), PersistentDataType.STRING, value);
    }

    private static String print(PersistentDataContainer data) {
        TreeMap<String, String> entries = new TreeMap<>();
        for (NamespacedKey key : data.getKeys()) {
            entries.put(key.toString(), data.get(key, PersistentDataType.STRING));
        }
        StringJoiner text = new StringJoiner(", ", "{", "}");
        entries.forEach((key, value) -> text.add(key + "=" + value));
        return text.toString();
    }
}
