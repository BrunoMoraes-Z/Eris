// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.leveldrive;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.List;
import java.util.TreeSet;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.DyeColor;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.banner.Pattern;
import org.bukkit.block.banner.PatternType;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.CauldronLevelChangeEvent;
import org.bukkit.event.block.FluidLevelChangeEvent;
import org.bukkit.event.block.MoistureChangeEvent;
import org.bukkit.event.block.SculkBloomEvent;
import org.bukkit.event.block.SpongeAbsorbEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BannerMeta;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture (ADR-071 track B4): when {@code ErisBot} joins, the game changes cauldrons (clicks of the
 * client, a burning mob), farmland, fluids, a sponge and sculk, and the plugin records the events
 * and what is left. It calls no event.
 */
public final class LevelDrivePlugin extends JavaPlugin implements Listener {

    private static final String BOT = "ErisBot";
    private static final int Y = 208;
    private static final int CX = 320;
    private static final int CZ = 214;

    private final Deque<Consumer<Runnable>> steps = new ArrayDeque<>();

    /** Distinct texts: how often a random or fluid tick repeats itself is a matter of chance. */
    private final Collection<String> seen = new TreeSet<>();

    private final List<String> cauldron = new ArrayList<>();
    private org.bukkit.entity.Player player;
    private World world;
    private Consumer<CauldronLevelChangeEvent> onCauldron = event -> {};
    private Consumer<MoistureChangeEvent> onMoisture = event -> {};
    private Consumer<FluidLevelChangeEvent> onFluid = event -> {};
    private Consumer<SpongeAbsorbEvent> onSponge = event -> {};
    private Consumer<SculkBloomEvent> onSculk = event -> {};

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        say("enabled");
    }

    private void say(String text) {
        getServer().getConsoleSender().sendMessage("level: " + text);
    }

    private static String at(Block block) {
        return block.getX() + "," + block.getY() + "," + block.getZ();
    }

    private static String data(BlockState state) {
        return state.getBlockData().getAsString().replace("minecraft:", "");
    }

    @EventHandler
    public void on(CauldronLevelChangeEvent event) {
        cauldron.add(
                "cauldron "
                        + event.getBlock().getType()
                        + " to="
                        + data(event.getNewState())
                        + " reason="
                        + event.getReason()
                        + " entity="
                        + (event.getEntity() == null ? "null" : event.getEntity().getType()));
        onCauldron.accept(event);
    }

    @EventHandler
    public void on(MoistureChangeEvent event) {
        seen.add("moisture " + at(event.getBlock()) + " " + data(event.getNewState()));
        onMoisture.accept(event);
    }

    @EventHandler
    public void on(FluidLevelChangeEvent event) {
        // Water of the world's own falls elsewhere while the channel runs.
        if (event.getBlock().getY() == Y + 1) {
            seen.add(
                    "fluid "
                            + at(event.getBlock())
                            + " "
                            + event.getNewData().getAsString().replace("minecraft:", ""));
        }
        onFluid.accept(event);
    }

    @EventHandler
    public void on(SpongeAbsorbEvent event) {
        List<String> blocks = new ArrayList<>();
        for (BlockState state : event.getBlocks()) {
            blocks.add(at(state.getBlock()) + "=" + data(state));
        }
        // The first only: Paper asks again from inside its own writes, Eris once per absorb.
        if (seen.stream().noneMatch(row -> row.startsWith("sponge "))) {
            seen.add("sponge " + at(event.getBlock()) + " " + blocks);
        }
        onSponge.accept(event);
    }

    @EventHandler
    public void on(SculkBloomEvent event) {
        seen.add("sculk " + at(event.getBlock()) + " charge=" + event.getCharge());
        onSculk.accept(event);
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
        then(40, () -> player.sendMessage("wg: walk 321.5 216.5 leveldone"));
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
        cauldrons();
        burning();
        moisture();
        fluids();
        sponges();
        sculk();
        then(1, () -> player.sendMessage("wg: scenario done"));
        later(40, this::run);
    }

    private Block cauldronBlock() {
        return world.getBlockAt(CX, Y + 1, CZ);
    }

    private String inventory() {
        List<String> found = new ArrayList<>();
        for (ItemStack item : player.getInventory().getContents()) {
            if (item != null && !item.getType().isAir()) {
                found.add(item.getType() + "x" + item.getAmount());
            }
        }
        found.sort(null);
        return found.toString();
    }

    private void click(String label, String block, java.util.function.Supplier<ItemStack> held) {
        console("setblock " + CX + " " + (Y + 1) + " " + CZ + " " + block);
        then(
                5,
                () -> {
                    cauldron.clear();
                    player.getInventory().clear();
                    player.getInventory().setHeldItemSlot(0);
                    player.getInventory().setItemInMainHand(held.get());
                });
        then(10, () -> player.sendMessage("wg: use " + CX + " " + (Y + 1) + " " + CZ + " 1"));
        then(30, () -> {});
        then(
                1,
                () ->
                        say(
                                label
                                        + ": "
                                        + data(cauldronBlock().getState())
                                        + " inventory="
                                        + inventory()
                                        + " events="
                                        + cauldron));
    }

    private static ItemStack banner() {
        ItemStack banner = new ItemStack(Material.WHITE_BANNER, 2);
        BannerMeta meta = (BannerMeta) banner.getItemMeta();
        meta.addPattern(new Pattern(DyeColor.RED, PatternType.CROSS));
        banner.setItemMeta(meta);
        return banner;
    }

    private void cauldrons() {
        String full = "water_cauldron[level=3]";
        click("bucket fill", full, () -> new ItemStack(Material.BUCKET, 3));
        click("bucket empty", "cauldron", () -> new ItemStack(Material.LAVA_BUCKET));
        click("bottle fill", full, () -> new ItemStack(Material.GLASS_BOTTLE, 3));
        click("banner wash", full, LevelDrivePlugin::banner);
        click("shulker wash", full, () -> new ItemStack(Material.RED_SHULKER_BOX));
        then(1, () -> onCauldron = event -> event.setCancelled(true));
        click("fill refused", full, () -> new ItemStack(Material.BUCKET, 3));
        click("empty refused", "cauldron", () -> new ItemStack(Material.WATER_BUCKET));
        click("bottle refused", full, () -> new ItemStack(Material.GLASS_BOTTLE, 3));
        click("banner refused", full, LevelDrivePlugin::banner);
        then(
                1,
                () ->
                        onCauldron =
                                event -> {
                                    BlockState state = event.getNewState();
                                    state.setType(Material.POWDER_SNOW_CAULDRON);
                                });
        click("edited", full, () -> new ItemStack(Material.GLASS_BOTTLE));
        then(1, () -> onCauldron = event -> {});
    }

    private void burning() {
        for (boolean refuse : new boolean[] {false, true}) {
            console("setblock " + CX + " " + (Y + 1) + " " + CZ + " water_cauldron[level=3]");
            then(
                    5,
                    () -> {
                        cauldron.clear();
                        onCauldron = event -> event.setCancelled(refuse);
                    });
            console(
                    "summon pig "
                            + (CX + 0.5)
                            + " "
                            + (Y + 1.3)
                            + " "
                            + (CZ + 0.5)
                            + " {Fire:200s,Tags:[\"level\"]}");
            then(10, () -> {});
            then(
                    1,
                    () ->
                            say(
                                    "burning "
                                            + (refuse ? "refused" : "allowed")
                                            + ": "
                                            + data(cauldronBlock().getState())
                                            + " first="
                                            + (cauldron.isEmpty() ? "none" : cauldron.get(0))));
            console("kill @e[tag=level]");
        }
        then(1, () -> onCauldron = event -> {});
    }

    private void events(String label, java.util.function.Supplier<String> state) {
        then(
                1,
                () -> {
                    say(label + ": " + state.get() + " events=" + seen);
                    seen.clear();
                });
    }

    private String block(int x, int z) {
        return data(world.getBlockAt(x, Y + 1, z).getState());
    }

    private void moisture() {
        for (String act : new String[] {"allowed", "refused"}) {
            console("setblock 310 " + (Y + 1) + " 208 farmland[moisture=3]");
            console("setblock 312 " + (Y + 1) + " 208 farmland[moisture=0]");
            console("setblock 313 " + (Y + 1) + " 208 water");
            then(
                    5,
                    () -> {
                        seen.clear();
                        onMoisture = event -> event.setCancelled(act.equals("refused"));
                    });
            console("gamerule randomTickSpeed 2000");
            then(20, () -> {});
            console("gamerule randomTickSpeed 0");
            events("moisture " + act, () -> block(312, 208));
        }
        then(1, () -> onMoisture = event -> {});
        console("setblock 313 " + (Y + 1) + " 208 air");
    }

    /** A walled channel: a source, then the source taken away. */
    private void fluids() {
        console("fill 309 " + (Y + 1) + " 223 317 " + (Y + 1) + " 225 stone");
        for (String act : new String[] {"allowed", "refused"}) {
            console("fill 310 " + (Y + 1) + " 224 316 " + (Y + 1) + " 224 air");
            then(40, () -> {});
            console("setblock 310 " + (Y + 1) + " 224 water");
            then(80, () -> {});
            then(
                    1,
                    () -> {
                        seen.clear();
                        onFluid = event -> event.setCancelled(act.equals("refused"));
                    });
            console("setblock 310 " + (Y + 1) + " 224 stone");
            then(100, () -> {});
            events(
                    "fluid " + act,
                    () -> {
                        List<String> found = new ArrayList<>();
                        for (int x = 311; x <= 316; x++) {
                            found.add(block(x, 224));
                        }
                        return found.toString();
                    });
        }
        then(1, () -> onFluid = event -> {});
    }

    private void sponges() {
        for (String act : new String[] {"allowed", "refused", "partly"}) {
            int z = 229;
            console("fill 319 " + (Y + 1) + " 228 325 " + (Y + 1) + " 230 stone");
            console("fill 320 " + (Y + 1) + " " + z + " 324 " + (Y + 1) + " " + z + " air");
            console("setblock 320 " + (Y + 1) + " " + z + " kelp");
            console("setblock 321 " + (Y + 1) + " " + z + " water");
            console(
                    "setblock 323 "
                            + (Y + 1)
                            + " "
                            + z
                            + " oak_slab[type=bottom,waterlogged=true]");
            console("setblock 324 " + (Y + 1) + " " + z + " water");
            then(
                    5,
                    () -> {
                        seen.clear();
                        onSponge =
                                event -> {
                                    if (act.equals("refused")) {
                                        event.setCancelled(true);
                                    } else if (act.equals("partly")) {
                                        event.getBlocks().removeIf(state -> state.getX() == 321);
                                    }
                                };
                    });
            console("setblock 322 " + (Y + 1) + " " + z + " sponge");
            then(10, () -> {});
            events(
                    "sponge " + act,
                    () -> {
                        List<String> found = new ArrayList<>();
                        for (int x = 320; x <= 324; x++) {
                            found.add(block(x, z));
                        }
                        return found.toString();
                    });
        }
        then(1, () -> onSponge = event -> {});
    }

    private void sculk() {
        console("setblock 328 " + (Y + 1) + " 210 sculk_catalyst");
        for (String act : new String[] {"allowed", "refused"}) {
            then(
                    5,
                    () -> {
                        seen.clear();
                        onSculk = event -> event.setCancelled(act.equals("refused"));
                    });
            console("summon zombie 330.5 " + (Y + 1) + " 210.5 {NoAI:1b,Tags:[\"sculk\"]}");
            then(10, () -> {});
            console("damage @e[tag=sculk,limit=1] 100 minecraft:player_attack by " + BOT);
            then(10, () -> {});
            events("sculk " + act, () -> "done");
        }
        then(1, () -> onSculk = event -> {});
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

    private void console(String command) {
        then(5, () -> player.sendMessage("wg: console " + command));
    }
}
