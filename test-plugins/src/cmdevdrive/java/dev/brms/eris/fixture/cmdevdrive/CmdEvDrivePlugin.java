// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.cmdevdrive;

import com.destroystokyo.paper.event.brigadier.AsyncPlayerSendSuggestionsEvent;
import com.destroystokyo.paper.event.server.AsyncTabCompleteEvent;
import com.mojang.brigadier.suggestion.Suggestion;
import com.mojang.brigadier.suggestion.Suggestions;
import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.TranslatableComponent;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.command.UnknownCommandEvent;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Reports {@code UnknownCommandEvent} and the suggestions event, and changes what it is told to.
 */
public final class CmdEvDrivePlugin extends JavaPlugin implements Listener {

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        getCommand("evcmd").setTabCompleter((sender, command, label, args) -> List.of("own"));
        // Only the command list test creates the folder: the listeners below change what is sent.
        if (new java.io.File(getDataFolder(), "commandlist").isFile()) {
            getServer().getPluginManager().registerEvents(new CommandList(), this);
        }
        getLogger().info("cmdev-enabled");
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (command.getName().equals("evdispatch")) {
            for (String line : List.of("nothingdispatched", "swapdispatch a")) {
                boolean ran = Bukkit.dispatchCommand(Bukkit.getConsoleSender(), line);
                getLogger().info("cmdev-dispatched '" + line + "' " + ran);
            }
        }
        return true;
    }

    @EventHandler
    public void onUnknown(UnknownCommandEvent event) {
        Component message = event.message();
        getLogger()
                .info(
                        "cmdev-unknown sender="
                                + event.getSender().getName()
                                + " line='"
                                + event.getCommandLine()
                                + "' colour="
                                + (message == null ? null : message.color())
                                + " message="
                                + (message == null ? null : parts(message)));
        if (event.getCommandLine().contains("hush")) {
            event.message(null);
        } else if (event.getCommandLine().contains("swap")) {
            event.message(Component.text("swapped: " + event.getCommandLine()));
        }
    }

    /**
     * The texts and translation keys of a message, in order. Not the plain serializer: whether it
     * translates the game's keys is not what this compares.
     */
    private static String parts(Component component) {
        StringBuilder out = new StringBuilder();
        if (component instanceof TextComponent text) {
            out.append(text.content().replace('\n', '|'));
        } else if (component instanceof TranslatableComponent translatable) {
            out.append('{').append(translatable.key()).append('}');
        }
        for (Component child : component.children()) {
            out.append(parts(child));
        }
        return out.toString();
    }

    @EventHandler
    public void onAsync(AsyncTabCompleteEvent event) {
        if (event.getBuffer().startsWith("/evanswer ")) {
            event.completions(List.of(AsyncTabCompleteEvent.Completion.completion("answered")));
            event.setHandled(true);
        }
    }

    @EventHandler
    public void onSuggestions(AsyncPlayerSendSuggestionsEvent event) {
        String buffer = event.getBuffer();
        if (!buffer.startsWith("/msg ") && !buffer.startsWith("/ev")) {
            return;
        }
        Suggestions offered = event.getSuggestions();
        getLogger()
                .info(
                        "cmdev-suggest "
                                + event.getPlayer().getName()
                                + " '"
                                + buffer
                                + "' "
                                + offered.getRange().getStart()
                                + "-"
                                + offered.getRange().getEnd()
                                + " "
                                + offered.getList().stream().map(Suggestion::getText).toList()
                                + " cancelled="
                                + event.isCancelled()
                                + " async="
                                + event.isAsynchronous());
        if (buffer.equals("/msg q")) {
            event.setSuggestions(replaced(offered, "made-up"));
            event.setCancelled(false);
        } else if (buffer.equals("/msg E")) {
            event.setCancelled(true);
        } else if (buffer.equals("/msg Er")) {
            event.setSuggestions(replaced(offered, "second", "first"));
        } else if (buffer.startsWith("/evanswer ")) {
            offered.getList().add(new Suggestion(offered.getRange(), "added"));
        }
    }

    private static Suggestions replaced(Suggestions offered, String... texts) {
        List<Suggestion> list = new ArrayList<>();
        for (String text : texts) {
            list.add(new Suggestion(offered.getRange(), text, () -> "tip"));
        }
        return new Suggestions(offered.getRange(), list);
    }

    /** Hides {@code tell} through the Brigadier event and {@code me} through the Bukkit one. */
    private final class CommandList implements Listener {

        @EventHandler
        @SuppressWarnings({"deprecation", "removal", "unchecked"})
        public void onTree(
                com.destroystokyo.paper.event.brigadier.AsyncPlayerSendCommandsEvent<?> event) {
            // What EssentialsX and commodore test for: one call that may change the tree.
            if (event.isAsynchronous() || !event.hasFiredAsync()) {
                var children = event.getCommandNode().getChildren();
                getLogger()
                        .info(
                                "cmdev-commandlist tree help="
                                        + children.stream()
                                                .anyMatch(n -> n.getName().equals("help")));
                children.removeIf(node -> node.getName().equals("tell"));
            }
        }

        @EventHandler
        public void onList(org.bukkit.event.player.PlayerCommandSendEvent event) {
            getLogger()
                    .info(
                            "cmdev-commandlist list player="
                                    + event.getPlayer().getName()
                                    + " help="
                                    + event.getCommands().contains("help")
                                    + " tell="
                                    + event.getCommands().contains("tell")
                                    + " me="
                                    + event.getCommands().contains("me"));
            event.getCommands().remove("me");
            event.getCommands().add("evmadeup");
        }
    }
}
