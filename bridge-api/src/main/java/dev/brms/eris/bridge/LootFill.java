// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** A loot table is about to fill a container (ADR-070). Cancelled: it stays empty. */
public final class LootFill {

    private final WorldBridge world;
    private final String tableKey;
    private final Optional<InventoryBridge> container;
    private final Optional<EntityBridge> entity;
    private final Optional<EntityBridge> killer;
    private final LocationRecord at;
    private final float luck;
    private final List<ItemSnapshot> items;
    private final boolean plugin;
    private boolean cancelled;

    public LootFill(
            WorldBridge world,
            String tableKey,
            Optional<InventoryBridge> container,
            Optional<EntityBridge> entity,
            Optional<EntityBridge> killer,
            LocationRecord at,
            float luck,
            List<ItemSnapshot> items,
            boolean plugin) {
        this.world = Objects.requireNonNull(world, "world");
        this.tableKey = Objects.requireNonNull(tableKey, "tableKey");
        this.container = Objects.requireNonNull(container, "container");
        this.entity = Objects.requireNonNull(entity, "entity");
        this.killer = Objects.requireNonNull(killer, "killer");
        this.at = Objects.requireNonNull(at, "at");
        this.luck = luck;
        this.items = new ArrayList<>(items);
        this.plugin = plugin;
    }

    public WorldBridge world() {
        return world;
    }

    public String tableKey() {
        return tableKey;
    }

    public Optional<InventoryBridge> container() {
        return container;
    }

    public Optional<EntityBridge> entity() {
        return entity;
    }

    public Optional<EntityBridge> killer() {
        return killer;
    }

    public LocationRecord at() {
        return at;
    }

    public float luck() {
        return luck;
    }

    /** The generated items; writable through the list itself. */
    public List<ItemSnapshot> items() {
        return items;
    }

    /** Whether a plugin asked for the loot. */
    public boolean plugin() {
        return plugin;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
