// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** The reference semantics of {@link CommandBridge}: one map, first registration wins. */
class InMemoryCommandBridgeTest extends CommandBridgeContract {

    private final Map<CommandBridge, Map<String, CommandHandler>> tables =
            new ConcurrentHashMap<>();

    @Override
    CommandBridge create() {
        Map<String, CommandHandler> table = new ConcurrentHashMap<>();
        CommandBridge bridge =
                (name, aliases, handler) -> {
                    List<String> names = new java.util.ArrayList<>();
                    names.add(name);
                    names.addAll(aliases);
                    List<String> got = new java.util.ArrayList<>();
                    for (String each : names) {
                        if (table.putIfAbsent(each, handler) == null) {
                            got.add(each);
                        }
                    }
                    return () -> got.forEach(each -> table.remove(each, handler));
                };
        tables.put(bridge, table);
        return bridge;
    }

    @Override
    CommandHandler dispatchedTo(CommandBridge bridge, String name) {
        return tables.get(bridge).get(name);
    }
}
