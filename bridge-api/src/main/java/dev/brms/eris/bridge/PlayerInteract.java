// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * A player used or clicked something, fired on the main thread before the game acts. It carries the
 * two outcomes Bukkit's {@code PlayerInteractEvent} has: whether the clicked block reacts ({@code
 * useBlock}, false means {@code useInteractedBlock = DENY}) and whether the held item acts ({@code
 * useItem}). The platform maps them to NeoForge's {@code RightClickBlock}/{@code
 * LeftClickBlock}/{@code RightClickItem} outcomes; a cancel with both false leaves the block and
 * the item untouched and the client is resynced. Fired for real players only (ADR-016's safe
 * default). Instances are confined to the main thread.
 */
public final class PlayerInteract {

    /** What the player did. */
    public enum Kind {
        LEFT_CLICK_BLOCK,
        RIGHT_CLICK_BLOCK,
        RIGHT_CLICK_AIR
    }

    private final PlayerBridge player;
    private final Kind kind;
    private final String worldKey;
    private final int x;
    private final int y;
    private final int z;
    private final String face;
    private final boolean offHand;
    private final ItemSnapshot item;
    private boolean useBlock = true;
    private boolean useItem = true;

    public PlayerInteract(
            PlayerBridge player,
            Kind kind,
            String worldKey,
            int x,
            int y,
            int z,
            String face,
            boolean offHand,
            ItemSnapshot item) {
        this.player = player;
        this.kind = kind;
        this.worldKey = worldKey;
        this.x = x;
        this.y = y;
        this.z = z;
        this.face = face;
        this.offHand = offHand;
        this.item = item;
    }

    public PlayerBridge player() {
        return player;
    }

    public Kind kind() {
        return kind;
    }

    /** The world key; the block fields are meaningless for {@link Kind#RIGHT_CLICK_AIR}. */
    public String worldKey() {
        return worldKey;
    }

    public int x() {
        return x;
    }

    public int y() {
        return y;
    }

    public int z() {
        return z;
    }

    /** The clicked face as a lower-case direction name ({@code up}, {@code north}, ...). */
    public String face() {
        return face;
    }

    public boolean offHand() {
        return offHand;
    }

    /** The item in the used hand; the empty snapshot for an empty hand. */
    public ItemSnapshot item() {
        return item;
    }

    public boolean useBlock() {
        return useBlock;
    }

    public void useBlock(boolean useBlock) {
        this.useBlock = useBlock;
    }

    public boolean useItem() {
        return useItem;
    }

    public void useItem(boolean useItem) {
        this.useItem = useItem;
    }
}
