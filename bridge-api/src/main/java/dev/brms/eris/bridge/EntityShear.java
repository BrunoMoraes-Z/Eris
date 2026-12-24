// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * A real player or a dispenser is about to shear an entity, fired on the main thread before the
 * entity is touched (ADR-043; Bukkit {@code PlayerShearEntityEvent} and {@code
 * BlockShearEntityEvent}). Exactly one of {@link #player()} and {@link #dispenser()} is present.
 * Mod entities that use NeoForge's shearing interface are included. A cancel leaves the entity and
 * the shears alone.
 *
 * <p>Not {@link Vetoable}: no NeoForge event exists. Main-thread confined: a handler must not
 * retain the instance.
 */
public final class EntityShear {

    private final Optional<PlayerBridge> player;
    private final Optional<BlockRef> dispenser;
    private final EntityBridge entity;
    private final boolean offHand;
    private final Supplier<ItemSnapshot> toolReader;
    private final Supplier<List<ItemSnapshot>> dropsReader;
    private ItemSnapshot tool;
    private List<ItemSnapshot> drops;
    private boolean dropsEdited;
    private boolean cancelled;

    private EntityShear(
            Optional<PlayerBridge> player,
            Optional<BlockRef> dispenser,
            EntityBridge entity,
            boolean offHand,
            Supplier<ItemSnapshot> tool,
            Supplier<List<ItemSnapshot>> drops) {
        this.player = player;
        this.dispenser = dispenser;
        this.entity = Objects.requireNonNull(entity, "entity");
        this.offHand = offHand;
        this.toolReader = Objects.requireNonNull(tool, "tool");
        this.dropsReader = Objects.requireNonNull(drops, "drops");
    }

    /** A player shears; both readers are called at most once, on the main thread. */
    public static EntityShear byPlayer(
            PlayerBridge player,
            EntityBridge entity,
            boolean offHand,
            Supplier<ItemSnapshot> tool,
            Supplier<List<ItemSnapshot>> drops) {
        return new EntityShear(Optional.of(player), Optional.empty(), entity, offHand, tool, drops);
    }

    /** A dispenser shears; both readers are called at most once, on the main thread. */
    public static EntityShear byDispenser(
            BlockRef dispenser,
            EntityBridge entity,
            Supplier<ItemSnapshot> tool,
            Supplier<List<ItemSnapshot>> drops) {
        return new EntityShear(
                Optional.empty(), Optional.of(dispenser), entity, false, tool, drops);
    }

    public Optional<PlayerBridge> player() {
        return player;
    }

    public Optional<BlockRef> dispenser() {
        return dispenser;
    }

    public EntityBridge entity() {
        return entity;
    }

    /** Whether the player holds the shears in the off hand; false for a dispenser. */
    public boolean offHand() {
        return offHand;
    }

    /** The shears, read-only. */
    public ItemSnapshot tool() {
        if (tool == null) {
            tool = toolReader.get();
        }
        return tool;
    }

    /**
     * What is expected to drop, or the list a handler set. NeoForge only knows the drops once the
     * entity is sheared, so this is a forecast: right in kind for the game's own entities, though a
     * random amount may differ, and empty for a mod's entity.
     */
    public List<ItemSnapshot> drops() {
        if (drops == null) {
            drops = List.copyOf(dropsReader.get());
        }
        return drops;
    }

    /** Drops exactly these stacks instead of everything the entity gives. */
    public void drops(List<ItemSnapshot> drops) {
        this.drops = List.copyOf(drops);
        this.dropsEdited = true;
    }

    /** Whether {@link #drops(List)} was called; if not, the game's own drops fall. */
    public boolean dropsEdited() {
        return dropsEdited;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
