// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;
import java.util.Optional;

/**
 * An entity is about to catch fire (ADR-050). Bukkit: {@code EntityCombustEvent}, or its {@code
 * ByBlock} or {@code ByEntity} form by {@link #source()}. A cancel keeps the entity as it was.
 *
 * <p>Main-thread confined: a handler must not retain the instance.
 */
public final class EntityCombust {

    /** Which of Bukkit's three event classes this is. */
    public enum Source {
        PLAIN,
        BLOCK,
        ENTITY
    }

    private final EntityBridge entity;
    private final Source source;
    private final Optional<BlockRef> block;
    private final Optional<EntityBridge> combuster;
    private float seconds;
    private boolean cancelled;

    private EntityCombust(
            EntityBridge entity,
            Source source,
            Optional<BlockRef> block,
            Optional<EntityBridge> combuster,
            float seconds) {
        this.entity = Objects.requireNonNull(entity, "entity");
        this.source = source;
        this.block = block;
        this.combuster = combuster;
        this.seconds = seconds;
    }

    public static EntityCombust plain(EntityBridge entity, float seconds) {
        return new EntityCombust(entity, Source.PLAIN, Optional.empty(), Optional.empty(), seconds);
    }

    /** Fire or lava; the block is empty when lava was not found at the entity's feet. */
    public static EntityCombust byBlock(
            EntityBridge entity, Optional<BlockRef> block, float seconds) {
        return new EntityCombust(entity, Source.BLOCK, block, Optional.empty(), seconds);
    }

    public static EntityCombust byEntity(
            EntityBridge entity, EntityBridge combuster, float seconds) {
        return new EntityCombust(
                entity, Source.ENTITY, Optional.empty(), Optional.of(combuster), seconds);
    }

    public EntityBridge entity() {
        return entity;
    }

    public Source source() {
        return source;
    }

    /** Only for {@link Source#BLOCK}. */
    public Optional<BlockRef> block() {
        return block;
    }

    /** Present for {@link Source#ENTITY} only. */
    public Optional<EntityBridge> combuster() {
        return combuster;
    }

    /** How long the entity burns. */
    public float seconds() {
        return seconds;
    }

    public void seconds(float seconds) {
        this.seconds = seconds;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
