// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.MachineIdentity;
import dev.brms.eris.bridge.PlayerBridge;
import org.bukkit.permissions.Permission;

/**
 * The sender of a plugin command that a mod machine runs (ADR-040 section 6, item 4): the machine
 * object, made for that command, with the operator status of the machine's own UUID. It is operator
 * while that UUID is on the operator list, asked at each call, and holds a node by the node's
 * default for that status. No permission provider and no attachment is asked. The object that
 * protection plugins get in events is not this one and holds nothing.
 */
@SuppressWarnings("unchecked") // erased stubs, inherited
@org.bukkit.configuration.serialization.SerializableAs("Player")
final class ErisMachineSender extends ErisMachinePlayer {

    private final ErisServer server;
    private final PlayerBridge bridge;

    ErisMachineSender(ErisServer server, PlayerBridge bridge, MachineIdentity identity) {
        super(server, bridge, identity);
        this.server = server;
        this.bridge = bridge;
    }

    /** The machine object behind it, for a command it dispatches. */
    PlayerBridge bridge() {
        return bridge;
    }

    @Override
    public boolean isOp() {
        return server.permissions().isOperator(getUniqueId());
    }

    @Override
    public boolean hasPermission(String name) {
        return server.permissions().byDefault(isOp(), name);
    }

    @Override
    public boolean hasPermission(Permission perm) {
        return server.permissions().byDefault(isOp(), perm);
    }
}
