// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import java.util.List;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.component.PatchedDataComponentMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.SolidBucketItem;
import net.minecraft.world.item.context.UseOnContext;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.common.util.FakePlayer;

/**
 * The item placements of real players that {@code CommonHooks#onPlaceItemIntoWorld} is asking
 * about, innermost first. A frame tells the place hook which hand and stack the game used, which
 * the NeoForge event does not say, and keeps what listeners did to that stack. Frames exist only
 * while a plugin listens to placements; server thread only.
 */
public final class PlacementFrames {

    /** One placement, from just before its event is posted until the game returns from it. */
    public static final class Frame {
        private final Frame previous;
        private final UseOnContext context;
        private final ServerPlayer player;
        private final List<BlockSnapshot> snapshots;
        // The inventory slot of the hand, and the item used, read while its stack still has it.
        private final int slot;
        private final Item used;
        // The empty bucket that was in the hand when the full one was put back for the question.
        private ItemStack emptied;
        private boolean refused;
        // What a plugin left in the stack the game places from, when it changed it in the event.
        private ItemStack changed;
        private int changedCount;
        private DataComponentPatch changedPatch;

        private Frame(
                Frame previous,
                UseOnContext context,
                ServerPlayer player,
                List<BlockSnapshot> snapshots) {
            this.previous = previous;
            this.context = context;
            this.player = player;
            this.snapshots = snapshots;
            this.slot =
                    context.getHand() == InteractionHand.OFF_HAND
                            ? Inventory.SLOT_OFFHAND
                            : player.getInventory().selected;
            this.used = context.getItemInHand().getItem();
        }

        public UseOnContext context() {
            return context;
        }

        /**
         * {@code SolidBucketItem#useOn} has already put the empty bucket in the hand when NeoForge
         * asks whether the block may be placed. Puts the full one, whose count NeoForge has
         * restored, back for the time of the question, as Paper asks before it exchanges them. The
         * hand is told by its item: a mod may have replaced the empty bucket with an equal stack.
         *
         * @return whether it did, and {@link #answered} must follow
         */
        public boolean holdFullBucket() {
            Inventory inventory = player.getInventory();
            ItemStack now = inventory.getItem(slot);
            if (!(used instanceof SolidBucketItem) || !now.is(Items.BUCKET)) {
                return false;
            }
            inventory.setItem(slot, context.getItemInHand());
            emptied = now;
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
         * The empty bucket takes the slot of the hand when that holds nothing, the item that was
         * used up (the bucket itself, or whatever copy a plugin put there, as Paper writes over it)
         * or a single empty bucket. Anything else stays, a stack of empty buckets included, and the
         * empty bucket goes to the inventory, or is dropped when that is full.
         */
        private void giveEmptyBucket() {
            Inventory inventory = player.getInventory();
            ItemStack now = inventory.getItem(slot);
            if (now.isEmpty() || now.is(used) || now.is(Items.BUCKET) && now.getCount() == 1) {
                inventory.setItem(slot, emptied);
            } else if (!inventory.add(emptied)) {
                player.drop(emptied, false);
            }
        }

        /**
         * Records what the listeners did to {@code held}, which had {@code count} and {@code patch}
         * before the question. NeoForge writes the count of the finished placement over it
         * afterwards; Paper does that only for a stack its listeners left alone, so theirs is put
         * back when the placement returns.
         */
        public void listened(ItemStack held, int count, DataComponentPatch patch) {
            if (held.getCount() != count
                    || !held.isEmpty() && !held.getComponentsPatch().equals(patch)) {
                changed = held;
                changedCount = held.getCount();
                changedPatch = held.getComponentsPatch();
            }
        }

        private void keepChanges() {
            changed.setCount(changedCount);
            if (changedCount > 0
                    && changed.getComponents() instanceof PatchedDataComponentMap components) {
                components.restorePatch(changedPatch);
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
        top = new Frame(top, context, player, snapshots);
    }

    /**
     * The game returned from the placement of {@code context}. Frames above it were left by nested
     * placements that threw. A refused one that nevertheless went through (the veto switched off, a
     * later mod un-cancelling) has used the full bucket up: the player then gets the empty one.
     */
    public static void pop(InteractionResult result, UseOnContext context) {
        Frame frame = top;
        while (frame != null && frame.context != context) {
            frame = frame.previous;
        }
        if (frame == null) {
            return;
        }
        top = frame.previous;
        if (frame.changed != null && result.consumesAction()) {
            frame.keepChanges();
        }
        if (frame.emptied != null && frame.refused && result.consumesAction()) {
            frame.giveEmptyBucket();
        }
    }

    /** The placement whose event carries {@code snapshot}, or null when posted by anything else. */
    public static Frame of(Player player, BlockSnapshot snapshot) {
        for (Frame frame = top; frame != null; frame = frame.previous) {
            if (frame.player == player) {
                for (BlockSnapshot own : frame.snapshots) {
                    if (own == snapshot) {
                        return frame;
                    }
                }
            }
        }
        return null;
    }

    /**
     * Forgets every frame. No placement is in progress between two ticks, so what is left at the
     * end of one was left by a placement that threw, and would keep its player.
     */
    public static void discard() {
        top = null;
    }

    /** How many placements are recorded. */
    public static int depth() {
        int depth = 0;
        for (Frame frame = top; frame != null; frame = frame.previous) {
            depth++;
        }
        return depth;
    }

    /** Forgets every frame, when the bridge that asked for them closes. */
    public static void close(Object owner) {
        listen(owner, false);
        discard();
    }
}
