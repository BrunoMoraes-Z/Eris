// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import com.destroystokyo.paper.event.server.ServerExceptionEvent;
import com.destroystokyo.paper.exception.ServerCommandException;
import com.destroystokyo.paper.exception.ServerEventException;
import com.destroystokyo.paper.exception.ServerException;
import com.destroystokyo.paper.exception.ServerPluginEnableDisableException;
import com.destroystokyo.paper.exception.ServerSchedulerException;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.event.Event;
import org.bukkit.plugin.AuthorNagException;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.RegisteredListener;
import org.bukkit.scheduler.BukkitTask;

/**
 * {@code ServerExceptionEvent} (ADR-070): what Paper reports from its event, scheduler, command and
 * enable and disable paths, reported from the same places here. The failure itself is still logged
 * and counted by the plugin's boundary. A failing listener of this event is only logged.
 */
final class ServerExceptions {

    private final ErisPluginManager manager;
    private final Logger logger;
    private final ThreadLocal<Boolean> reporting = new ThreadLocal<>();

    ServerExceptions(ErisPluginManager manager, Logger logger) {
        this.manager = manager;
        this.logger = logger;
    }

    /** A handler threw while {@code event} was delivered to {@code registration}. */
    void eventFailed(RegisteredListener registration, Event event, Throwable thrown) {
        // As PaperEventManager: a failure of the event itself is not reported again.
        if (event instanceof ServerExceptionEvent || thrown instanceof AuthorNagException) {
            return;
        }
        report(() ->
                new ServerEventException(
                        "Could not pass event "
                                + event.getEventName()
                                + " to "
                                + registration.getPlugin().getPluginMeta().getDisplayName(),
                        thrown,
                        registration.getPlugin(),
                        registration.getListener(),
                        event));
    }

    /** A task that runs on the server thread threw; Paper reports none of the asynchronous ones. */
    void taskFailed(BukkitTask task, Throwable thrown) {
        report(() ->
                new ServerSchedulerException(
                        "Task #"
                                + task.getTaskId()
                                + " for "
                                + task.getOwner().getPluginMeta().getDisplayName()
                                + " generated an exception",
                        thrown,
                        task));
    }

    /** A command the console typed threw; {@code line} is the label followed by the arguments. */
    void commandFailed(Command command, CommandSender sender, String[] line, Throwable thrown) {
        report(() -> new ServerCommandException(thrown, command, sender, line));
    }

    void enableFailed(Plugin plugin, String doing, Throwable thrown) {
        report(() ->
                new ServerPluginEnableDisableException(
                        "Error occurred while "
                                + doing
                                + " "
                                + plugin.getPluginMeta().getDisplayName()
                                + " (Is it up to date?)",
                        thrown,
                        plugin));
    }

    private void report(Supplier<ServerException> exception) {
        if (!manager.hasListeners(ServerExceptionEvent.class) || reporting.get() != null) {
            return;
        }
        reporting.set(Boolean.TRUE);
        try {
            manager.callEvent(new ServerExceptionEvent(exception.get()));
        } catch (Throwable t) {
            logger.log(Level.SEVERE, "Could not report a plugin failure", t);
        } finally {
            reporting.remove();
        }
    }
}
