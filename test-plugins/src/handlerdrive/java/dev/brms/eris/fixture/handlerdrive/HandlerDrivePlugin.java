// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.handlerdrive;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.plugin.RegisteredListener;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * ADR-042: registers listeners on a custom event, then edits and reads its {@code HandlerList} and
 * prints what each step shows. Every line starts with {@code handlers: } and names its step, so
 * that Paper and Eris can be compared line by line.
 */
public final class HandlerDrivePlugin extends JavaPlugin {

    /** A cancellable event of this plugin, so that no game event is involved. */
    public static class Probe extends Event implements Cancellable {
        private static final HandlerList HANDLERS = new HandlerList();
        private boolean cancelled;

        @Override
        public boolean isCancelled() {
            return cancelled;
        }

        @Override
        public void setCancelled(boolean cancel) {
            cancelled = cancel;
        }

        @Override
        public HandlerList getHandlers() {
            return HANDLERS;
        }

        public static HandlerList getHandlerList() {
            return HANDLERS;
        }
    }

    /** Shares the handler list of {@link Probe}. */
    public static final class LoudProbe extends Probe {}

    private final List<String> ran = new ArrayList<>();

    private final class Early implements Listener {
        @EventHandler(priority = EventPriority.LOW)
        public void on(Probe event) {
            ran.add("early");
        }
    }

    private final class Late implements Listener {
        @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
        public void on(Probe event) {
            ran.add("late");
        }
    }

    @Override
    public void onEnable() {
        getLogger().info("handlers: enabled");
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        Listener early = new Early();
        Listener late = new Late();
        // Registered in the order opposite to their priorities.
        getServer().getPluginManager().registerEvents(late, this);
        getServer().getPluginManager().registerEvents(early, this);

        report("registered-list", describe(Probe.getHandlerList().getRegisteredListeners()));
        report(
                "registered-plugin",
                describe(
                        HandlerList.getRegisteredListeners(this)
                                .toArray(new RegisteredListener[0])));
        report("fire", fire(false));
        report("fire-cancelled", fire(true));

        HandlerList.unregisterAll(early);
        report("after-listener", describe(Probe.getHandlerList().getRegisteredListeners()));
        report("fire-after-listener", fire(false));

        HandlerList.unregisterAll(this);
        report("after-plugin", describe(Probe.getHandlerList().getRegisteredListeners()));
        report(
                "plugin-after-plugin",
                String.valueOf(HandlerList.getRegisteredListeners(this).size()));
        report("fire-after-plugin", fire(false));

        RegisteredListener byHand =
                new RegisteredListener(
                        new Listener() {},
                        (listener, event) -> ran.add("hand"),
                        EventPriority.NORMAL,
                        this,
                        true);
        Probe.getHandlerList().register(byHand);
        report("by-hand", describe(Probe.getHandlerList().getRegisteredListeners()));
        report("fire-by-hand", fire(false));
        report("fire-by-hand-cancelled", fire(true));
        report("any", String.valueOf(anyRegistration()));
        report("duplicate", duplicate(byHand));
        Probe.getHandlerList().unregister(byHand);
        report("fire-after-unregister", fire(false));
        Probe.getHandlerList().register(byHand);
        HandlerList.unregisterAll();
        report("fire-after-all", fire(false));
        report("any-after-all", String.valueOf(anyRegistration()));
        sharedList();
        report("done", "yes");
        return true;
    }

    /** {@code registerEvent} for one class of a shared list: what the executor is handed. */
    private void sharedList() {
        List<String> got = new ArrayList<>();
        getServer()
                .getPluginManager()
                .registerEvent(
                        LoudProbe.class,
                        new Listener() {},
                        EventPriority.NORMAL,
                        (listener, event) -> got.add(event.getClass().getSimpleName()),
                        this);
        report("shared-list", "base=" + describe(Probe.getHandlerList().getRegisteredListeners()));
        getServer().getPluginManager().callEvent(new Probe());
        getServer().getPluginManager().callEvent(new LoudProbe());
        report("shared-fire", "got=" + got);
        HandlerList.unregisterAll(this);
    }

    private String fire(boolean cancelled) {
        ran.clear();
        Probe event = new Probe();
        event.setCancelled(cancelled);
        getServer().getPluginManager().callEvent(event);
        return "ran=" + ran;
    }

    private static boolean anyRegistration() {
        return HandlerList.getHandlerLists().stream()
                .anyMatch(list -> list.getRegisteredListeners().length > 0);
    }

    private static String duplicate(RegisteredListener registered) {
        try {
            Probe.getHandlerList().register(registered);
            return "accepted";
        } catch (IllegalStateException refused) {
            return "refused";
        }
    }

    private static String describe(RegisteredListener[] registrations) {
        return "size="
                + registrations.length
                + " order="
                + Arrays.stream(registrations)
                        .map(r -> r.getPriority() + (r.isIgnoringCancelled() ? "/ignore" : ""))
                        .collect(Collectors.joining(","));
    }

    private void report(String step, String result) {
        getLogger().info("handlers: " + step + " " + result);
    }
}
