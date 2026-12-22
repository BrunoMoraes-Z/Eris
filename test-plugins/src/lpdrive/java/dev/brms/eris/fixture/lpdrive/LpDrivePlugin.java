// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.lpdrive;

import java.io.IOException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.permissions.Permission;
import org.bukkit.permissions.PermissionDefault;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture (LuckPerms): when the player {@value #BOT} joins it runs a fixed list of steps, one at a
 * time. A step runs an action once (a console {@code /lp} command, or a command typed by the
 * player) and then polls a probe every few ticks until it holds or a timeout passes. Every step
 * prints one console line {@code lpdrive: <label>: <what the probe saw> ok|TIMEOUT}, so the same
 * script can be compared between servers. The fixture uses the public Bukkit API only: it never
 * touches LuckPerms' classes.
 *
 * <p>Five scenarios, picked by the file {@code plugins/LpDrive/mode.txt}: {@code locale} only
 * prints the bot's {@code Player#locale()} and {@code getLocale()} whenever they change; {@code
 * defaults} reports what the player is told about {@code plugin.yml} defaults, runtime changes and
 * operator changes (ADR-014 Amendment D); {@code mods} (Eris only) sets a mod provider against
 * LuckPerms; the default drives the permission model through {@code Player#hasPermission}; {@code
 * bridge} (Eris only) checks that a node LuckPerms grants or revokes while the player is online
 * reaches the game's command permission check (ADR-014): {@code command.gamemode} against the
 * vanilla {@code /gamemode}.
 */
public final class LpDrivePlugin extends JavaPlugin implements Listener {

    static final String BOT = "ErisBot";

    /** Ticks between two polls, and the number of polls before a step is reported as it stands. */
    private static final long POLL = 5L;

    private static final int MAX_POLLS = 80;

    /** What a step observes: whether it holds yet, and the text it prints. */
    interface Probe {
        boolean holds(Player bot);

        String line(Player bot);
    }

    /**
     * @param settle polls to wait after the probe holds, so a late (stale) change would show up
     */
    record Step(String label, Consumer<Player> action, Probe probe, int settle) {}

    private final List<Step> steps = new ArrayList<>();
    private int index;
    private int polls;
    private int settled = -1;
    private boolean started;
    private boolean localeOnly;
    private String lastLocale;

    @Override
    public void onEnable() {
        switch (mode()) {
            case "bridge" -> bridgeSteps();
            case "defaults" -> defaultsSteps();
            case "locale" -> localeOnly = true;
            case "mods" -> modsSteps();
            default -> permissionSteps();
        }
        getServer().getPluginManager().registerEvents(this, this);
        say("enabled");
    }

    private String mode() {
        try {
            return Files.readString(getDataFolder().toPath().resolve("mode.txt")).strip();
        } catch (IOException none) {
            return "permissions";
        }
    }

    // ---- scenario 1: the permission model ----------------------------------------------------

    private void permissionSteps() {
        add("initial", null, "x.y=false", "staff.perk=false", "admin.perk=false");
        add("user set x.y", "lp user " + BOT + " permission set x.y true", "x.y=true");
        add("user unset x.y", "lp user " + BOT + " permission unset x.y", "x.y=false");
        add("create staff", "lp creategroup staff", "x.y=false");
        add("staff perk", "lp group staff permission set staff.perk true", "staff.perk=false");
        add("create admin", "lp creategroup admin", "x.y=false");
        add("admin inherits staff", "lp group admin parent add staff", "staff.perk=false");
        add("admin perk", "lp group admin permission set admin.perk true", "admin.perk=false");
        add(
                "user joins admin",
                "lp user " + BOT + " parent add admin",
                "staff.perk=true",
                "admin.perk=true");
        add(
                "admin drops staff",
                "lp group admin parent remove staff",
                "staff.perk=false",
                "admin.perk=true");
        add(
                "admin takes staff again",
                "lp group admin parent add staff",
                "staff.perk=true",
                "admin.perk=true");
        add(
                "user denies staff.perk",
                "lp user " + BOT + " permission set staff.perk false",
                "staff.perk=false",
                "admin.perk=true");
        add(
                "user unset staff.perk",
                "lp user " + BOT + " permission unset staff.perk",
                "staff.perk=true");
        add("user wildcard", "lp user " + BOT + " permission set a.b.* true", "a.b.c=true");
        add("user sets x.y again", "lp user " + BOT + " permission set x.y true", "x.y=true");
        // sync reloads every user from the storage (H2): what comes back is what was stored.
        add("sync", "lp sync", "x.y=true", "admin.perk=true", "a.b.c=true");
        add(
                "user leaves admin",
                "lp user " + BOT + " parent remove admin",
                "staff.perk=false",
                "admin.perk=false",
                "x.y=true");
    }

    private void add(String label, String command, String... expect) {
        Probe probe =
                new Probe() {
                    @Override
                    public boolean holds(Player bot) {
                        for (String pair : expect) {
                            String[] parts = pair.split("=");
                            if (bot.hasPermission(parts[0]) != Boolean.parseBoolean(parts[1])) {
                                return false;
                            }
                        }
                        return true;
                    }

                    @Override
                    public String line(Player bot) {
                        StringBuilder line = new StringBuilder();
                        for (String pair : expect) {
                            String node = pair.split("=")[0];
                            line.append(' ')
                                    .append(node)
                                    .append('=')
                                    .append(bot.hasPermission(node))
                                    .append('/')
                                    .append(bot.isPermissionSet(node));
                        }
                        return line.toString();
                    }
                };
        steps.add(new Step(label, command == null ? null : console(command), probe, 0));
    }

    // ---- scenario 2: LuckPerms to the game's command permission (Eris only) ------------------

    private void bridgeSteps() {
        // A non-op player is refused vanilla /gamemode by the command's own requirement.
        steps.add(
                new Step(
                        "bridge initial", typed("gamemode creative"), mode(GameMode.SURVIVAL), 10));
        steps.add(
                new Step(
                        "bridge grant",
                        console("lp user " + BOT + " permission set command.gamemode true"),
                        node("command.gamemode", true),
                        0));
        // The grant is a plugin permission of a mod-owned node: the game asks the bridge, which
        // asks LuckPerms. Retried until it works, so the first answer may be a refresh behind.
        steps.add(
                new Step("bridge granted", typed("gamemode creative"), mode(GameMode.CREATIVE), 0));
        steps.add(
                new Step(
                        "bridge reset",
                        bot -> {
                            bot.setGameMode(GameMode.SURVIVAL);
                        },
                        mode(GameMode.SURVIVAL),
                        0));
        // Revoked while the player stays online: the game must not keep the old answer.
        steps.add(
                new Step(
                        "bridge revoke",
                        console("lp user " + BOT + " permission unset command.gamemode"),
                        node("command.gamemode", false),
                        20));
        steps.add(
                new Step(
                        "bridge revoked", typed("gamemode creative"), mode(GameMode.SURVIVAL), 10));
    }

    private static Probe mode(GameMode expected) {
        return new Probe() {
            @Override
            public boolean holds(Player bot) {
                return bot.getGameMode() == expected;
            }

            @Override
            public String line(Player bot) {
                return " gamemode=" + bot.getGameMode();
            }
        };
    }

    private static Probe node(String node, boolean expected) {
        return new Probe() {
            @Override
            public boolean holds(Player bot) {
                return bot.hasPermission(node) == expected;
            }

            @Override
            public String line(Player bot) {
                return " " + node + "=" + bot.hasPermission(node);
            }
        };
    }

    // ---- scenario 3: plugin.yml defaults under the replaced permissible --------------------

    /** Declared true, false, op and not op; default parents with children; runtime changes. */
    private static final List<String> DEFAULT_NODES =
            List.of(
                    "lpd.true",
                    "lpd.false",
                    "lpd.op",
                    "lpd.notop",
                    "lpd.parent",
                    "lpd.child.yes",
                    "lpd.child.no",
                    "lpd.child.undeclared",
                    "lpd.child.undeclaredno",
                    "lpd.nested.deep",
                    "lpd.opparent",
                    "lpd.child.opyes",
                    "lpd.unknown",
                    "lpd.enable",
                    "lpd.injected.true",
                    "lpd.injected.op",
                    "lpd.flip",
                    "lpd.gone");

    /** Polls a report waits after its action, so a late recalculation has happened. */
    private static final int REPORT_SETTLE = 10;

    private void defaultsSteps() {
        // Added while the plugins enable, before LuckPerms injects the player's permissible.
        add(new Permission("lpd.enable", PermissionDefault.TRUE));
        report("non-op join", null, false);
        report(
                "non-op runtime changes",
                bot -> {
                    add(new Permission("lpd.injected.true", PermissionDefault.TRUE));
                    add(new Permission("lpd.injected.op", PermissionDefault.OP));
                    getServer()
                            .getPluginManager()
                            .getPermission("lpd.flip")
                            .setDefault(PermissionDefault.FALSE);
                    getServer().getPluginManager().removePermission("lpd.gone");
                },
                true);
        report("op by command", console("op " + BOT), true);
        report("deop by command", console("deop " + BOT), true);
        report("op by api", bot -> bot.setOp(true), true);
        report("deop by api", bot -> bot.setOp(false), true);
    }

    private void add(Permission permission) {
        getServer().getPluginManager().addPermission(permission);
    }

    /** One line per node and phase: has(String)/isSet(String)/has(Permission)/subscribed. */
    private void report(String phase, Consumer<Player> action, boolean wait) {
        Probe probe =
                new Probe() {
                    @Override
                    public boolean holds(Player bot) {
                        return true;
                    }

                    @Override
                    public String line(Player bot) {
                        for (String node : DEFAULT_NODES) {
                            say(phase + " " + node + " " + values(bot, node));
                        }
                        return " reported";
                    }
                };
        steps.add(new Step(phase, action, probe, wait ? REPORT_SETTLE : 4));
    }

    private String values(Player bot, String node) {
        Permission declared = getServer().getPluginManager().getPermission(node);
        Permission object = declared != null ? declared : new Permission(node);
        boolean subscribed =
                getServer().getPluginManager().getPermissionSubscriptions(node).stream()
                        .anyMatch(p ->
                                p instanceof Player player
                                        && player.getUniqueId().equals(bot.getUniqueId()));
        return "has="
                + bot.hasPermission(node)
                + " set="
                + bot.isPermissionSet(node)
                + " object="
                + bot.hasPermission(object)
                + " declared="
                + (declared != null)
                + " subscribed="
                + subscribed;
    }

    // ---- scenario 4: mod providers against the replaced permissible (Eris only) -------------

    /** NeoForge's own node and two command nodes: registered on a server with no other mod. */
    private static final List<String> MOD_NODES =
            List.of(
                    "neoforge.use_entity_selectors",
                    "command.kick",
                    "command.ban",
                    "command.stop",
                    "command.weather",
                    "command.whitelist");

    private final java.util.Map<String, Boolean> modAnswers =
            new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * The plugin governs where it has an explicit answer, the mod where it has none, on a mod node
     * (NeoForge's), a command node and a plugin node, for a non-operator and an operator.
     */
    private void modsSteps() {
        steps.add(
                new Step(
                        "mod registers", this::registerModProvider, answers("lpd.false=false"), 4));
        // LuckPerms says nothing: the mod decides, whatever the player's operator state.
        mod(
                "silent plugin, mod grants, non-op",
                true,
                "neoforge.use_entity_selectors",
                "command.kick",
                "lpd.false");
        steps.add(new Step("op", console("op " + BOT), answers("lpd.op=true"), 4));
        mod(
                "silent plugin, mod denies, op",
                false,
                "neoforge.use_entity_selectors",
                "command.kick",
                "lpd.op");
        steps.add(new Step("deop", console("deop " + BOT), answers("lpd.false=true"), 4));
        // Explicit plugin grant against a mod denial.
        lp(
                "explicit grant beats a mod denial",
                true,
                List.of("neoforge.use_entity_selectors", "command.kick", "lpd.false"),
                false);
        // Explicit plugin denial against a mod grant.
        lp(
                "explicit denial beats a mod grant",
                false,
                List.of("command.stop", "command.ban", "lpd.true"),
                true);
        // The command check of the game itself: the mod denies, LuckPerms grants.
        steps.add(
                new Step(
                        "gate grant",
                        bot -> {
                            modAnswers.put("command.gamemode", false);
                            console("lp user " + BOT + " permission set command.gamemode true")
                                    .accept(bot);
                        },
                        node("command.gamemode", true),
                        4));
        steps.add(new Step("gate runs", typed("gamemode creative"), mode(GameMode.CREATIVE), 0));
        // A wildcard grant is an explicit plugin answer too.
        steps.add(
                new Step(
                        "wildcard grant beats a mod denial",
                        bot -> {
                            for (String node :
                                    List.of("command.weather", "command.whitelist", "lpd.wild")) {
                                modAnswers.put(node, false);
                            }
                            console("lp user " + BOT + " permission set * true").accept(bot);
                        },
                        answers("command.weather=true", "command.whitelist=true", "lpd.wild=true"),
                        4));
    }

    private void mod(String label, boolean value, String... nodes) {
        steps.add(
                new Step(
                        label,
                        bot -> {
                            for (String node : nodes) {
                                modAnswers.put(node, value);
                            }
                        },
                        answers(each(nodes, value)),
                        4));
    }

    private void lp(String label, boolean granted, List<String> nodes, boolean modValue) {
        steps.add(
                new Step(
                        label,
                        bot -> {
                            for (String node : nodes) {
                                modAnswers.put(node, modValue);
                                console(
                                                "lp user "
                                                        + BOT
                                                        + " permission set "
                                                        + node
                                                        + " "
                                                        + granted)
                                        .accept(bot);
                            }
                        },
                        answers(each(nodes.toArray(String[]::new), granted)),
                        4));
    }

    private static String[] each(String[] nodes, boolean value) {
        String[] pairs = new String[nodes.length];
        for (int i = 0; i < nodes.length; i++) {
            pairs[i] = nodes[i] + "=" + value;
        }
        return pairs;
    }

    private Probe answers(String... expect) {
        return new Probe() {
            @Override
            public boolean holds(Player bot) {
                for (String pair : expect) {
                    String[] parts = pair.split("=");
                    if (bot.hasPermission(parts[0]) != Boolean.parseBoolean(parts[1])) {
                        return false;
                    }
                }
                return true;
            }

            @Override
            public String line(Player bot) {
                StringBuilder line = new StringBuilder();
                for (String pair : expect) {
                    String node = pair.split("=")[0];
                    line.append(' ').append(node).append('=').append(bot.hasPermission(node));
                }
                return line.toString();
            }
        };
    }

    /**
     * Registers a MOD provider with the public Eris API, the way a permission mod would. A plugin
     * cannot link to it, so this reaches the game layer by reflection through the facade player
     * (ADR-036 Amendment C.2); only this fixture does that, and only on Eris.
     */
    private void registerModProvider(Player bot) {
        try {
            Object handle = bot.getClass().getMethod("getHandle").invoke(bot);
            Class<?> api =
                    Class.forName(
                            "dev.brms.eris.api.permission.ErisPermissions",
                            true,
                            handle.getClass().getClassLoader());
            Method add = null;
            for (Method method : api.getMethods()) {
                if (method.getName().equals("addProvider") && method.getParameterCount() == 1) {
                    add = method;
                }
            }
            Class<?> type = add.getParameterTypes()[0];
            Method check = null;
            for (Method method : type.getMethods()) {
                if (method.getName().equals("check")) {
                    check = method;
                }
            }
            Object[] tri = check.getReturnType().getEnumConstants();
            Object provider =
                    Proxy.newProxyInstance(
                            type.getClassLoader(),
                            new Class<?>[] {type},
                            (proxy, method, args) ->
                                    switch (method.getName()) {
                                        case "check" -> answerOf(tri, (String) args[1]);
                                        case "hashCode" -> System.identityHashCode(proxy);
                                        case "equals" -> proxy == args[0];
                                        case "toString" -> "lpdrive mod provider";
                                        default -> null;
                                    });
            add.invoke(api.getMethod("get").invoke(null), provider);
            reportRegisteredNodes(handle.getClass().getClassLoader());
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Cannot register the mod provider", e);
        }
    }

    /**
     * Prints whether NeoForge's {@code PermissionAPI} really holds the mod nodes this scenario
     * uses, so the scenario cannot quietly run against a node nobody registered.
     */
    private void reportRegisteredNodes(ClassLoader game) throws ReflectiveOperationException {
        Class<?> api =
                Class.forName("net.neoforged.neoforge.server.permission.PermissionAPI", true, game);
        java.util.Set<String> registered = new java.util.HashSet<>();
        for (Object node :
                (java.util.Collection<?>) api.getMethod("getRegisteredNodes").invoke(null)) {
            registered.add((String) node.getClass().getMethod("getNodeName").invoke(node));
        }
        for (String node : MOD_NODES) {
            say("mod node " + node + " registered=" + registered.contains(node));
        }
    }

    private Object answerOf(Object[] tri, String node) {
        Boolean value = modAnswers.get(node);
        String wanted = value == null ? "UNDEFINED" : value ? "TRUE" : "FALSE";
        for (Object constant : tri) {
            if (((Enum<?>) constant).name().equals(wanted)) {
                return constant;
            }
        }
        throw new IllegalStateException(wanted);
    }

    // ---- the runner --------------------------------------------------------------------------

    private Consumer<Player> console(String command) {
        return bot -> getServer().dispatchCommand(getServer().getConsoleSender(), command);
    }

    /**
     * The player types {@code /command} as a client does, through the game's own dispatcher: the
     * walking test client reads this cue, stays where the player stands and sends the command. (Not
     * {@code Player#performCommand}: that is the Bukkit path, which asks Bukkit permissions.)
     */
    private static Consumer<Player> typed(String command) {
        return bot ->
                bot.sendMessage(
                        "wg: walk "
                                + (bot.getLocation().getBlockX() + 0.5)
                                + " "
                                + (bot.getLocation().getBlockZ() + 0.5)
                                + " "
                                + command);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        if (!event.getPlayer().getName().equals(BOT) || started) {
            return;
        }
        started = true;
        event.getPlayer().sendMessage("lpdrive: welcome");
        // Let the join settle (LuckPerms loaded the user on the pre-login event already).
        getServer()
                .getScheduler()
                .runTaskTimer(this, localeOnly ? this::reportLocale : this::tick, 20L, POLL);
    }

    @SuppressWarnings("deprecation") // getLocale is what old plugins call
    private void reportLocale() {
        Player bot = Bukkit.getPlayerExact(BOT);
        if (bot == null) {
            return;
        }
        String now = "locale=" + bot.locale() + " raw=" + bot.getLocale();
        if (!now.equals(lastLocale)) {
            lastLocale = now;
            say(now);
        }
    }

    private void tick() {
        Player bot = Bukkit.getPlayerExact(BOT);
        if (bot == null || index >= steps.size()) {
            return;
        }
        Step step = steps.get(index);
        if (polls == 0 && step.action() != null) {
            step.action().accept(bot);
        }
        polls++;
        boolean holds = step.probe().holds(bot);
        if (holds && settled < 0) {
            settled = 0;
        } else if (holds) {
            settled++;
        }
        boolean done = holds && settled >= step.settle();
        if (done || polls >= MAX_POLLS) {
            say(step.label() + ":" + step.probe().line(bot) + (holds ? " ok" : " TIMEOUT"));
            index++;
            polls = 0;
            settled = -1;
            if (index == steps.size()) {
                finish(bot);
            }
        }
    }

    private void finish(Player bot) {
        Path storage =
                getDataFolder()
                        .toPath()
                        .getParent()
                        .resolve("LuckPerms")
                        .resolve("luckperms-h2-v2.mv.db");
        say("h2 file exists=" + Files.exists(storage) + " nonEmpty=" + nonEmpty(storage));
        say("scenario done");
        bot.sendMessage("lpdrive: scenario done");
    }

    private static boolean nonEmpty(Path path) {
        try {
            return Files.size(path) > 0;
        } catch (IOException e) {
            return false;
        }
    }

    private void say(String text) {
        getLogger().info("lpdrive: " + text);
    }
}
