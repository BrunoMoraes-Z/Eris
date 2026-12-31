// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * A real player is about to fill or empty a bucket in the world or at a cauldron, fired on the main
 * thread before anything changes (ADR-039; Bukkit {@code PlayerBucketFillEvent} and {@code
 * PlayerBucketEmptyEvent}). Mod buckets that use the game's bucket item class are included. A
 * cancel leaves the block and the item alone and the platform resends both to the client. Milking
 * and dispensers do not come through here.
 *
 * <p>Powder snow in or out of a cauldron comes through here too (ADR-071), a deliberate difference
 * from Paper 1.21.1, which raises no bucket event for it: {@link #bucketKey()} or {@link
 * #resultKey()} is then {@code minecraft:powder_snow_bucket}. A cancel of it ends the click, while
 * a cancel of water or lava at a cauldron passes it to the block's default interaction.
 *
 * <p>At a cauldron (ADR-071, track B4) {@link #position()} and {@link #clicked()} are both the
 * cauldron, and this comes before {@link CauldronChange}, which is not fired after a cancel, or
 * when a handler changed the cauldron or the bucket in the hand: that ends the click too. A mod's
 * cauldron interaction is included when it uses the game's bucket helpers.
 *
 * <p>Not {@link Vetoable}: no NeoForge event exists. Main-thread confined: a handler must not
 * retain the instance.
 */
public final class PlayerBucket {

    /** Which way the fluid goes. */
    public enum Kind {
        FILL,
        EMPTY
    }

    private final PlayerBridge player;
    private final Kind kind;
    private final String worldKey;
    private final BlockCoord position;
    private final BlockCoord clicked;
    private final BlockSide face;
    private final String bucketKey;
    private final String resultKey;
    private final boolean offHand;
    private boolean cancelled;

    public PlayerBucket(
            PlayerBridge player,
            Kind kind,
            String worldKey,
            BlockCoord position,
            BlockCoord clicked,
            BlockSide face,
            String bucketKey,
            String resultKey,
            boolean offHand) {
        this.player = player;
        this.kind = kind;
        this.worldKey = worldKey;
        this.position = position;
        this.clicked = clicked;
        this.face = face;
        this.bucketKey = bucketKey;
        this.resultKey = resultKey;
        this.offHand = offHand;
    }

    public PlayerBridge player() {
        return player;
    }

    public Kind kind() {
        return kind;
    }

    public String worldKey() {
        return worldKey;
    }

    /** The block that changes. */
    public BlockCoord position() {
        return position;
    }

    /** The block the player clicked. */
    public BlockCoord clicked() {
        return clicked;
    }

    public BlockSide face() {
        return face;
    }

    /** The item key of the bucket in the hand. */
    public String bucketKey() {
        return bucketKey;
    }

    /**
     * The item key of the bucket that results: {@code minecraft:bucket} for an emptying and the
     * filled bucket for a fill, even where the hand keeps something else (creative mode, a stack of
     * buckets). A prediction: a mod block may answer a pickup with another item, and one without a
     * fluid, or whose fluid has no bucket, gives {@code minecraft:air}. Read-only.
     */
    public String resultKey() {
        return resultKey;
    }

    public boolean offHand() {
        return offHand;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
