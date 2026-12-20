// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.wedrive;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.GZIPInputStream;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture (M4): when {@code ErisBot} joins it runs WorldEdit's editing commands as that player (an
 * operator) over a region of empty air high above the terrain, and after each reports what
 * WorldEdit told the player and what the world holds in the two regions, as a console line {@code
 * we: ...}. The bot is wrapped in a proxy that records every message plugins send it. The schematic
 * step parses the written file itself (a gzip NBT file), so the comparison is of the palette and
 * the counts, never of raw bytes. Nothing printed depends on a UUID or a time.
 */
@SuppressWarnings("deprecation")
public final class WeDrivePlugin extends JavaPlugin implements Listener {

    private static final String BOT = "ErisBot";
    private static final long GAP = 10L;
    private static final int Y = 210;

    private Player bot;
    private Player actor;
    private long clock;
    private final List<String> heard = new ArrayList<>();
    private int notices;

    /** WorldEdit sends through {@code Player#spigot} when the Spigot chat API is there. */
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

    private boolean isAdapterMode() {
        Path mode = getDataFolder().toPath().resolve("mode");
        try {
            return Files.isRegularFile(mode) && Files.readString(mode).trim().equals("adapter");
        } catch (IOException e) {
            return false;
        }
    }

    private void say(String text) {
        getServer().getConsoleSender().sendMessage("we: " + text);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        if (!event.getPlayer().getName().equals(BOT)) {
            return;
        }
        bot = event.getPlayer();
        actor =
                (Player)
                        java.lang.reflect.Proxy.newProxyInstance(
                                getClass().getClassLoader(),
                                new Class<?>[] {Player.class},
                                (proxy, method, args) -> {
                                    if (method.getName().equals("sendMessage")
                                            && args != null
                                            && args.length > 0) {
                                        heard.add(text(args));
                                        return null;
                                    }
                                    if (method.getName().equals("spigot")) {
                                        return recorder;
                                    }
                                    try {
                                        return method.invoke(bot, args);
                                    } catch (java.lang.reflect.InvocationTargetException e) {
                                        throw e.getCause();
                                    }
                                });
        bot.sendMessage("we: welcome");
        clock = 20L;
        World world = bot.getWorld();
        // The two regions and the standing places are air at this height; the standing places get
        // a platform so the player's block position is the same on both servers.
        at(() -> {
            bot.setOp(true);
            say("ready op=" + bot.isOp() + " world=" + world.getName());
        });
        at(() -> stand(120, 120));
        boolean adapterMode = isAdapterMode();
        command("pos1", "/pos1 100,210,100");
        command("pos2", "/pos2 104,212,104");
        command("size", "/size");
        command("set stone", "/set stone");
        command("count stone", "/count stone");
        command("undo", "/undo");
        command("redo", "/redo");
        command("copy", "/copy");
        at(() -> stand(140, 140));
        command("paste", "/paste");
        if (adapterMode) {
            // What needs WorldEdit's version adapter: block properties and the schematic format.
            command("set stairs properties", "/set oak_stairs[facing=east,half=top]");
            command("schem save", "/schem save wedrive");
            at(() -> reportSchematic("wedrive"));
        } else {
            command("replace", "/replace stone dirt");
            command("set stairs", "/set oak_stairs");
            command("distr", "/distr");
            command("undo replace", "/undo");
        }
        at(() -> say("notices=" + notices));
        at(() -> bot.sendMessage("we: scenario done"));
        say("scheduled until tick " + clock);
    }

    /** Puts the bot on a one-block platform at the given column, in the middle of the block. */
    private void stand(int x, int z) {
        World world = bot.getWorld();
        world.getBlockAt(x, Y - 1, z).setType(Material.STONE);
        bot.teleport(new Location(world, x + 0.5, Y, z + 0.5));
        say(
                "stand at="
                        + bot.getLocation().getBlockX()
                        + ","
                        + bot.getLocation().getBlockY()
                        + ","
                        + bot.getLocation().getBlockZ());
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
                                                                    + heardNow()
                                                                    + " "
                                                                    + regions()),
                                            GAP / 2);
                        },
                        start);
        clock += GAP + GAP / 2;
    }

    private List<String> heardNow() {
        List<String> out = new ArrayList<>();
        for (String line : heard) {
            String plain = line.replaceAll("\u00a7.", "");
            // WorldEdit tells an operator once that it runs without its version adapter. That
            // message is the documented difference of the adapter-less path: it is counted and
            // reported on its own line (notices=) so the other lines compare like for like.
            if (plain.startsWith("This WorldEdit version does not fully support your version")) {
                notices++;
                continue;
            }
            out.add(plain);
        }
        return out;
    }

    private static String text(Object[] args) {
        Object last = args[args.length - 1];
        if (last instanceof Component component) {
            return LegacyComponentSerializer.legacySection().serialize(component);
        }
        for (Object arg : args) {
            if (arg instanceof Component component) {
                return LegacyComponentSerializer.legacySection().serialize(component);
            }
        }
        if (last instanceof String[] many) {
            return String.join("|", many);
        }
        return String.valueOf(last);
    }

    /**
     * What the two regions hold: the source region A (x 100..104) and the paste target B (x
     * 120..124).
     */
    private String regions() {
        return "A="
                + count(100, 104, Y, Y + 2, 100, 104)
                + " B="
                + count(120, 124, Y, Y + 2, 120, 124);
    }

    private String count(int x1, int x2, int y1, int y2, int z1, int z2) {
        World world = bot.getWorld();
        Map<String, Integer> counts = new TreeMap<>();
        for (int x = x1; x <= x2; x++) {
            for (int y = y1; y <= y2; y++) {
                for (int z = z1; z <= z2; z++) {
                    counts.merge(
                            world.getBlockAt(x, y, z).getBlockData().getAsString(),
                            1,
                            Integer::sum);
                }
            }
        }
        return counts.toString();
    }

    // ---- schematic --------------------------------------------------------------------------

    private void reportSchematic(String name) {
        Path dir = getServer().getPluginsFolder().toPath().resolve("WorldEdit/schematics");
        Path file = dir.resolve(name + ".schem");
        if (!Files.isRegularFile(file)) {
            say("schematic file=absent");
            return;
        }
        try (InputStream in = new GZIPInputStream(Files.newInputStream(file));
                DataInputStream data = new DataInputStream(in)) {
            data.readByte();
            data.readUTF();
            Object root = readPayload(data, (byte) 10);
            @SuppressWarnings("unchecked")
            Map<String, Object> top = (Map<String, Object>) root;
            @SuppressWarnings("unchecked")
            Map<String, Object> schematic =
                    top.containsKey("Schematic") ? (Map<String, Object>) top.get("Schematic") : top;
            say("schematic " + describe(schematic));
        } catch (IOException | RuntimeException e) {
            say("schematic unreadable " + e);
        }
    }

    @SuppressWarnings("unchecked")
    private static String describe(Map<String, Object> schematic) {
        Map<String, Object> blocks = (Map<String, Object>) schematic.get("Blocks");
        Map<String, Object> palette =
                blocks != null
                        ? (Map<String, Object>) blocks.get("Palette")
                        : (Map<String, Object>) schematic.get("Palette");
        byte[] raw =
                blocks != null ? (byte[]) blocks.get("Data") : (byte[]) schematic.get("BlockData");
        Map<Integer, String> byId = new TreeMap<>();
        for (Map.Entry<String, Object> entry : palette.entrySet()) {
            byId.put(((Number) entry.getValue()).intValue(), entry.getKey());
        }
        Map<String, Integer> counts = new TreeMap<>();
        int index = 0;
        while (index < raw.length) {
            int value = 0;
            int shift = 0;
            int b;
            do {
                b = raw[index++] & 0xff;
                value |= (b & 0x7f) << shift;
                shift += 7;
            } while ((b & 0x80) != 0);
            counts.merge(byId.get(value), 1, Integer::sum);
        }
        int[] offset = (int[]) schematic.get("Offset");
        return "version="
                + schematic.get("Version")
                + " dimensions="
                + schematic.get("Width")
                + "x"
                + schematic.get("Height")
                + "x"
                + schematic.get("Length")
                + " offset="
                + (offset == null ? "none" : java.util.Arrays.toString(offset))
                + " palette="
                + counts;
    }

    /** A just-enough NBT reader: compounds, lists, strings, numbers, byte and int arrays. */
    private static Object readPayload(DataInputStream in, byte type) throws IOException {
        switch (type) {
            case 1:
                return in.readByte();
            case 2:
                return in.readShort();
            case 3:
                return in.readInt();
            case 4:
                return in.readLong();
            case 5:
                return in.readFloat();
            case 6:
                return in.readDouble();
            case 7:
                {
                    byte[] bytes = new byte[in.readInt()];
                    in.readFully(bytes);
                    return bytes;
                }
            case 8:
                return in.readUTF();
            case 9:
                {
                    byte inner = in.readByte();
                    int size = in.readInt();
                    List<Object> list = new ArrayList<>();
                    for (int i = 0; i < size; i++) {
                        list.add(readPayload(in, inner));
                    }
                    return list;
                }
            case 10:
                {
                    Map<String, Object> map = new TreeMap<>();
                    while (true) {
                        byte child = in.readByte();
                        if (child == 0) {
                            return map;
                        }
                        String key = in.readUTF();
                        map.put(key, readPayload(in, child));
                    }
                }
            case 11:
                {
                    int[] ints = new int[in.readInt()];
                    for (int i = 0; i < ints.length; i++) {
                        ints[i] = in.readInt();
                    }
                    return ints;
                }
            case 12:
                {
                    long[] longs = new long[in.readInt()];
                    for (int i = 0; i < longs.length; i++) {
                        longs[i] = in.readLong();
                    }
                    return longs;
                }
            default:
                throw new IOException("NBT tag " + type);
        }
    }
}
