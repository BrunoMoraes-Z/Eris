// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import com.destroystokyo.paper.event.brigadier.AsyncPlayerSendSuggestionsEvent;
import com.mojang.brigadier.Message;
import com.mojang.brigadier.context.StringRange;
import com.mojang.brigadier.suggestion.Suggestion;
import com.mojang.brigadier.suggestion.Suggestions;
import dev.brms.eris.bridge.UnknownCommand;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.event.command.UnknownCommandEvent;

/**
 * {@code UnknownCommandEvent} and {@code AsyncPlayerSendSuggestionsEvent} (ADR-070). Each handler
 * writes back only what a plugin changed.
 */
final class CommandEvents {

    private final ErisServer server;
    private final ErisPluginManager manager;

    CommandEvents(ErisServer server, ErisPluginManager manager) {
        this.server = server;
        this.manager = manager;
    }

    void onUnknownCommand(UnknownCommand command) {
        if (!manager.hasListeners(UnknownCommandEvent.class)) {
            return;
        }
        var gson = GsonComponentSerializer.gson();
        String json = command.messageJson();
        Component initial = json == null ? null : gson.deserialize(json);
        UnknownCommandEvent event =
                new UnknownCommandEvent(
                        server.objects().sender(command.sender()), command.line(), initial);
        manager.callEvent(event);
        Component result = event.message();
        if (!Objects.equals(result, initial)) {
            command.messageJson(result == null ? null : gson.serialize(result));
        }
    }

    /** Fires on the thread that is about to send: the server's, or a completion thread. */
    void onSuggestions(dev.brms.eris.bridge.Suggestions request) {
        if (!manager.hasListeners(AsyncPlayerSendSuggestionsEvent.class)) {
            return;
        }
        StringRange range =
                StringRange.between(request.start(), request.start() + request.length());
        List<Suggestion> offered = new ArrayList<>(request.entries().size());
        for (var entry : request.entries()) {
            Message tooltip = entry.tooltipJson() == null ? null : Tooltip.of(entry.tooltipJson());
            offered.add(new Suggestion(range, entry.text(), tooltip));
        }
        // The plugin may change the list in place.
        List<Suggestion> before = List.copyOf(offered);
        AsyncPlayerSendSuggestionsEvent event =
                new AsyncPlayerSendSuggestionsEvent(
                        server.objects().player(request.player()),
                        new Suggestions(range, offered),
                        request.line());
        event.setCancelled(request.cancelled());
        manager.callEvent(event);
        request.cancelled(event.isCancelled());
        Suggestions result = event.getSuggestions();
        if (result == null || result.getRange().equals(range) && result.getList().equals(before)) {
            return;
        }
        request.range(result.getRange().getStart(), result.getRange().getLength());
        var entries = new ArrayList<dev.brms.eris.bridge.Suggestions.Entry>();
        for (Suggestion suggestion : result.getList()) {
            entries.add(
                    new dev.brms.eris.bridge.Suggestions.Entry(
                            suggestion.getText(), jsonOf(suggestion.getTooltip())));
        }
        request.entries().clear();
        request.entries().addAll(entries);
    }

    /** A tooltip as component JSON: the game's own text, or a plugin's message as plain text. */
    private static String jsonOf(Message tooltip) {
        if (tooltip == null) {
            return null;
        }
        return tooltip instanceof Tooltip own
                ? own.json()
                : GsonComponentSerializer.gson().serialize(Component.text(tooltip.getString()));
    }

    /** A tooltip of the game, seen by plugins as a Brigadier {@code Message}. */
    private record Tooltip(String json, String getString) implements Message {

        static Tooltip of(String json) {
            return new Tooltip(
                    json,
                    PlainTextComponentSerializer.plainText()
                            .serialize(GsonComponentSerializer.gson().deserialize(json)));
        }
    }

    /**
     * As Paper: the Brigadier event first, with one plain literal per label, then the Bukkit event
     * with the labels of the start. A label missing from either is hidden.
     */
    void onCommandList(dev.brms.eris.bridge.PlayerCommandList list) {
        boolean tree =
                manager.hasListeners(
                        com.destroystokyo.paper.event.brigadier.AsyncPlayerSendCommandsEvent.class);
        boolean labels = manager.hasListeners(org.bukkit.event.player.PlayerCommandSendEvent.class);
        if (!tree && !labels) {
            return;
        }
        org.bukkit.entity.Player player = server.objects().player(list.player());
        if (tree) {
            var root =
                    new com.mojang.brigadier.tree.RootCommandNode<
                            io.papermc.paper.command.brigadier.CommandSourceStack>();
            for (String label : list.labels()) {
                root.addChild(
                        com.mojang.brigadier.builder.LiteralArgumentBuilder
                                .<io.papermc.paper.command.brigadier.CommandSourceStack>literal(
                                        label)
                                .build());
            }
            // One synchronous call with hasFiredAsync false (ADR-069).
            manager.callEvent(
                    new com.destroystokyo.paper.event.brigadier.AsyncPlayerSendCommandsEvent<>(
                            player, root, false));
            java.util.Set<String> left = new java.util.HashSet<>();
            root.getChildren().forEach(node -> left.add(node.getName()));
            for (String label : list.labels()) {
                if (!left.contains(label)) {
                    list.hide(label);
                }
            }
        }
        if (labels) {
            var event =
                    new org.bukkit.event.player.PlayerCommandSendEvent(
                            player, new java.util.LinkedHashSet<>(list.labels()));
            manager.callEvent(event);
            java.util.Set<String> left = new java.util.HashSet<>(event.getCommands());
            for (String label : list.labels()) {
                if (!left.contains(label)) {
                    list.hide(label);
                }
            }
        }
    }
}
