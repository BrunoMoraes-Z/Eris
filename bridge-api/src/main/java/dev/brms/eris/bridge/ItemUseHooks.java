// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * Hook points of what a player does with items (ADR-071), reached through {@link
 * PlayerHooks#items()}. All fire on the server thread. Each is subscribed only while a plugin
 * listens to a matching Bukkit event.
 */
public interface ItemUseHooks {

    /** The hands are swapped. */
    @AnyThread
    default HookPoint<SwapHands> swapHands() {
        return HookPoint.none();
    }

    /** A block is picked. */
    @AnyThread
    default HookPoint<PickItem> pickItem() {
        return HookPoint.none();
    }

    /** Armour changed. */
    @AnyThread
    default HookPoint<ArmorChange> armorChange() {
        return HookPoint.none();
    }

    /** An armour stand is used. */
    @AnyThread
    default HookPoint<ArmorStandManipulate> armorStand() {
        return HookPoint.none();
    }

    /** An item frame changes. */
    @AnyThread
    default HookPoint<ItemFrameChange> frame() {
        return HookPoint.none();
    }

    /** A flower pot changes. */
    @AnyThread
    default HookPoint<FlowerPot> flowerPot() {
        return HookPoint.none();
    }

    /** A book goes on a lectern. */
    @AnyThread
    default HookPoint<LecternInsert> lecternInsert() {
        return HookPoint.none();
    }

    /** A page is turned. */
    @AnyThread
    default HookPoint<LecternPage> lecternPage() {
        return HookPoint.none();
    }

    /** A book is saved or signed. */
    @AnyThread
    default HookPoint<BookEdit> editBook() {
        return HookPoint.none();
    }

    /** An item loses durability. Busy. */
    @AnyThread
    default HookPoint<ItemDamage> itemDamage() {
        return HookPoint.none();
    }

    /** An item broke. */
    @AnyThread
    default HookPoint<ItemBreak> itemBreak() {
        return HookPoint.none();
    }

    /** A cooldown starts. */
    @AnyThread
    default HookPoint<ItemCooldown> cooldown() {
        return HookPoint.none();
    }

    /** A shield is disabled. */
    @AnyThread
    default HookPoint<ShieldDisable> shieldDisable() {
        return HookPoint.none();
    }

    /** A riptide launch. */
    @AnyThread
    default HookPoint<Riptide> riptide() {
        return HookPoint.none();
    }

    /** A projectile is launched from an item. */
    @AnyThread
    default HookPoint<ProjectileLaunch> launch() {
        return HookPoint.none();
    }

    /** An arrow is chosen. */
    @AnyThread
    default HookPoint<ReadyArrow> readyArrow() {
        return HookPoint.none();
    }

    /** A crossbow is loaded. */
    @AnyThread
    default HookPoint<CrossbowLoad> loadCrossbow() {
        return HookPoint.none();
    }

    /** An entity is caught in a bucket. */
    @AnyThread
    default HookPoint<BucketEntity> bucketEntity() {
        return HookPoint.none();
    }

    /** A block is harvested. */
    @AnyThread
    default HookPoint<BlockHarvest> harvest() {
        return HookPoint.none();
    }

    /** A block is sheared. */
    @AnyThread
    default HookPoint<BlockShear> shearBlock() {
        return HookPoint.none();
    }

    /** An entity is named. */
    @AnyThread
    default HookPoint<EntityNaming> nameEntity() {
        return HookPoint.none();
    }

    /** An entity is placed. */
    @AnyThread
    default HookPoint<EntityPlacement> placeEntity() {
        return HookPoint.none();
    }

    /** The instance without any event. */
    @AnyThread
    static ItemUseHooks none() {
        return new ItemUseHooks() {};
    }
}
