// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Optional;

/**
 * A player used or clicked something, fired on the main thread before the game acts. It carries the
 * two outcomes Bukkit's {@code PlayerInteractEvent} has: whether the clicked block reacts ({@code
 * useBlock}, false means {@code useInteractedBlock = DENY}) and whether the held item acts ({@code
 * useItem}). The platform maps them to NeoForge's {@code RightClickBlock}/{@code
 * LeftClickBlock}/{@code RightClickItem} outcomes; a cancel with both false leaves the block and
 * the item untouched and the client is resynced. Fired for real players only (ADR-016's safe
 * default). Main-thread confined: a handler must not retain the instance.
 */
public final class PlayerInteract implements Vetoable {

    /** What the player did. */
    public enum Kind {
        LEFT_CLICK_BLOCK,
        RIGHT_CLICK_BLOCK,
        RIGHT_CLICK_AIR
    }

    private final PlayerBridge player;
    private final Kind kind;
    private final String worldKey;
    private final Optional<BlockCoord> block;
    private final Optional<BlockSide> face;
    private final boolean offHand;
    private final ItemSnapshot item;
    private final boolean vetoed;
    private boolean useBlock = true;
    private boolean useItem = true;

    public PlayerInteract(
            PlayerBridge player,
            Kind kind,
            String worldKey,
            Optional<BlockCoord> block,
            Optional<BlockSide> face,
            boolean offHand,
            ItemSnapshot item,
            boolean vetoed) {
        this.player = player;
        this.kind = kind;
        this.worldKey = worldKey;
        this.block = block;
        this.face = face;
        this.offHand = offHand;
        this.item = item;
        this.vetoed = vetoed;
    }

    /** Creates the payload for an event no mod cancelled ({@code vetoed = false}). */
    public PlayerInteract(
            PlayerBridge player,
            Kind kind,
            String worldKey,
            Optional<BlockCoord> block,
            Optional<BlockSide> face,
            boolean offHand,
            ItemSnapshot item) {
        this(player, kind, worldKey, block, face, offHand, item, false);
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

    /** The clicked block; empty for {@link Kind#RIGHT_CLICK_AIR}. */
    public Optional<BlockCoord> block() {
        return block;
    }

    /** The clicked face; empty for {@link Kind#RIGHT_CLICK_AIR}. */
    public Optional<BlockSide> face() {
        return face;
    }

    public boolean offHand() {
        return offHand;
    }

    /** The item in the used hand; the empty snapshot for an empty hand. */
    public ItemSnapshot item() {
        return item;
    }

    /**
     * Whether a mod cancelled the NeoForge event before the bridge ran (ADR-028). It mirrors the
     * event's cancel flag only: a {@code useBlock}/{@code useItem} DENY a mod wrote stays as it is
     * and does not make a payload vetoed. When true the platform applies nothing from the plugins.
     * Unlike the other payloads there is no {@code cancelled} field here: the binding derives the
     * Bukkit event's cancel state from this flag.
     */
    @Override
    public boolean vetoed() {
        return vetoed;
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
