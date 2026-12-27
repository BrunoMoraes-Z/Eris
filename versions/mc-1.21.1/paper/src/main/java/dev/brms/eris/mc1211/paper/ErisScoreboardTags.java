// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.EntityBridge;
import java.util.AbstractSet;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;

/**
 * The answer of {@code getScoreboardTags}: Paper gives the entity's live set, so this one reads and
 * writes through the bridge. The bridge only answers on the server thread; elsewhere a call waits
 * for the next tick.
 */
final class ErisScoreboardTags extends AbstractSet<String> {

    private final ErisServer server;
    private final EntityBridge bridge;

    ErisScoreboardTags(ErisServer server, EntityBridge bridge) {
        this.server = server;
        this.bridge = bridge;
    }

    private List<String> snapshot() {
        return server.readOnMainThread(
                "entity scoreboard tags", () -> new ArrayList<>(bridge.scoreboardTags()));
    }

    @Override
    public boolean add(String tag) {
        Objects.requireNonNull(tag, "tag");
        return server.writeOnMainThread(
                "entity scoreboard tag", () -> bridge.addScoreboardTag(tag));
    }

    @Override
    public boolean remove(Object tag) {
        return tag instanceof String text
                && server.writeOnMainThread(
                        "entity scoreboard tag", () -> bridge.removeScoreboardTag(text));
    }

    @Override
    public boolean contains(Object tag) {
        return snapshot().contains(tag);
    }

    @Override
    public int size() {
        return snapshot().size();
    }

    @Override
    public Iterator<String> iterator() {
        Iterator<String> tags = snapshot().iterator();
        return new Iterator<>() {
            private String last;

            @Override
            public boolean hasNext() {
                return tags.hasNext();
            }

            @Override
            public String next() {
                last = tags.next();
                return last;
            }

            @Override
            public void remove() {
                if (last == null) {
                    throw new IllegalStateException();
                }
                ErisScoreboardTags.this.remove(last);
                last = null;
            }
        };
    }
}
