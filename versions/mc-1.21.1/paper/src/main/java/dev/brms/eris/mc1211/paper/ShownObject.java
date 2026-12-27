// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.ItemSnapshot;
import java.util.Optional;

/**
 * What the binding knows about one game stack object that a pickup event showed: Paper hands out a
 * mirror of the object, so a view a plugin keeps reads what became of it. While the event runs the
 * value is the binding's own. Afterwards an object that is still the entity's stack {@linkplain
 * #follow follows} the entity; one that was replaced, or whose entity is gone, keeps the last
 * value.
 */
final class ShownObject {

    private final ErisServer server;
    private final EntityBridge entity;
    private volatile ItemSnapshot value;
    private volatile boolean follows;

    ShownObject(ErisServer server, EntityBridge entity, ItemSnapshot value) {
        this.server = server;
        this.entity = entity;
        this.value = value;
    }

    EntityBridge entity() {
        return entity;
    }

    ItemSnapshot read() {
        if (follows && server.isPrimaryThread()) {
            Optional<ItemSnapshot> now = server.bridge().items().entityItem(entity);
            now.ifPresent(stack -> {
                // The game's emptied stack reads as air; the object keeps its item, as Paper's
                // does, so that a count brings it back.
                if (!stack.isEmpty() || value.count() > 0) {
                    value = stack;
                }
            });
        }
        return value;
    }

    void write(ItemSnapshot stack) {
        value = stack;
        if (follows
                && server.isPrimaryThread()
                && server.bridge().items().entityItem(entity).isPresent()) {
            server.bridge().items().setEntityItem(entity, stack);
        }
    }

    /** From now on the object is the entity's stack. */
    void follow() {
        follows = true;
    }

    /** Another stack is about to take its place on the entity: it keeps what it has now. */
    void leave() {
        read();
        follows = false;
    }

    ShownObject copy() {
        return new ShownObject(server, entity, read());
    }
}
