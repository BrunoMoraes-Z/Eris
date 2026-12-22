// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import java.util.List;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.SolidBucketItem;
import net.minecraft.world.item.context.UseOnContext;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.common.util.FakePlayer;

/**
 * The item placements of real players that {@code CommonHooks#onPlaceItemIntoWorld} is asking
 * about, innermost first. A frame tells the place hook which hand and stack the game used, which
 * the NeoForge event does not say. Frames exist only while a plugin listens to placements; server
 * thread only.
 */
public final class PlacementFrames {

    /** One placement, from just before its event is posted until the game returns from it. */
    public static final class Frame {
        private final Frame previous;
        private final UseOnContext context;
        private final ServerPlayer player;
        private final List<BlockSnapshot> snapshots;
        private final int tick;
        // The inventory slot of the hand, and what it held when the event was about to be posted.
        private final int slot;
        private final ItemStack afterUse;
        // Whether the full powder snow bucket was put back for the question, and its answer.
        private boolean held;
        private boolean refused;

        private Frame(
                Frame previous,
                UseOnContext context,
                ServerPlayer player,
                List<BlockSnapshot> snapshots) {
            this.previous = previous;
            this.context = context;
            this.player = player;
            this.snapshots = snapshots;
            this.tick = player.server.getTickCount();
            this.slot =
                    context.getHand() == InteractionHand.OFF_HAND
                            ? Inventory.SLOT_OFFHAND
                            : player.getInventory().selected;
            this.afterUse = player.getInventory().getItem(slot);
        }

        public UseOnContext context() {
            return context;
        }

        /**
         * {@code SolidBucketItem#useOn} has already put the empty bucket in the hand when NeoForge
         * asks whether the block may be placed. Puts the full one, whose count NeoForge has
         * restored, back for the time of the question, as Paper asks before it exchanges them.
         *
         * @return whether it did, and {@link #answered} must follow
         */
        public boolean holdFullBucket() {
            ItemStack used = context.getItemInHand();
            Inventory inventory = player.getInventory();
            if (!(used.getItem() instanceof SolidBucketItem)
                    || afterUse == used
                    || inventory.getItem(slot) != afterUse) {
                return false;
            }
            inventory.setItem(slot, used);
            held = true;
            return true;
        }

        /**
         * After the question, when {@link #holdFullBucket} did something. A refusal leaves the
         * inventory to whatever the plugins made of it and only resends it, since the client
         * predicted the exchange. Otherwise the player gets the empty bucket.
         */
        public void answered(boolean refusedByPlugin) {
            if (!refusedByPlugin) {
                giveEmptyBucket();
            } else if (player.connection != null && !player.hasDisconnected()) {
                player.containerMenu.sendAllDataToRemote();
            }
        }

        /**
         * The empty bucket goes to the slot of the hand when that still holds the full one, a copy
         * of it, or nothing. Another item a plugin put there stays, and the empty bucket goes to
         * the inventory, or is dropped when that is full.
         */
        private void giveEmptyBucket() {
            Inventory inventory = player.getInventory();
            ItemStack now = inventory.getItem(slot);
            if (now.isEmpty() || ItemStack.matches(now, context.getItemInHand())) {
                inventory.setItem(slot, afterUse);
            } else if (!inventory.add(afterUse)) {
                player.drop(afterUse, false);
            }
        }

        /** A plugin refused this placement. */
        public void refused() {
            this.refused = true;
        }
    }

    private static volatile Object listener;
    private static Frame top;

    private PlacementFrames() {}

    /** Switches frames on for {@code owner}, or off if it still holds the switch. */
    public static void listen(Object owner, boolean on) {
        if (on) {
            listener = owner;
        } else if (listener == owner) {
            listener = null;
        }
    }

    public static Object listener() {
        return listener;
    }

    /** The placement of {@code context} is about to post its event for {@code snapshots}. */
    public static void push(UseOnContext context, List<BlockSnapshot> snapshots) {
        if (listener == null
                || !(context.getPlayer() instanceof ServerPlayer player)
                || player instanceof FakePlayer
                || !(context.getLevel() instanceof ServerLevel level)
                || !level.getServer().isSameThread()) {
            return;
        }
        // A placement that threw left its frame behind.
        while (top != null && top.tick != level.getServer().getTickCount()) {
            top = top.previous;
        }
        top = new Frame(top, context, player, snapshots);
    }

    /**
     * The game returned from the placement of {@code context}. A refused one that nevertheless went
     * through (the veto switched off, a later mod un-cancelling) has used the full bucket up: the
     * player then gets the empty one.
     */
    public static void pop(InteractionResult result, UseOnContext context) {
        Frame frame = top;
        if (frame == null || frame.context != context) {
            return;
        }
        top = frame.previous;
        if (frame.held && frame.refused && result.consumesAction()) {
            frame.giveEmptyBucket();
        }
    }

    /** The placement whose event carries {@code snapshot}, or null when posted by anything else. */
    public static Frame of(Player player, BlockSnapshot snapshot) {
        Frame frame = top;
        if (frame == null || frame.player != player) {
            return null;
        }
        for (BlockSnapshot own : frame.snapshots) {
            if (own == snapshot) {
                return frame;
            }
        }
        return null;
    }

    /** Forgets every frame, when the bridge that asked for them closes. */
    public static void close(Object owner) {
        listen(owner, false);
        top = null;
    }
}
