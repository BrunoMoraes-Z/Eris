// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.serverdrive;

import com.destroystokyo.paper.event.profile.ProfileWhitelistVerifyEvent;
import com.destroystokyo.paper.event.server.ServerExceptionEvent;
import com.destroystokyo.paper.event.server.ServerTickEndEvent;
import com.destroystokyo.paper.event.server.ServerTickStartEvent;
import com.destroystokyo.paper.event.server.WhitelistToggleEvent;
import io.papermc.paper.event.server.ServerResourcesReloadedEvent;
import io.papermc.paper.event.server.WhitelistStateUpdateEvent;
import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.server.BroadcastMessageEvent;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * The differential fixture of the server and whitelist events. It listens to nothing of the login
 * events on purpose: the whitelist check has to work on its own.
 */
@SuppressWarnings({"deprecation", "removal"}) // the old forms are what plugins call
public final class ServerDrivePlugin extends JavaPlugin implements Listener {

    /** An event of the fixture's own, whose listener throws. */
    public static final class Boom extends Event {
        private static final HandlerList HANDLERS = new HandlerList();

        @Override
        public HandlerList getHandlers() {
            return HANDLERS;
        }

        public static HandlerList getHandlerList() {
            return HANDLERS;
        }
    }

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        getLogger().info("server: enabled");
    }

    private void report(String line) {
        getLogger().info("server: " + line);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        switch (command.getName()) {
            case "srvticks" -> ticks();
            case "srvcast" -> {
                int count = Bukkit.broadcastMessage(String.join(" ", args));
                report("cast " + args[0] + " delivered=" + (count > 0));
            }
            case "srvboom" -> throw new IllegalStateException("boom");
            case "srvtask" ->
                    Bukkit.getScheduler()
                            .runTask(
                                    this,
                                    () -> {
                                        throw new IllegalStateException("task boom");
                                    });
            case "srvevent" -> Bukkit.getPluginManager().callEvent(new Boom());
            case "srvfacts" -> facts();
            case "srvwrites" -> writes();
            default -> {
                return false;
            }
        }
        return true;
    }

    private static String plain(Component text) {
        return text == null ? "null" : PlainTextComponentSerializer.plainText().serialize(text);
    }

    /** The console log of the two servers treats the section sign differently. */
    private static String codes(String legacy) {
        return legacy == null ? "null" : legacy.replace('\u00a7', '&');
    }

    /** The reads of the server's settings and data packs (ADR-072, piece C2). */
    private void facts() {
        var server = getServer();
        report("fact view=" + server.getViewDistance());
        report("fact simulation=" + server.getSimulationDistance());
        report("fact worldType=" + server.getWorldType());
        report("fact structures=" + server.getGenerateStructures());
        report("fact flight=" + server.getAllowFlight());
        report("fact hardcore=" + server.isHardcore());
        report("fact hidden=" + server.getHideOnlinePlayers());
        report("fact logips=" + server.isLoggingIPs());
        report("fact secure=" + server.isEnforcingSecureProfiles());
        report("fact transfers=" + server.isAcceptingTransfers());
        report("fact maxworld=" + server.getMaxWorldSize());
        report("fact enabledPacks=" + server.getInitialEnabledPacks());
        report("fact disabledPacks=" + server.getInitialDisabledPacks());
        report("fact pack=" + server.getResourcePack());
        report("fact packHash=" + server.getResourcePackHash());
        report("fact packPrompt=" + codes(server.getResourcePackPrompt()));
        report("fact packRequired=" + server.isResourcePackRequired());
        var pack = server.getServerResourcePack();
        report(
                "fact serverPack="
                        + (pack == null
                                ? "none"
                                : pack.getId()
                                        + " "
                                        + pack.getHash()
                                        + " "
                                        + codes(pack.getPrompt())));
        report("fact enforced=" + server.isWhitelistEnforced());
        report("fact ticks=" + server.getTickTimes().length);
        report("fact previews=" + server.shouldSendChatPreviews());
        report("fact noPermission=" + plain(server.permissionMessage()));
        report("fact shutdown=" + plain(server.shutdownMessage()));
        // The packs each server ships differ; the vanilla one and the fixture's are compared.
        for (var data : server.getDatapackManager().getPacks()) {
            if (compared(data.getName())) {
                report(
                        "fact paper "
                                + data.getName()
                                + " "
                                + data.getCompatibility()
                                + " enabled="
                                + data.isEnabled()
                                + " required="
                                + data.isRequired()
                                + title(data.getName(), plain(data.getTitle())));
            }
        }
        for (var data : server.getDataPackManager().getDataPacks()) {
            String id = String.valueOf(data.getKey());
            if (id.equals("minecraft:vanilla") || id.contains("erisprobe")) {
                report(
                        "fact bukkit "
                                + id
                                + " "
                                + data.getCompatibility()
                                + " enabled="
                                + data.isEnabled()
                                + title(id, data.getTitle()));
            }
        }
        report("facts done");
    }

    // The game's own title is a translation, which only Paper resolves in these forms.
    private static String title(String id, String title) {
        return id.contains("erisprobe") ? " title=" + title : "";
    }

    private static boolean compared(String name) {
        return name.equals("vanilla") || name.contains("erisprobe");
    }

    private void writes() {
        var server = getServer();
        server.setWhitelist(true);
        report("write whitelist=" + server.hasWhitelist());
        server.setWhitelistEnforced(true);
        report("write enforced=" + server.isWhitelistEnforced());
        server.reloadWhitelist();
        server.setMaxPlayers(3);
        report("write limit=" + server.getMaxPlayers());
        server.setMotd("\u00a7aset by a plugin");
        report("write motd=" + codes(server.getMotd()));
        server.motd(
                Component.text("a component", net.kyori.adventure.text.format.NamedTextColor.RED));
        report("write component=" + codes(server.getMotd()));
        server.setDefaultGameMode(org.bukkit.GameMode.ADVENTURE);
        report("write mode=" + server.getDefaultGameMode());
        server.savePlayers();
        // Read while every switch is away from the file's value, then put them back.
        properties("with every switch set");
        server.setWhitelist(false);
        server.setWhitelistEnforced(false);
        server.setDefaultGameMode(org.bukkit.GameMode.SURVIVAL);
        server.setMotd(null);
        report("write no motd=" + codes(server.getMotd()) + ".");
        properties("after");
        report(
                "write data="
                        + server.createBlockData(org.bukkit.Material.LEVER, made -> {})
                                .getAsString());
        var inventory =
                server.createInventory(
                        null, org.bukkit.event.inventory.InventoryType.HOPPER, Component.text("t"));
        report("write inventory=" + inventory.getType() + " " + inventory.getSize());
        // From a task: inside a command Eris runs a dispatched game command after the command.
        Bukkit.getScheduler().runTask(this, this::feedback);
    }

    private void feedback() {
        var server = getServer();
        List<String> heard = new ArrayList<>();
        CommandSender sender =
                server.createCommandSender(message ->
                        heard.add(
                                message
                                                instanceof
                                                net.kyori.adventure.text.TranslatableComponent said
                                        ? said.key()
                                        : plain(message)));
        boolean ran = server.dispatchCommand(sender, "difficulty");
        sender.sendMessage("own line");
        report(
                "write sender="
                        + sender.getName()
                        + " op="
                        + sender.isOp()
                        + " console="
                        + (sender instanceof org.bukkit.command.ConsoleCommandSender)
                        + " ran="
                        + ran
                        + " heard="
                        + heard);
        report("writes done");
    }

    /** What the switches wrote to the settings file, and what they did not. */
    private void properties(String when) {
        var read = new java.util.Properties();
        try (var reader =
                java.nio.file.Files.newBufferedReader(java.nio.file.Path.of("server.properties"))) {
            read.load(reader);
        } catch (java.io.IOException failed) {
            throw new java.io.UncheckedIOException(failed);
        }
        var line = new StringBuilder("write file " + when + ":");
        for (String key :
                List.of("white-list", "enforce-whitelist", "max-players", "motd", "gamemode")) {
            line.append(' ').append(key).append('=').append(read.getProperty(key));
        }
        report(line.toString());
    }

    private void ticks() {
        List<Integer> starts = new ArrayList<>();
        List<Integer> ends = new ArrayList<>();
        boolean[] sane = {true};
        Listener listener =
                new Listener() {
                    @EventHandler
                    public void start(ServerTickStartEvent event) {
                        starts.add(event.getTickNumber());
                    }

                    @EventHandler
                    public void end(ServerTickEndEvent event) {
                        ends.add(event.getTickNumber());
                        sane[0] &=
                                event.getTickDuration() >= 0
                                        && event.getTimeRemaining() <= 50_000_000L;
                    }
                };
        getServer().getPluginManager().registerEvents(listener, this);
        Bukkit.getScheduler()
                .runTaskLater(
                        this,
                        () -> {
                            HandlerList.unregisterAll(listener);
                            boolean consecutive = true;
                            for (int i = 1; i < starts.size(); i++) {
                                consecutive &= starts.get(i) == starts.get(i - 1) + 1;
                            }
                            // An end heard before the first start belongs to the command's tick.
                            boolean paired = ends.containsAll(starts.subList(0, starts.size() - 1));
                            report(
                                    "ticks heard="
                                            + (starts.size() >= 3)
                                            + " consecutive="
                                            + consecutive
                                            + " paired="
                                            + paired
                                            + " sane="
                                            + sane[0]);
                        },
                        5);
    }

    @EventHandler
    public void boom(Boom event) {
        throw new IllegalStateException("event boom");
    }

    @EventHandler
    public void exception(ServerExceptionEvent event) {
        Throwable root = event.getException();
        while (root.getCause() != null) {
            root = root.getCause();
        }
        report(
                "exception "
                        + event.getException().getClass().getSimpleName()
                        + " root="
                        + root.getMessage());
        // A failing reporter is only logged: it must not be reported again.
        if (String.valueOf(root.getMessage()).equals("event boom")) {
            throw new IllegalStateException("the reporter fails");
        }
    }

    @EventHandler
    public void toggle(WhitelistToggleEvent event) {
        report("toggle " + event.isEnabled() + " before=" + Bukkit.hasWhitelist());
    }

    @EventHandler
    public void entry(WhitelistStateUpdateEvent event) {
        String name = event.getPlayerProfile().getName();
        if (name != null && name.startsWith("fixed")) {
            event.setCancelled(true);
        }
        report("wl " + event.getStatus() + " " + name + " cancelled=" + event.isCancelled());
    }

    @EventHandler
    public void verify(ProfileWhitelistVerifyEvent event) {
        String name = event.getPlayerProfile().getName();
        report(
                "verify "
                        + name
                        + " enabled="
                        + event.isWhitelistEnabled()
                        + " whitelisted="
                        + event.isWhitelisted()
                        + " op="
                        + event.isOp());
        if (name.startsWith("letin") || name.startsWith("banned")) {
            event.setWhitelisted(true);
        } else {
            if (name.startsWith("refused")) {
                event.setWhitelisted(false);
            }
            event.kickMessage(Component.text("srv: not for you"));
        }
    }

    @EventHandler
    public void reloaded(ServerResourcesReloadedEvent event) {
        report("reloaded " + event.getCause());
    }

    @EventHandler
    public void broadcast(BroadcastMessageEvent event) {
        String text = PlainTextComponentSerializer.plainText().serialize(event.message());
        if (!text.startsWith("cast")) {
            return;
        }
        // Paper keeps the permission subscription of a player who left until it is collected.
        long present =
                event.getRecipients().stream()
                        .filter(r -> !(r instanceof Player player) || player.isOnline())
                        .count();
        report("broadcast " + text + " recipients=" + present);
        if (text.startsWith("cast-quiet")) {
            event.setCancelled(true);
        } else {
            event.message(Component.text("cast-edited"));
        }
    }
}
