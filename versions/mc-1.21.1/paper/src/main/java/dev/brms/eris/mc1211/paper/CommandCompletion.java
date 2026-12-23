// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.CommandCompletionRequest;
import dev.brms.eris.bridge.CommandSenderBridge;
import dev.brms.eris.plugin.boundary.FailureBoundary;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.command.Command;
import org.bukkit.command.CommandException;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.server.TabCompleteEvent;

/**
 * Argument completion of one plugin command (ADR-041 section 3), shared by the three command
 * handlers. It follows the suggestion provider of Paper's {@code BukkitCommandNode}: the
 * four-argument {@link Command#tabComplete}, then {@link TabCompleteEvent} for a player.
 *
 * <p>A failing completer does not count against the plugin's boundary: completion runs on every
 * keystroke, so counting would let any player disable a plugin by typing into a broken completer.
 * Eris's own log text never contains what was typed.
 */
final class CommandCompletion {

    /** The line Paper sends when a completer throws. */
    static final String ERROR_MESSAGE =
            "An internal error occurred while attempting to tab-complete this command";

    private CommandCompletion() {}

    /**
     * @param boundary the boundary of the plugin that owns the command, or null for none
     */
    static List<String> complete(
            ErisServer server,
            Command command,
            FailureBoundary boundary,
            CommandSenderBridge from,
            CommandCompletionRequest request) {
        CommandSender sender = server.objects().sender(from);
        Location location = server.objects().location(request.position());
        Answer answer = new Answer();
        if (boundary == null) {
            answer.completions = ask(server, command, null, sender, request, location);
        } else if (!boundary.guarded(
                "tab completion /" + request.label(),
                () ->
                        answer.completions =
                                ask(server, command, boundary, sender, request, location))) {
            return List.of(); // tripped or retired: the plugin's code does not run any more
        }
        ErisPluginManager manager = server.erisPluginManager();
        if (!(sender instanceof Player) || !manager.hasListeners(TabCompleteEvent.class)) {
            return answer.completions;
        }
        // The list goes to the event as the completer returned it, as on Paper.
        TabCompleteEvent event =
                new TabCompleteEvent(sender, request.buffer(), answer.completions, true, location);
        manager.callEvent(event);
        return event.isCancelled() ? List.of() : event.getCompletions();
    }

    private static final class Answer {
        private List<String> completions;
    }

    @SuppressWarnings("deprecation") // ChatColor: Paper's line, sent as Paper sends it
    private static List<String> ask(
            ErisServer server,
            Command command,
            FailureBoundary boundary,
            CommandSender sender,
            CommandCompletionRequest request,
            Location location) {
        try {
            List<String> completions =
                    command.tabComplete(sender, request.label(), request.args(), location.clone());
            return completions == null ? new ArrayList<>() : completions;
        } catch (Throwable e) {
            // Every Throwable (ADR-041): a StackOverflowError of a recursive completer is a
            // VirtualMachineError, and letting it out would count against the plugin.
            sender.sendMessage(ChatColor.RED + ERROR_MESSAGE);
            server.getLogger()
                    .log(
                            Level.SEVERE,
                            "Exception when "
                                    + sender.getName()
                                    + " attempted to tab complete /"
                                    + request.label()
                                    + (boundary == null ? "" : " of " + boundary.plugin()),
                            loggable(e));
            return new ArrayList<>();
        }
    }

    /**
     * Bukkit's {@code PluginCommand} wraps what its completer throws in a {@link CommandException}
     * whose message repeats the typed line, which may hold a password: the cause is logged.
     */
    private static Throwable loggable(Throwable thrown) {
        return thrown instanceof CommandException && thrown.getCause() != null
                ? thrown.getCause()
                : thrown;
    }
}
