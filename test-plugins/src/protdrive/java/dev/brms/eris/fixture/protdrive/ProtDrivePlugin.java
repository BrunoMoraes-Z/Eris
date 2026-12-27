// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.protdrive;

import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.Chest;
import org.bukkit.block.Sign;
import org.bukkit.block.sign.Side;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Tameable;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.SignChangeEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.permissions.PermissionAttachment;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture (M4): when {@code ErisBot} joins it drives GriefPrevention (claim creation with the
 * golden shovel, an administrative claim the bot is not trusted in, then break, place, container
 * and damage by a non-owner, then a private claim and {@code /trust}) and ChestShop (an admin shop
 * sign created through a {@code SignChangeEvent}, bought from and sold to through interactions,
 * with the Vault economy) and reports each outcome as a console line {@code prot: ...}. The driver
 * calls the Bukkit events itself (the game-side firing is covered by the platform's GameTests);
 * everything the plugins do with those events, and with the API behind them, is what the
 * differential compares with Paper. Nothing printed depends on a UUID, a time or a hash code.
 */
@SuppressWarnings({"removal", "deprecation"})
public final class ProtDrivePlugin extends JavaPlugin implements Listener {

    private static final String BOT = "ErisBot";
    private static final String OWNER = "ErisOwner";
    private static final long GAP = 20L;
    private static final int BASE_X = 300;
    private static final int BASE_Z = 300;

    /**
     * The chunks of the four claims (chunk x, chunk z). Their bottom layers are turned into stone:
     * terrain generates gravel, which GriefPrevention counts as a player block, down to the bottom
     * of the world in some of them.
     */
    private static final int[][] CLAIM_CHUNKS = {{21, 18}, {21, 19}, {23, 20}, {24, 20}, {25, 20}};

    private static final int CLEARED_LAYERS = 8;

    /**
     * The planks, chest and barrel lie this far above the bottom of the world, inside the cleared
     * layers, so each one alone decides how far its claim is extended.
     */
    private static final int PLANKS_HEIGHT = 5;

    private static final int CHEST_HEIGHT = 2;
    private static final int BARREL_HEIGHT = 3;

    private Player bot;

    /** The bot as a proxy that records what plugins tell it, so a refusal can be compared. */
    private Player actor;

    private final List<String> heard = new ArrayList<>();
    private long clock;
    private int top;
    private final List<PermissionAttachment> attachments = new ArrayList<>();

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        say("enabled");
    }

    private void say(String text) {
        String extra = pending.isEmpty() ? "" : " heard=" + pending;
        pending = new ArrayList<>();
        if (!probed.isEmpty()) {
            extra += " saw=" + probed;
            probed = new ArrayList<>();
        }
        getServer().getConsoleSender().sendMessage("prot: " + text + extra);
    }

    /** What the probes of ChestShop's events saw since the last line. */
    private List<String> probed = new ArrayList<>();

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
                                        Object first = args[args.length - 1];
                                        heard.add(
                                                first instanceof Component component
                                                        ? LegacyComponentSerializer.legacySection()
                                                                .serialize(component)
                                                        : first instanceof String[] many
                                                                ? String.join("|", many)
                                                                : String.valueOf(first));
                                        return null;
                                    }
                                    try {
                                        return method.invoke(bot, args);
                                    } catch (java.lang.reflect.InvocationTargetException e) {
                                        throw e.getCause();
                                    }
                                });
        probeChestShop();
        bot.sendMessage("prot: welcome");
        clock = 20L;
        at(this::setUp);
        // --- GriefPrevention -------------------------------------------------------------
        at(() -> {
            grant("griefprevention.adminclaims", "griefprevention.claims");
            bot.performCommand("adminclaims");
            say("adminclaims mode ran");
        });
        at(() -> shovelClick(BASE_X, BASE_Z, "admin corner one"));
        at(() -> shovelClick(BASE_X + 8, BASE_Z + 8, "admin corner two"));
        at(() -> {
            revoke();
            bot.performCommand("basicclaims");
            say("admin claim at centre: " + claimAt(BASE_X + 4, BASE_Z + 4));
        });
        at(() -> {
            int x = BASE_X + 4;
            int z = BASE_Z + 4;
            Block inside = block(x, top, z);
            BlockBreakEvent breakEvent = new BlockBreakEvent(inside, actor);
            call(breakEvent);
            say("non-owner break inside cancelled=" + breakEvent.isCancelled());
            Block outside = block(BASE_X + 30, top, BASE_Z + 30);
            BlockBreakEvent breakOutside = new BlockBreakEvent(outside, actor);
            call(breakOutside);
            say("break outside cancelled=" + breakOutside.isCancelled());
            Block above = block(x, top + 1, z);
            BlockPlaceEvent place =
                    new BlockPlaceEvent(
                            above,
                            above.getState(),
                            inside,
                            new ItemStack(Material.DIRT),
                            actor,
                            true,
                            EquipmentSlot.HAND);
            call(place);
            say("non-owner place inside cancelled=" + place.isCancelled());
            // A wall torch has no item of its own name: GriefPrevention asks by its item type.
            above.setBlockData(Bukkit.createBlockData("minecraft:wall_torch"), false);
            BlockPlaceEvent torch =
                    new BlockPlaceEvent(
                            above,
                            above.getState(),
                            inside,
                            new ItemStack(Material.TORCH),
                            actor,
                            true,
                            EquipmentSlot.HAND);
            call(torch);
            say("non-owner wall torch inside cancelled=" + torch.isCancelled());
            above.setType(Material.AIR, false);
        });
        at(() -> {
            Block chest = block(BASE_X + 5, top + 1, BASE_Z + 5);
            chest.setBlockData(Bukkit.createBlockData("minecraft:chest[facing=north]"), false);
            PlayerInteractEvent open =
                    new PlayerInteractEvent(
                            actor,
                            Action.RIGHT_CLICK_BLOCK,
                            null,
                            chest,
                            BlockFace.UP,
                            EquipmentSlot.HAND);
            call(open);
            say(
                    "non-owner container cancelled="
                            + open.isCancelled()
                            + " useBlock="
                            + open.useInteractedBlock()
                            + " useItem="
                            + open.useItemInHand());
            Block fire = block(BASE_X + 6, top + 1, BASE_Z + 6);
            BlockIgniteEvent ignite =
                    new BlockIgniteEvent(fire, BlockIgniteEvent.IgniteCause.FLINT_AND_STEEL, actor);
            call(ignite);
            say("non-owner ignite cancelled=" + ignite.isCancelled());
        });
        at(() -> {
            Location where = new Location(bot.getWorld(), BASE_X + 3.5, top + 1, BASE_Z + 3.5);
            LivingEntity cow = (LivingEntity) bot.getWorld().spawnEntity(where, EntityType.COW);
            EntityDamageByEntityEvent hit =
                    new EntityDamageByEntityEvent(
                            actor, cow, EntityDamageEvent.DamageCause.ENTITY_ATTACK, 2.0);
            call(hit);
            say("non-owner hit livestock inside cancelled=" + hit.isCancelled());
            cow.remove();
        });
        // A tameable animal: not tamed by anyone, inside the same claim.
        at(() -> {
            Location where = new Location(bot.getWorld(), BASE_X + 5.5, top + 1, BASE_Z + 5.5);
            LivingEntity wolf = (LivingEntity) bot.getWorld().spawnEntity(where, EntityType.WOLF);
            EntityDamageByEntityEvent hit =
                    new EntityDamageByEntityEvent(
                            actor, wolf, EntityDamageEvent.DamageCause.ENTITY_ATTACK, 2.0);
            call(hit);
            say("non-owner hit wolf inside cancelled=" + hit.isCancelled());
            wolf.remove();
        });
        // ADR-025: a pet tamed by someone else, the bot's own pet, and arrows (GriefPrevention
        // reads
        // Tameable#isTamed and getOwner, Projectile#getShooter).
        at(() -> {
            Location where = new Location(bot.getWorld(), BASE_X + 5.5, top + 1, BASE_Z + 5.5);
            Tameable wolf = (Tameable) bot.getWorld().spawnEntity(where, EntityType.WOLF);
            java.util.UUID stranger = java.util.UUID.nameUUIDFromBytes("prot-stranger".getBytes());
            wolf.setOwner(Bukkit.getOfflinePlayer(stranger));
            say(
                    "pet state tamed="
                            + wolf.isTamed()
                            + " ownerSet="
                            + (wolf.getOwnerUniqueId() != null)
                            + " ownerIsStranger="
                            + stranger.equals(wolf.getOwnerUniqueId())
                            + " ownerResolves="
                            + (wolf.getOwner() != null));
            EntityDamageByEntityEvent hit =
                    new EntityDamageByEntityEvent(
                            actor,
                            (LivingEntity) wolf,
                            EntityDamageEvent.DamageCause.ENTITY_ATTACK,
                            2.0);
            call(hit);
            say("non-owner hit tamed wolf inside cancelled=" + hit.isCancelled());
            wolf.setOwner(actor);
            EntityDamageByEntityEvent own =
                    new EntityDamageByEntityEvent(
                            actor,
                            (LivingEntity) wolf,
                            EntityDamageEvent.DamageCause.ENTITY_ATTACK,
                            2.0);
            call(own);
            say(
                    "owner hit own wolf inside cancelled="
                            + own.isCancelled()
                            + " ownerIsBot="
                            + actor.getUniqueId().equals(wolf.getOwnerUniqueId()));
            ((LivingEntity) wolf).remove();
        });
        at(() -> {
            Location where = new Location(bot.getWorld(), BASE_X + 3.5, top + 1, BASE_Z + 3.5);
            LivingEntity cow = (LivingEntity) bot.getWorld().spawnEntity(where, EntityType.COW);
            Projectile arrow =
                    (Projectile)
                            bot.getWorld()
                                    .spawnEntity(where.clone().add(0, 2, 0), EntityType.ARROW);
            arrow.setShooter(actor);
            say(
                    "arrow shooter is bot="
                            + actor.equals(arrow.getShooter())
                            + " uuidIsBot="
                            + actor.getUniqueId().equals(arrow.getOwnerUniqueId()));
            EntityDamageByEntityEvent shot =
                    new EntityDamageByEntityEvent(
                            arrow, cow, EntityDamageEvent.DamageCause.PROJECTILE, 2.0);
            call(shot);
            say("player arrow hit livestock inside cancelled=" + shot.isCancelled());
            arrow.setShooter(null);
            EntityDamageByEntityEvent loose =
                    new EntityDamageByEntityEvent(
                            arrow, cow, EntityDamageEvent.DamageCause.PROJECTILE, 2.0);
            call(loose);
            say(
                    "unshot arrow hit livestock inside cancelled="
                            + loose.isCancelled()
                            + " shooterNull="
                            + (arrow.getShooter() == null));
            arrow.remove();
            cow.remove();
        });
        // A private claim of the bot, and /trust.
        at(() -> {
            bot.performCommand("basicclaims");
            shovelClick(BASE_X + 40, BASE_Z, "private corner one");
        });
        at(() -> shovelClick(BASE_X + 49, BASE_Z + 9, "private corner two"));
        at(() -> {
            say("private claim at centre: " + claimAt(BASE_X + 43, BASE_Z + 3));
            bot.performCommand("trust ErisFriend");
            say("trust ran");
        });
        at(() -> {
            Block mine = block(BASE_X + 43, top, BASE_Z + 3);
            BlockBreakEvent own = new BlockBreakEvent(mine, actor);
            call(own);
            say("owner break inside cancelled=" + own.isCancelled());
        });
        // A claim over a buried chest, one over a buried barrel and one over nothing but terrain,
        // each in chunks of its own: GriefPrevention takes the lowest container of a whole chunk
        // (ADR-022 Amendment E).
        at(() -> {
            Bukkit.dispatchCommand(
                    Bukkit.getConsoleSender(), "adjustbonusclaimblocks " + BOT + " 500");
            shovelClick(BASE_X + 68, BASE_Z + 20, "chest claim corner one");
        });
        at(() -> shovelClick(BASE_X + 77, BASE_Z + 29, "chest claim corner two"));
        at(() -> shovelClick(BASE_X + 84, BASE_Z + 20, "barrel claim corner one"));
        at(() -> shovelClick(BASE_X + 93, BASE_Z + 29, "barrel claim corner two"));
        at(() -> shovelClick(BASE_X + 104, BASE_Z + 20, "bare claim corner one"));
        at(() -> shovelClick(BASE_X + 113, BASE_Z + 29, "bare claim corner two"));
        // The extension is an asynchronous task followed by a synchronous one.
        clock += 3 * GAP;
        at(() ->
                say(
                        "claim bottoms planks="
                                + claimBottom(BASE_X + 43, BASE_Z + 3)
                                + " chest="
                                + claimBottom(BASE_X + 72, BASE_Z + 24)
                                + " barrel="
                                + claimBottom(BASE_X + 88, BASE_Z + 24)
                                + " bare="
                                + claimBottom(BASE_X + 108, BASE_Z + 24)));
        // --- ChestShop -------------------------------------------------------------------
        at(() -> {
            grant(
                    "ChestShop.shop.create",
                    "ChestShop.shop.buy",
                    "ChestShop.shop.sell",
                    "ChestShop.adminshop");
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "eco give " + BOT + " 100");
            say("balance start=" + balance());
        });
        at(() -> {
            Block sign = block(BASE_X + 100, top + 1, BASE_Z);
            sign.setBlockData(
                    Bukkit.createBlockData("minecraft:oak_wall_sign[facing=south]"), false);
            Sign state = (Sign) sign.getState();
            List<Component> lines =
                    new ArrayList<>(
                            List.of(
                                    Component.text("Admin Shop"),
                                    Component.text("10"),
                                    Component.text("B 5:S 3"),
                                    Component.text("COBBLESTONE")));
            SignChangeEvent change = new SignChangeEvent(sign, actor, lines, Side.FRONT);
            call(change);
            say("shop create cancelled=" + change.isCancelled());
            if (!change.isCancelled()) {
                for (int i = 0; i < 4; i++) {
                    state.line(i, change.line(i));
                }
                state.update(true);
            }
            say("shop sign=" + signText(sign));
        });
        at(() -> bot.getInventory().setItemInMainHand(null));
        // Buy from the admin shop and sell back to it: the bot stands at the sign, the trade goes
        // through Vault to the EssentialsX economy, and the stack and the balance are read.
        at(() -> {
            Block sign = block(BASE_X + 100, top + 1, BASE_Z);
            bot.teleport(new Location(bot.getWorld(), BASE_X + 100.5, top + 1, BASE_Z + 2.5));
            click(sign, Action.RIGHT_CLICK_BLOCK, "shop right click");
        });
        at(() -> {
            Block sign = block(BASE_X + 100, top + 1, BASE_Z);
            click(sign, Action.LEFT_CLICK_BLOCK, "shop left click");
        });
        at(() -> {
            Block sign = block(BASE_X + 100, top + 1, BASE_Z);
            click(sign, Action.RIGHT_CLICK_BLOCK, "shop right click again");
        });
        // A player's shop on a chest: stock in the chest, a sign naming another owner, then buy
        // from it and sell back, and read the chest, the bot's stack and both balances.
        at(() -> {
            // The shop names another owner: ChestShop gives that to its admin node, op by default.
            grant(
                    "ChestShop.admin",
                    "ChestShop.othername.create.*",
                    "ChestShop.othername.destroy.*");
            Block chest = block(BASE_X + 110, top + 1, BASE_Z);
            chest.setBlockData(Bukkit.createBlockData("minecraft:chest[facing=north]"), false);
            ((Chest) chest.getState()).getInventory().addItem(new ItemStack(Material.DIRT, 32));
            Block sign = block(BASE_X + 110, top + 1, BASE_Z + 1);
            sign.setBlockData(
                    Bukkit.createBlockData("minecraft:oak_wall_sign[facing=south]"), false);
            List<Component> lines =
                    new ArrayList<>(
                            List.of(
                                    Component.text(OWNER),
                                    Component.text("8"),
                                    Component.text("B 2:S 1"),
                                    Component.text("DIRT")));
            SignChangeEvent change = new SignChangeEvent(sign, actor, lines, Side.FRONT);
            call(change);
            say("chest shop create cancelled=" + change.isCancelled());
            if (!change.isCancelled()) {
                Sign state = (Sign) sign.getState();
                for (int i = 0; i < 4; i++) {
                    state.line(i, change.line(i));
                }
                state.update(true);
            }
            say("chest shop sign=" + signText(sign));
            // Whoever can access the shop does not trade with it (ChestShop shows its info), so
            // the name permissions given for the creation go before the trades.
            revoke();
            say("chest dirt=" + chestDirt());
        });
        at(() -> {
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "eco give " + OWNER + " 50");
            say("owner balance start=" + balanceOf(Bukkit.getOfflinePlayer(OWNER)));
            bot.teleport(new Location(bot.getWorld(), BASE_X + 110.5, top + 1, BASE_Z + 3.5));
            click(
                    block(BASE_X + 110, top + 1, BASE_Z + 1),
                    Action.RIGHT_CLICK_BLOCK,
                    "chest right click");
            say("chest dirt after right click=" + chestDirt());
            say("owner balance after right click=" + balanceOf(Bukkit.getOfflinePlayer(OWNER)));
        });
        at(() -> {
            click(
                    block(BASE_X + 110, top + 1, BASE_Z + 1),
                    Action.LEFT_CLICK_BLOCK,
                    "chest left click");
            say("chest dirt after left click=" + chestDirt());
            say("owner balance after left click=" + balanceOf(Bukkit.getOfflinePlayer(OWNER)));
        });
        at(() -> {
            click(
                    block(BASE_X + 110, top + 1, BASE_Z + 1),
                    Action.RIGHT_CLICK_BLOCK,
                    "chest right click again");
            say("chest dirt after right click again=" + chestDirt());
        });
        // A creation ChestShop refuses (no such item): it breaks the sign itself, which is
        // Block#breakNaturally; what the block becomes and what drops is compared.
        at(() -> {
            Block sign = block(BASE_X + 112, top + 1, BASE_Z);
            sign.setBlockData(
                    Bukkit.createBlockData("minecraft:oak_wall_sign[facing=south]"), false);
            List<Component> lines =
                    new ArrayList<>(
                            List.of(
                                    Component.empty(),
                                    Component.text("1"),
                                    Component.text("B 1"),
                                    Component.text("NOSUCHITEMXYZ")));
            SignChangeEvent change = new SignChangeEvent(sign, actor, lines, Side.FRONT);
            call(change);
            // A drop in a chunk that only the block write loaded can become visible a tick later
            // (the chunk's entity status catches up); both servers are read after a short wait.
            boolean cancelled = change.isCancelled();
            Material type = sign.getType();
            Bukkit.getScheduler()
                    .runTaskLater(
                            this,
                            () ->
                                    say(
                                            "refused creation cancelled="
                                                    + cancelled
                                                    + " block="
                                                    + type
                                                    + " dropped="
                                                    + itemsNear(sign)),
                            10L);
        });
        // The same break without ChestShop: what the call returns, what is left, what drops.
        at(() -> {
            Block plain = block(BASE_X + 114, top + 1, BASE_Z);
            plain.setBlockData(
                    Bukkit.createBlockData("minecraft:oak_wall_sign[facing=south]"), false);
            boolean result = plain.breakNaturally();
            Material type = plain.getType();
            Bukkit.getScheduler()
                    .runTaskLater(
                            this,
                            () ->
                                    say(
                                            "direct break result="
                                                    + result
                                                    + " block="
                                                    + type
                                                    + " dropped="
                                                    + itemsNear(plain)),
                            10L);
        });
        // The shop sign loses its support: BlockDestroyEvent, which ChestShop listens to.
        at(() -> {
            Block sign = block(BASE_X + 100, top + 1, BASE_Z);
            Block support = sign.getRelative(org.bukkit.block.BlockFace.NORTH);
            support.setType(Material.STONE, false);
            support.setType(Material.AIR);
            Material type = sign.getType();
            String text = type == Material.OAK_WALL_SIGN ? signText(sign) : "";
            Bukkit.getScheduler()
                    .runTaskLater(
                            this,
                            () ->
                                    say(
                                            "shop support lost block="
                                                    + type
                                                    + " sign="
                                                    + text
                                                    + " dropped="
                                                    + itemsNear(sign)),
                            10L);
        });
        // A plugin that opens SQLite through DriverManager alone, as on Paper where the driver is
        // on
        // the server class path.
        at(() -> {
            try {
                java.nio.file.Files.createDirectories(getDataFolder().toPath());
                try (java.sql.Connection connection =
                                java.sql.DriverManager.getConnection(
                                        "jdbc:sqlite:"
                                                + getDataFolder().toPath().resolve("probe.db"));
                        java.sql.Statement statement = connection.createStatement();
                        java.sql.ResultSet rows = statement.executeQuery("select 41 + 1")) {
                    rows.next();
                    say("sqlite select=" + rows.getInt(1));
                }
            } catch (Exception e) {
                say("sqlite failed " + e.getClass().getSimpleName() + ": " + e.getMessage());
            }
        });
        at(() -> bot.sendMessage("prot: scenario done"));
        say("scheduled until tick " + clock);
    }

    /**
     * Reports what ChestShop decides, read through reflection from the events it fires (its classes
     * are not on this plugin's class path): the reason a sign is refused or a trade is not made is
     * part of what the differential compares.
     */
    private void probeChestShop() {
        probe("PreShopCreationEvent", "pre-creation", "getOutcome");
        probe("PreTransactionEvent", "pre-transaction", "getTransactionOutcome");
        probe("TransactionEvent", "transaction", "getTransactionType", "getExactPrice");
    }

    @SuppressWarnings("unchecked")
    private void probe(String eventName, String label, String... getters) {
        org.bukkit.plugin.Plugin chestShop = Bukkit.getPluginManager().getPlugin("ChestShop");
        if (chestShop == null) {
            return;
        }
        try {
            Class<? extends Event> type =
                    (Class<? extends Event>)
                            chestShop
                                    .getClass()
                                    .getClassLoader()
                                    .loadClass("com.Acrobot.ChestShop.Events." + eventName);
            Bukkit.getPluginManager()
                    .registerEvent(
                            type,
                            this,
                            org.bukkit.event.EventPriority.MONITOR,
                            (listener, event) -> {
                                StringBuilder text = new StringBuilder();
                                for (String getter : getters) {
                                    try {
                                        Object value =
                                                event.getClass().getMethod(getter).invoke(event);
                                        text.append(' ')
                                                .append(getter.substring(3))
                                                .append('=')
                                                .append(value);
                                    } catch (ReflectiveOperationException e) {
                                        text.append(' ').append(getter).append(" unreadable");
                                    }
                                }
                                probed.add(label + ":" + text.toString().trim());
                            },
                            this);
        } catch (ClassNotFoundException e) {
            say("no ChestShop event " + eventName);
        }
    }

    private void setUp() {
        bot.setGameMode(GameMode.SURVIVAL);
        bot.getInventory().clear();
        top = bot.getWorld().getHighestBlockYAt(BASE_X, BASE_Z);
        bot.teleport(new Location(bot.getWorld(), BASE_X + 0.5, top + 1, BASE_Z + 0.5));
        // Flat ground for everything the scenario touches, so no column differs by terrain.
        int floor = top;
        for (int x = BASE_X - 2; x <= BASE_X + 130; x++) {
            for (int z = BASE_Z - 2; z <= BASE_Z + 50; z++) {
                for (int y = floor + 1; y <= floor + 4; y++) {
                    block(x, y, z).setType(Material.AIR, false);
                }
                block(x, floor, z).setType(Material.STONE, false);
            }
        }
        // Player-placed blocks far below the claims made later: GriefPrevention extends a new claim
        // down to them, reading the loot tables of the containers and the chunk snapshots it takes
        // on creation. The containers have no loot table pending.
        int bottom = bot.getWorld().getMinHeight();
        for (int[] chunk : CLAIM_CHUNKS) {
            for (int x = 0; x < 16; x++) {
                for (int z = 0; z < 16; z++) {
                    for (int y = bottom; y < bottom + CLEARED_LAYERS; y++) {
                        block((chunk[0] << 4) + x, y, (chunk[1] << 4) + z)
                                .setType(Material.STONE, false);
                    }
                }
            }
        }
        block(BASE_X + 43, bottom + PLANKS_HEIGHT, BASE_Z + 3).setType(Material.OAK_PLANKS, false);
        block(BASE_X + 72, bottom + CHEST_HEIGHT, BASE_Z + 24).setType(Material.CHEST, false);
        block(BASE_X + 88, bottom + BARREL_HEIGHT, BASE_Z + 24).setType(Material.BARREL, false);
        bot.getInventory().setItemInMainHand(new ItemStack(Material.GOLDEN_SHOVEL));
        for (org.bukkit.World world : Bukkit.getWorlds()) {
            say(
                    "world "
                            + world.getName()
                            + " "
                            + world.getEnvironment()
                            + " sameAsBot="
                            + world.equals(bot.getWorld())
                            + " uidSameAsFirst="
                            + world.getUID().equals(Bukkit.getWorlds().get(0).getUID()));
        }
        say("set up top=" + floor + " " + bot.getInventory().getItemInMainHand().getType());
    }

    private Block block(int x, int y, int z) {
        return bot.getWorld().getBlockAt(x, y, z);
    }

    private void grant(String... nodes) {
        PermissionAttachment attachment = bot.addAttachment(this);
        for (String node : nodes) {
            attachment.setPermission(node, true);
        }
        attachments.add(attachment);
    }

    private void revoke() {
        for (PermissionAttachment attachment : attachments) {
            bot.removeAttachment(attachment);
        }
        attachments.clear();
    }

    private void shovelClick(int x, int z, String label) {
        bot.getInventory().setItemInMainHand(new ItemStack(Material.GOLDEN_SHOVEL));
        Block clicked = block(x, top, z);
        PlayerInteractEvent event =
                new PlayerInteractEvent(
                        actor,
                        Action.RIGHT_CLICK_BLOCK,
                        bot.getInventory().getItemInMainHand(),
                        clicked,
                        BlockFace.UP,
                        EquipmentSlot.HAND);
        call(event);
        say(label + " cancelled=" + event.isCancelled());
    }

    private String claimAt(int x, int z) {
        // The claim data is GriefPrevention's own: ask it through its public command output
        // instead of its classes, by checking which events it now refuses.
        Block inside = block(x, top, z);
        BlockBreakEvent probe = new BlockBreakEvent(inside, actor);
        call(probe);
        return "break cancelled=" + probe.isCancelled();
    }

    /** The lowest Y of GriefPrevention's claim at a column. */
    private String claimBottom(int x, int z) {
        try {
            Object plugin = Bukkit.getPluginManager().getPlugin("GriefPrevention");
            Object store = plugin.getClass().getField("dataStore").get(plugin);
            Location at = new Location(bot.getWorld(), x, top, z);
            Object claim = null;
            for (java.lang.reflect.Method method : store.getClass().getMethods()) {
                if (method.getName().equals("getClaimAt") && method.getParameterCount() == 3) {
                    claim = method.invoke(store, at, true, null);
                }
            }
            if (claim == null) {
                return "no-claim";
            }
            Location lesser =
                    (Location) claim.getClass().getMethod("getLesserBoundaryCorner").invoke(claim);
            return String.valueOf(lesser.getBlockY());
        } catch (ReflectiveOperationException e) {
            return "error:" + e;
        }
    }

    private void call(Event event) {
        heard.clear();
        Bukkit.getPluginManager().callEvent(event);
        pending = new ArrayList<>();
        for (String line : heard) {
            pending.add(line.replaceAll("§.", ""));
        }
    }

    private List<String> pending = new ArrayList<>();

    private String signText(Block block) {
        Sign sign = (Sign) block.getState();
        List<String> lines = new ArrayList<>();
        for (Component line : sign.lines()) {
            lines.add(LegacyComponentSerializer.legacySection().serialize(line));
        }
        return lines.toString();
    }

    /** One click on a shop sign, then what the bot holds and has. */
    private void click(Block sign, Action action, String label) {
        PlayerInteractEvent event =
                new PlayerInteractEvent(
                        actor, action, null, sign, BlockFace.SOUTH, EquipmentSlot.HAND);
        call(event);
        say(
                label
                        + " cancelled="
                        + event.isCancelled()
                        + " cobble="
                        + count(Material.COBBLESTONE)
                        + " dirt="
                        + count(Material.DIRT)
                        + " balance="
                        + balance());
    }

    /** The items lying within two blocks of a block, removed once counted. */
    private int itemsNear(Block block) {
        int total = 0;
        for (org.bukkit.entity.Item item :
                bot.getWorld().getEntitiesByClass(org.bukkit.entity.Item.class)) {
            if (item.getLocation().distanceSquared(block.getLocation().add(0.5, 0.5, 0.5)) < 4) {
                total += item.getItemStack().getAmount();
                item.remove();
            }
        }
        return total;
    }

    private int chestDirt() {
        int total = 0;
        Chest chest = (Chest) block(BASE_X + 110, top + 1, BASE_Z).getState();
        for (ItemStack stack : chest.getInventory().getContents()) {
            if (stack != null && stack.getType() == Material.DIRT) {
                total += stack.getAmount();
            }
        }
        return total;
    }

    private int count(Material material) {
        int total = 0;
        for (ItemStack stack : bot.getInventory().getContents()) {
            if (stack != null && stack.getType() == material) {
                total += stack.getAmount();
            }
        }
        return total;
    }

    /** Vault's balance of the bot, read through the registered economy without compiling Vault. */
    private String balance() {
        return balanceOf(bot);
    }

    private String balanceOf(OfflinePlayer player) {
        try {
            Class<?> economy = Class.forName("net.milkbowl.vault.economy.Economy");
            var registration = Bukkit.getServicesManager().getRegistration(economy);
            if (registration == null) {
                return "no-economy";
            }
            Object provider = registration.getProvider();
            double value =
                    (double)
                            economy.getMethod("getBalance", OfflinePlayer.class)
                                    .invoke(provider, player);
            return String.format(java.util.Locale.ROOT, "%.2f", value);
        } catch (Throwable t) {
            return "error:" + t.getClass().getSimpleName();
        }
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
}
