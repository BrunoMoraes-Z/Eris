// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import dev.brms.eris.mc1211.platform.mixin.ItemStackAccess;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.component.PatchedDataComponentMap;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.context.UseOnContext;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.common.util.FakePlayer;

/**
 * The item placements of real players that {@code CommonHooks#onPlaceItemIntoWorld} is asking
 * about, innermost first. A frame tells the place hook which hand and stack the game used, which
 * the NeoForge event does not say, keeps what listeners did to that stack, and lets a refused
 * placement leave no item behind or missing, as on Paper (ADR-022 Amendment J). Frames exist only
 * while a plugin listens to placements; server thread only.
 */
public final class PlacementFrames {

    /** What one inventory slot held at one moment. */
    private record Slot(ItemStack stack, int count, DataComponentPatch patch) {

        static Slot[] of(Inventory inventory) {
            Slot[] slots = new Slot[inventory.getContainerSize()];
            for (int i = 0; i < slots.length; i++) {
                ItemStack stack = inventory.getItem(i);
                slots[i] = new Slot(stack, stack.getCount(), stack.getComponentsPatch());
            }
            return slots;
        }

        boolean holds(ItemStack now) {
            return now == stack
                    && now.getCount() == count
                    && now.getComponentsPatch().equals(patch);
        }

        boolean same(Slot other) {
            return stack == other.stack && count == other.count && patch.equals(other.patch);
        }
    }

    /** One use of an item, from before {@code Item#useOn} until it returns. */
    public static final class Use {
        private final Use previous;
        private final UseOnContext context;
        private final Slot[] before;
        // What the use put into the world: a block's drops, or items it threw out.
        private final List<ItemEntity> drops = new ArrayList<>(0);
        // The loot of what died during the use, which no refusal brings back to life.
        private final List<ItemEntity> loot = new ArrayList<>(0);

        private Use(Use previous, UseOnContext context, ServerPlayer player) {
            this.previous = previous;
            this.context = context;
            this.before = Slot.of(player.getInventory());
        }
    }

    /** One placement, from just before its event is posted until the game returns from it. */
    public static final class Frame {
        private final Frame previous;
        private final UseOnContext context;
        private final ServerPlayer player;
        private final List<BlockSnapshot> snapshots;
        // The inventory slot of the hand, and the item used, read while its stack still has it.
        private final int slot;
        private final Item used;
        // What the use left in the hand instead of the used stack, put there again if accepted.
        private ItemStack emptied;
        // The use that led here, and the inventory as the plugins were asked about it.
        private Use use;
        private Slot[] shown;
        // The components of the used stack before and after the use, when the use changed them.
        private DataComponentPatch unused;
        private DataComponentPatch spent;
        private boolean refused;
        // A block entity was there before the use, so contents may have left it that the revert
        // does not bring back: what the use gave or dropped then stays.
        private boolean storage;
        // What a refusal gives back elsewhere, and the revert therefore must not spill as well.
        private List<ItemStack> kept;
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
         * A use may already have exchanged the used stack when NeoForge asks whether the block may
         * be placed: {@code SolidBucketItem#useOn} puts the empty bucket in the hand, and a mod
         * item may do the same. Puts the used one, whose count NeoForge has restored, back for the
         * time of the question, as Paper asks before it exchanges them. A stack the use moved to
         * another slot stays where it is, and a used stack that was not in that slot before the use
         * (a mod item placing from its own storage) is not put there.
         *
         * @return whether it did, and {@link #answered} must follow
         */
        public boolean holdUsedStack() {
            Inventory inventory = player.getInventory();
            ItemStack now = inventory.getItem(slot);
            ItemStack held = context.getItemInHand();
            if (now == held || held.isEmpty() || use == null || use.before[slot].stack() != held) {
                return false;
            }
            for (int i = 0; i < inventory.getContainerSize(); i++) {
                if (inventory.getItem(i) == held) {
                    return false;
                }
            }
            inventory.setItem(slot, held);
            emptied = now;
            return true;
        }

        /** The plugins are about to be asked: what they change from here on is theirs. */
        public void asking() {
            shown = Slot.of(player.getInventory());
        }

        /**
         * After the question, when {@link #holdUsedStack} did something. A refusal leaves the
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

        /**
         * NeoForge has posted no event yet. Paper asks with the used stack as it was before the
         * use, so the components go back now; NeoForge's own restore writes the live map onto
         * itself and changes nothing.
         */
        private void unuse(ItemStack before) {
            ItemStack held = context.getItemInHand();
            if (held.isEmpty()
                    || before.isEmpty()
                    || !(held.getComponents() instanceof PatchedDataComponentMap components)) {
                return;
            }
            DataComponentPatch after = held.getComponentsPatch();
            DataComponentPatch original = before.getComponentsPatch();
            if (!after.equals(original)) {
                unused = original;
                spent = after;
                components.restorePatch(original);
            }
        }

        /**
         * The placement goes through: the stack gets what the use did to it back, unless a listener
         * changed it in the event, which Paper then keeps.
         */
        private void use() {
            ItemStack held = context.getItemInHand();
            if (spent != null
                    && !held.isEmpty()
                    && held.getComponentsPatch().equals(unused)
                    && held.getComponents() instanceof PatchedDataComponentMap components) {
                components.restorePatch(spent);
            }
        }

        /** Whether a block entity stood where the use worked, see {@link #storage}. */
        private boolean hadStorage() {
            BlockPos clicked = context.getClickedPos();
            boolean changed = false;
            for (BlockSnapshot snapshot : snapshots) {
                if (snapshot.getState().hasBlockEntity()) {
                    return true;
                }
                changed |= snapshot.getPos().equals(clicked);
            }
            return !changed && context.getLevel().getBlockState(clicked).hasBlockEntity();
        }

        /**
         * The items a refusal returns to the player by itself: what the used item carries and,
         * without {@link #storage}, what the use took from inventory slots.
         */
        private List<ItemStack> keptItems() {
            List<ItemStack> items = new ArrayList<>();
            ItemStack held = context.getItemInHand();
            ItemContainerContents contents = held.get(DataComponents.CONTAINER);
            if (contents != null) {
                contents.nonEmptyStream().forEach(stack -> items.add(stack.copy()));
            }
            CustomData data = held.get(DataComponents.BLOCK_ENTITY_DATA);
            if (data != null) {
                var registries = context.getLevel().registryAccess();
                for (Tag tag : data.copyTag().getList("Items", Tag.TAG_COMPOUND)) {
                    ItemStack stack = ItemStack.parseOptional(registries, (CompoundTag) tag);
                    if (!stack.isEmpty()) {
                        items.add(stack);
                    }
                }
            }
            if (!storage && use != null && shown != null) {
                for (int i = 0; i < shown.length; i++) {
                    Slot before = use.before[i];
                    int taken =
                            before.count()
                                    - (shown[i].stack() == before.stack() ? shown[i].count() : 0);
                    if (taken > 0 && !before.same(shown[i])) {
                        Item item = ((ItemStackAccess) (Object) before.stack()).eris$item();
                        items.add(
                                new ItemStack(
                                        BuiltInRegistries.ITEM.wrapAsHolder(item),
                                        taken,
                                        before.patch()));
                    }
                }
            }
            return items;
        }

        /**
         * Whether what spills at {@code pos} may be what a block entity held before the use, moved
         * into the block that replaced it: the only copy, even if the used item carries equal
         * items. A {@link BlockItem} is the exception, since the game copies what it carries into
         * the block it places. A block item that also moves the old contents there cannot be told
         * apart, as the snapshot no longer has them.
         */
        private boolean mayBeOldContents(BlockPos pos) {
            if (used instanceof BlockItem) {
                return false;
            }
            for (BlockSnapshot snapshot : snapshots) {
                if (snapshot.getPos().equals(pos) && snapshot.getState().hasBlockEntity()) {
                    return true;
                }
            }
            return false;
        }

        /**
         * The revert spills {@code entity}: as far as the player gets these items back anyway, they
         * are taken off it, unless they {@link #mayBeOldContents may be the old block's}.
         *
         * @return whether nothing is left of it
         */
        private boolean spills(ItemEntity entity) {
            if (mayBeOldContents(entity.blockPosition())) {
                return false;
            }
            if (kept == null) {
                kept = keptItems();
            }
            ItemStack spilled = entity.getItem();
            for (ItemStack stack : kept) {
                if (!stack.isEmpty() && ItemStack.isSameItemSameComponents(stack, spilled)) {
                    int covered = Math.min(stack.getCount(), spilled.getCount());
                    stack.shrink(covered);
                    spilled.shrink(covered);
                    if (spilled.isEmpty()) {
                        return true;
                    }
                }
            }
            return false;
        }

        /**
         * The refusal took effect and the blocks are back. What the use took from or added to other
         * slots goes back too, and what it put into the world is removed. Neither happens when a
         * block entity was there: the revert may bring it back without what the use moved out of
         * it, and then what was given or dropped is the only copy. A slot the plugins changed
         * themselves is left to them.
         */
        private void undo() {
            Inventory inventory = player.getInventory();
            if (!storage && use != null && shown != null) {
                for (int i = 0; i < shown.length; i++) {
                    Slot before = use.before[i];
                    if (!before.same(shown[i]) && shown[i].holds(inventory.getItem(i))) {
                        inventory.setItem(i, before.stack());
                        if (before.count() > 0) {
                            before.stack().setCount(before.count());
                            if (before.stack().getComponents()
                                    instanceof PatchedDataComponentMap components) {
                                components.restorePatch(before.patch());
                            }
                        }
                    }
                }
            }
            if (use != null) {
                for (ItemEntity drop : use.drops) {
                    // The used stack itself thrown out is back in the hand in any case.
                    if (!storage || drop.getItem() == context.getItemInHand()) {
                        drop.discard();
                    }
                }
            }
            // The client predicted the use.
            if (player.connection != null && !player.hasDisconnected()) {
                player.containerMenu.sendAllDataToRemote();
            }
        }

        /** A plugin refused this placement. */
        public void refused() {
            this.refused = true;
        }
    }

    private static volatile Object listener;
    private static Frame top;
    private static Use using;
    private static Use used;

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

    /** Null when nothing listens: the use is then left alone and nothing is recorded. */
    public static Use beginUse(UseOnContext context) {
        if (listener == null || !(serverPlayer(context) instanceof ServerPlayer player)) {
            return null;
        }
        using = new Use(using, context, player);
        return using;
    }

    /** {@code Item#useOn} of {@code use} returned or threw. */
    public static void endUse(Use use) {
        using = use.previous;
        used = use;
    }

    /**
     * An item entity is about to join {@code level}. Returns whether it must not: the revert of a
     * refused placement spills it and the player keeps those items anyway, such as the contents of
     * a container that the used item carries (Paper skips {@code onRemove} there).
     */
    public static boolean joining(ItemEntity item, ServerLevel level) {
        if (top == null && using == null || !level.getServer().isSameThread()) {
            return false;
        }
        if (level.restoringBlockSnapshots) {
            return top != null && top.refused && top.spills(item);
        }
        if (using != null && !using.loot.contains(item)) {
            using.drops.add(item);
        }
        return false;
    }

    /** Something dies and is about to drop {@code loot}. */
    public static void dying(Collection<ItemEntity> loot) {
        if (using != null
                && !loot.isEmpty()
                && loot.iterator().next().level() instanceof ServerLevel level
                && level.getServer().isSameThread()) {
            using.loot.addAll(loot);
        }
    }

    /**
     * The placement of {@code context} is about to post its event for {@code snapshots}; {@code
     * before} is the game's copy of the stack from before the use.
     */
    public static void push(UseOnContext context, List<BlockSnapshot> snapshots, ItemStack before) {
        if (listener == null || !(serverPlayer(context) instanceof ServerPlayer player)) {
            return;
        }
        top = new Frame(top, context, player, snapshots);
        if (used != null && used.context == context) {
            top.use = used;
        }
        used = null;
        if (!snapshots.isEmpty()) {
            top.storage = top.hadStorage();
            top.unuse(before);
        }
    }

    /** NeoForge accepted the placement of {@code context} and has written the stack back. */
    public static void accepted(UseOnContext context) {
        for (Frame frame = top; frame != null; frame = frame.previous) {
            if (frame.context == context) {
                frame.use();
                return;
            }
        }
    }

    private static ServerPlayer serverPlayer(UseOnContext context) {
        return context.getPlayer() instanceof ServerPlayer player
                        && !(player instanceof FakePlayer)
                        && context.getLevel() instanceof ServerLevel level
                        && level.getServer().isSameThread()
                ? player
                : null;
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
        if (frame.refused && !result.consumesAction()) {
            frame.undo();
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
        using = null;
        used = null;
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
