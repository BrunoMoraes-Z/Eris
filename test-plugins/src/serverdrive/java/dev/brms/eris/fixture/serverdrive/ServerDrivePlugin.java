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
    @SuppressWarnings("deprecation") // broadcastMessage: the path the fixture reports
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
            default -> {
                return false;
            }
        }
        return true;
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
