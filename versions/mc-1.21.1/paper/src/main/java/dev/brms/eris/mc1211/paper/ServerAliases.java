// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.CommandCompletionRequest;
import dev.brms.eris.bridge.CommandHandler;
import dev.brms.eris.bridge.CommandSenderBridge;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.meta.config.ErisConfigDefaults;
import dev.brms.eris.meta.config.ErisConfigFile;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.bukkit.command.Command;
import org.bukkit.command.FormattedCommandAlias;

/**
 * The command aliases of {@code [commands.aliases]} in {@code eris.toml}, Paper's {@code
 * commands.yml} (ADR-032 Amendment A.6).
 *
 * <p>Paper's {@code SimpleCommandMap#registerServerAliases} (javap on paper-api 1.21.1 and on
 * {@code CraftServer.getCommandAliases}) rejects a name with a space, resolves the first word of
 * every target through {@code getCommand} and skips the alias with a warning when one is unknown,
 * removes an alias with no target, and otherwise puts a {@link FormattedCommandAlias} into the
 * known commands without looking at what that label already held. Eris keeps those rules and adds
 * ADR-023: an alias never replaces another plugin's command (the alias is skipped with one
 * warning), except that the built-in {@code /version} and {@code /plugins} give way to an alias as
 * on Paper, and the label is also offered to the game through the command bridge, where the
 * platform applies {@code plugin-overrides-vanilla} and {@code plugin-overrides-mod}.
 */
final class ServerAliases {

    private final ErisServer server;
    private final ServerSettings settings;
    private final Logger logger;
    private final Map<String, FormattedCommandAlias> registered = new LinkedHashMap<>();
    private final List<Subscription> subscriptions = new ArrayList<>();

    ServerAliases(ErisServer server, ServerSettings settings, Logger logger) {
        this.server = server;
        this.settings = settings;
        this.logger = logger;
    }

    /** The table as {@code Server#getCommandAliases} returns it. */
    Map<String, String[]> aliases() {
        return aliases(settings.config());
    }

    static Map<String, String[]> aliases(ErisConfigFile config) {
        Map<String, String[]> out = new LinkedHashMap<>();
        String table = ErisConfigDefaults.COMMANDS_ALIASES;
        if (!config.tableLines().containsKey(table)) {
            // A missing table means the default; an empty table means the owner removed them all.
            out.put(
                    ErisConfigDefaults.DEFAULT_ALIAS,
                    ErisConfigDefaults.DEFAULT_ALIAS_TARGETS.toArray(String[]::new));
            return out;
        }
        for (ErisConfigFile.Entry entry : config.entries()) {
            if (!entry.table().equals(table)) {
                continue;
            }
            Optional<List<String>> list = Optional.empty();
            try {
                list = config.getStringList(table, entry.key());
            } catch (ErisConfigFile.TypeMismatch notAList) {
                // A single string is accepted too, as Paper accepts a scalar.
            }
            if (list.isPresent()) {
                out.put(entry.key(), list.get().toArray(String[]::new));
                continue;
            }
            Optional<String> single = Optional.empty();
            try {
                single = config.getString(table, entry.key());
            } catch (ErisConfigFile.TypeMismatch notAString) {
                // Falls through to the warning below.
            }
            if (single.isPresent()) {
                out.put(entry.key(), new String[] {single.get()});
            }
        }
        return out;
    }

    /** Registers the aliases of the file; call after the POSTWORLD plugins are enabled. */
    synchronized void register() {
        unregister();
        for (Map.Entry<String, String[]> entry : aliases().entrySet()) {
            register(entry.getKey(), entry.getValue());
        }
    }

    /**
     * {@code Server#reloadCommandAliases}: forgets the aliases it registered and reads them again.
     */
    synchronized boolean reload() {
        settings.invalidate();
        register();
        return true;
    }

    /** Removes every alias this class registered. */
    synchronized void unregister() {
        var known = server.simpleCommandMap().rawKnown();
        registered.forEach((label, alias) -> known.remove(label, alias));
        registered.clear();
        subscriptions.forEach(Subscription::close);
        subscriptions.clear();
    }

    private void register(String name, String[] targets) {
        var commandMap = server.simpleCommandMap();
        var known = commandMap.rawKnown();
        if (name.contains(" ")) {
            logger.warning(
                    "Could not register alias " + name + " because it contains illegal characters");
            return;
        }
        List<String> commands = new ArrayList<>();
        StringBuilder missing = new StringBuilder();
        for (String target : targets) {
            String[] words = target.split(" ");
            if (commandMap.getCommand(words[0]) == null) {
                if (missing.length() > 0) {
                    missing.append(", ");
                }
                missing.append(words[0]);
            } else {
                commands.add(target);
            }
        }
        if (missing.length() > 0) {
            logger.warning(
                    "Could not register alias "
                            + name
                            + " because it contains commands that do not exist: "
                            + missing);
            return;
        }
        String label = name.toLowerCase(Locale.ROOT);
        if (commands.isEmpty()) {
            // Paper removes the label; Eris removes only an alias, never another plugin's command.
            Command current = known.get(label);
            if (current instanceof FormattedCommandAlias || commandMap.isBuiltIn(current)) {
                known.remove(label);
                commandMap.syncBuiltIns();
            }
            return;
        }
        Command existing = known.get(label);
        if (existing != null && !commandMap.isBuiltIn(existing)) {
            logger.warning(
                    "Could not register alias "
                            + name
                            + " because the command /"
                            + label
                            + " already exists (a plugin command is never replaced by an alias)");
            return;
        }
        FormattedCommandAlias alias =
                new FormattedCommandAlias(label, commands.toArray(String[]::new));
        known.put(label, alias);
        registered.put(label, alias);
        commandMap.syncBuiltIns(); // before the game is offered the label
        subscriptions.add(
                server.bridge()
                        .commands()
                        .register(
                                label,
                                List.of(),
                                MachineGate.guard(
                                        server,
                                        new CommandHandler() {
                                            @Override
                                            public boolean execute(
                                                    CommandSenderBridge sender,
                                                    String used,
                                                    String[] args) {
                                                try {
                                                    alias.execute(
                                                            server.objects().sender(sender),
                                                            used,
                                                            args);
                                                } catch (RuntimeException failed) {
                                                    logger.log(
                                                            Level.WARNING,
                                                            "Alias /" + used + " failed: " + failed,
                                                            failed);
                                                }
                                                return true;
                                            }

                                            @Override
                                            public boolean testPermissionSilent(
                                                    CommandSenderBridge sender) {
                                                return true;
                                            }

                                            @Override
                                            public List<String> complete(
                                                    CommandSenderBridge sender,
                                                    CommandCompletionRequest request) {
                                                return CommandCompletion.complete(
                                                        server, alias, null, sender, request);
                                            }
                                        })));
    }
}
