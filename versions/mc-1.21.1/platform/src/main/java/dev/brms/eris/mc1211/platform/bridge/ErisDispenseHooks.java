// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.BlockBreakBlock;
import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockRef;
import dev.brms.eris.bridge.DispenseArmor;
import dev.brms.eris.bridge.DispenseLoot;
import dev.brms.eris.bridge.FailedDispense;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.bridge.PreDispense;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.bridge.VaultDisplay;
import dev.brms.eris.mc1211.platform.MachineMixinSupport;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.dispenser.BlockSource;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.DispenserBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.level.BlockDropsEvent;

/**
 * The dispenser, vault, trial spawner and block breaking hooks (ADR-071 I5): {@code
 * BlockPreDispenseEvent}, {@code BlockFailedDispenseEvent}, {@code BlockDispenseArmorEvent}, {@code
 * BlockDispenseLootEvent}, {@code VaultDisplayItemEvent} and {@code BlockBreakBlockEvent}. Every
 * question comes before a stack or a key moves. A handler that removed or changed what was asked
 * about counts as a refusal. Nothing is asked inside a chunk promotion ({@link PromotionGuard}).
 */
final class ErisDispenseHooks implements MachineMixinSupport.Handler {

    private static final int MAX_PIECES = 256;

    private final ErisGameBridge bridge;
    private final System.Logger logger;
    private final SimpleHookPoint<PreDispense> preHook;
    private final SimpleHookPoint<FailedDispense> failedHook;
    private final SimpleHookPoint<DispenseArmor> armorHook;
    private final SimpleHookPoint<DispenseLoot> lootHook;
    private final SimpleHookPoint<VaultDisplay> displayHook;
    private final SimpleHookPoint<BlockBreakBlock> breakHook;
    private final ActivatingHookPoint<PreDispense> preActive;
    private final ActivatingHookPoint<FailedDispense> failedActive;
    private final ActivatingHookPoint<DispenseArmor> armorActive;
    private final ActivatingHookPoint<DispenseLoot> lootActive;
    private final ActivatingHookPoint<VaultDisplay> displayActive;
    private final ActivatingHookPoint<BlockBreakBlock> breakActive;
    private final Consumer<BlockDropsEvent> dropsListener = this::onDrops;
    private final Set<String> failures = ConcurrentHashMap.newKeySet();
    // Server thread only: what is being asked about, so a change made from inside an event at the
    // same place does not ask again (ADR-070 rule 6).
    private final Set<BlockRef> dispensing = new HashSet<>();
    private final Set<BlockRef> handingOut = new HashSet<>();
    private final Set<BlockRef> dressing = new HashSet<>();
    // Server thread only: the block now dropping because of another.
    private Broken broken;
    // Guarded by this.
    private boolean dropsOn;
    private boolean closed;

    private record Broken(ServerLevel level, BlockPos pos, BlockPos source) {}

    ErisDispenseHooks(ErisGameBridge bridge, System.Logger logger) {
        this.bridge = bridge;
        this.logger = logger;
        this.preHook = new SimpleHookPoint<>("block.preDispense", logger);
        this.failedHook = new SimpleHookPoint<>("block.failedDispense", logger);
        this.armorHook = new SimpleHookPoint<>("block.dispenseArmor", logger);
        this.lootHook = new SimpleHookPoint<>("block.dispenseLoot", logger);
        this.displayHook = new SimpleHookPoint<>("block.vaultDisplay", logger);
        this.breakHook = new SimpleHookPoint<>("block.breakByBlock", logger);
        this.preActive = new ActivatingHookPoint<>(preHook, this::sync);
        this.failedActive = new ActivatingHookPoint<>(failedHook, this::sync);
        this.armorActive = new ActivatingHookPoint<>(armorHook, this::sync);
        this.lootActive = new ActivatingHookPoint<>(lootHook, this::sync);
        this.displayActive = new ActivatingHookPoint<>(displayHook, this::sync);
        this.breakActive = new ActivatingHookPoint<>(breakHook, this::sync);
    }

    HookPoint<PreDispense> preDispense() {
        return preActive;
    }

    HookPoint<FailedDispense> failedDispense() {
        return failedActive;
    }

    HookPoint<DispenseArmor> dispenseArmor() {
        return armorActive;
    }

    HookPoint<DispenseLoot> dispenseLoot() {
        return lootActive;
    }

    HookPoint<VaultDisplay> vaultDisplay() {
        return displayActive;
    }

    HookPoint<BlockBreakBlock> breakByBlock() {
        return breakActive;
    }

    private synchronized void sync() {
        if (closed) {
            return;
        }
        MachineMixinSupport.set(
                preHook.hasSubscribers() ? this : null,
                failedHook.hasSubscribers() ? this : null,
                armorHook.hasSubscribers() ? this : null,
                lootHook.hasSubscribers() ? this : null,
                displayHook.hasSubscribers() ? this : null,
                breakHook.hasSubscribers() ? this : null);
        boolean drops = breakHook.hasSubscribers();
        if (drops != dropsOn) {
            dropsOn = drops;
            if (drops) {
                NeoForge.EVENT_BUS.addListener(
                        EventPriority.LOWEST, false, BlockDropsEvent.class, dropsListener);
            } else {
                NeoForge.EVENT_BUS.unregister(dropsListener);
            }
        }
    }

    synchronized void close() {
        closed = true;
        MachineMixinSupport.clear(this);
        if (dropsOn) {
            dropsOn = false;
            NeoForge.EVENT_BUS.unregister(dropsListener);
        }
    }

    private void failed(String what, Throwable t) {
        if (failures.add(what)) {
            logger.log(
                    System.Logger.Level.WARNING,
                    "Eris block hook '"
                            + what
                            + "' failed and was skipped (the game goes on): "
                            + t);
        }
    }

    private static BlockRef ref(ServerLevel level, BlockPos pos) {
        return new BlockRef(
                level.dimension().location().toString(),
                new BlockCoord(pos.getX(), pos.getY(), pos.getZ()));
    }

    /** Whether the hook may ask here and now. */
    private static boolean asks(SimpleHookPoint<?> hook, ServerLevel level) {
        return hook.hasSubscribers()
                && level.getServer().isSameThread()
                && !PromotionGuard.active();
    }

    /** Whether the block and its block entity are still the ones asked about. */
    private static boolean same(
            ServerLevel level, BlockPos pos, BlockState state, BlockEntity blockEntity) {
        return level.getBlockState(pos) == state && level.getBlockEntity(pos) == blockEntity;
    }

    private static int slotOf(DispenserBlockEntity blockEntity, ItemStack stack) {
        for (int i = 0; i < blockEntity.getContainerSize(); i++) {
            if (blockEntity.getItem(i) == stack) {
                return i;
            }
        }
        return -1;
    }

    @Override
    public boolean preDispenseRefused(
            ServerLevel level,
            BlockPos pos,
            DispenserBlockEntity blockEntity,
            int slot,
            ItemStack stack) {
        try {
            if (!asks(preHook, level)) {
                return false;
            }
            BlockRef at = ref(level, pos);
            // A dispense started from inside the event runs without another question.
            if (!dispensing.add(at)) {
                return false;
            }
            try {
                BlockState state = level.getBlockState(pos);
                PreDispense payload = new PreDispense(at, bridge.itemCodec().snapshot(stack), slot);
                preHook.fire(payload);
                // What the game read is stale once the slot holds another stack.
                return payload.cancelled()
                        || !same(level, pos, state, blockEntity)
                        || blockEntity.getItem(slot) != stack
                        || stack.isEmpty();
            } finally {
                dispensing.remove(at);
            }
        } catch (Throwable t) {
            failed("preDispense", t);
            return false;
        }
    }

    @Override
    public boolean failedEffect(ServerLevel level, BlockPos pos) {
        try {
            if (!asks(failedHook, level)) {
                return true;
            }
            FailedDispense payload = new FailedDispense(ref(level, pos), true);
            failedHook.fire(payload);
            return payload.effect();
        } catch (Throwable t) {
            failed("failedDispense", t);
            return true;
        }
    }

    @Override
    public MachineMixinSupport.Armor armor(
            BlockSource source, ItemStack stack, LivingEntity target) {
        try {
            ServerLevel level = source.level();
            if (!asks(armorHook, level)) {
                return null;
            }
            BlockPos pos = source.pos();
            BlockRef at = ref(level, pos);
            // A dispense of this block started from inside the event runs without another question.
            if (!dressing.add(at)) {
                return null;
            }
            try {
                return askArmor(level, pos, at, source.blockEntity(), stack, target);
            } finally {
                dressing.remove(at);
            }
        } catch (Throwable t) {
            failed("dispenseArmor", t);
            return null;
        }
    }

    private MachineMixinSupport.Armor askArmor(
            ServerLevel level,
            BlockPos pos,
            BlockRef at,
            DispenserBlockEntity blockEntity,
            ItemStack stack,
            LivingEntity target) {
        BlockState state = level.getBlockState(pos);
        // A mod may dress from a stack that lies in no slot.
        int slot = slotOf(blockEntity, stack);
        ItemSnapshot before = bridge.itemCodec().snapshot(stack.copyWithCount(1));
        DispenseArmor payload =
                new DispenseArmor(at, before, (LivingEntityBridge) bridge.entity(target));
        armorHook.fire(payload);
        if (payload.cancelled()
                || !same(level, pos, state, blockEntity)
                || (slot >= 0 && blockEntity.getItem(slot) != stack)
                || stack.isEmpty()
                || !target.isAlive()) {
            return new MachineMixinSupport.Armor(true, null);
        }
        if (before.equals(payload.item())) {
            return null;
        }
        ItemStack edited = saveable(bridge.itemCodec().toStack(payload.item()));
        // Air dresses nobody and costs nothing.
        return new MachineMixinSupport.Armor(edited.isEmpty(), edited);
    }

    /** A stack over 99 cannot be saved. */
    private static ItemStack saveable(ItemStack stack) {
        if (stack.getCount() > Item.ABSOLUTE_MAX_STACK_SIZE) {
            stack.setCount(Item.ABSOLUTE_MAX_STACK_SIZE);
        }
        return stack;
    }

    /**
     * Adds {@code item} as stacks that can be saved. A plugin's stack over 99 becomes several of
     * its maximum size, at most {@code MAX_PIECES} of them.
     */
    private void addStacks(List<ItemStack> into, ItemSnapshot item) {
        ItemStack stack = bridge.itemCodec().toStack(item);
        if (stack.getCount() <= Item.ABSOLUTE_MAX_STACK_SIZE) {
            if (!stack.isEmpty()) {
                into.add(stack);
            }
            return;
        }
        for (int i = 0; i < MAX_PIECES && !stack.isEmpty(); i++) {
            into.add(stack.split(stack.getMaxStackSize()));
        }
    }

    /**
     * The list the plugins leave: {@code items} itself when untouched, so the game's own objects go
     * out, or a new list without empty stacks.
     */
    private List<ItemStack> handOut(
            ServerLevel level, BlockPos pos, Optional<PlayerBridge> player, List<ItemStack> items) {
        List<ItemSnapshot> before = snapshots(items);
        DispenseLoot payload = new DispenseLoot(ref(level, pos), player, before);
        lootHook.fire(payload);
        if (payload.cancelled()) {
            return null;
        }
        if (before.equals(payload.items())) {
            return items;
        }
        List<ItemStack> edited = new ArrayList<>(payload.items().size());
        for (ItemSnapshot item : payload.items()) {
            addStacks(edited, item);
        }
        return edited;
    }

    private List<ItemSnapshot> snapshots(List<ItemStack> items) {
        List<ItemSnapshot> snapshots = new ArrayList<>(items.size());
        for (ItemStack item : items) {
            snapshots.add(bridge.itemCodec().snapshot(item));
        }
        return snapshots;
    }

    @Override
    public List<ItemStack> vaultLoot(
            ServerLevel level, BlockPos pos, Player player, ItemStack key, List<ItemStack> items) {
        try {
            if (!asks(lootHook, level)) {
                return items;
            }
            BlockRef at = ref(level, pos);
            // A second key put in from inside the event would reward the player twice.
            if (!handingOut.add(at)) {
                return null;
            }
            try {
                BlockState state = level.getBlockState(pos);
                BlockEntity blockEntity = level.getBlockEntity(pos);
                ItemStack held = key.copy();
                List<ItemStack> answer =
                        handOut(
                                level,
                                pos,
                                player instanceof ServerPlayer real && !(real instanceof FakePlayer)
                                        ? Optional.of(bridge.wrap(real))
                                        : Optional.empty(),
                                items);
                boolean holds =
                        ItemStack.matches(key, held)
                                && (player.getMainHandItem() == key
                                        || player.getOffhandItem() == key);
                boolean gone =
                        !player.isAlive()
                                || player.isRemoved()
                                || (player instanceof ServerPlayer real
                                        && !(real instanceof FakePlayer)
                                        && real.hasDisconnected());
                return holds && !gone && same(level, pos, state, blockEntity) ? answer : null;
            } finally {
                handingOut.remove(at);
            }
        } catch (Throwable t) {
            failed("dispenseLoot", t);
            return items;
        }
    }

    @Override
    public List<ItemStack> spawnerLoot(ServerLevel level, BlockPos pos, List<ItemStack> items) {
        try {
            if (!asks(lootHook, level)) {
                return items;
            }
            BlockState state = level.getBlockState(pos);
            BlockEntity blockEntity = level.getBlockEntity(pos);
            List<ItemStack> answer = handOut(level, pos, Optional.empty(), items);
            return same(level, pos, state, blockEntity) ? answer : null;
        } catch (Throwable t) {
            failed("dispenseLoot", t);
            return items;
        }
    }

    @Override
    public ItemStack vaultDisplay(ServerLevel level, BlockPos pos, ItemStack item) {
        try {
            if (!asks(displayHook, level)) {
                return item;
            }
            BlockState state = level.getBlockState(pos);
            BlockEntity blockEntity = level.getBlockEntity(pos);
            ItemSnapshot before = bridge.itemCodec().snapshot(item);
            VaultDisplay payload = new VaultDisplay(ref(level, pos), before);
            displayHook.fire(payload);
            if (payload.cancelled() || !same(level, pos, state, blockEntity)) {
                return null;
            }
            return before.equals(payload.item())
                    ? item
                    : saveable(bridge.itemCodec().toStack(payload.item()));
        } catch (Throwable t) {
            failed("vaultDisplay", t);
            return item;
        }
    }

    @Override
    public Object breaking(ServerLevel level, BlockPos pos, BlockPos source) {
        Broken before = broken;
        broken = new Broken(level, pos.immutable(), source.immutable());
        return before;
    }

    @Override
    public void broken(Object previous) {
        broken = (Broken) previous;
    }

    /** Asked after every mod: the drops are still in the event, nothing lies in the world yet. */
    private void onDrops(BlockDropsEvent event) {
        try {
            Broken now = broken;
            if (now == null
                    || event.getLevel() != now.level()
                    || !event.getPos().equals(now.pos())
                    || !asks(breakHook, now.level())) {
                return;
            }
            broken = null;
            ServerLevel level = now.level();
            List<ItemEntity> drops = event.getDrops();
            List<ItemSnapshot> before = new ArrayList<>(drops.size());
            for (ItemEntity drop : drops) {
                before.add(bridge.itemCodec().snapshot(drop.getItem()));
            }
            BlockBreakBlock payload =
                    new BlockBreakBlock(
                            ref(level, now.pos()),
                            ref(level, now.source()),
                            before,
                            event.getDroppedExperience());
            breakHook.fire(payload);
            event.setDroppedExperience(payload.experience());
            if (!before.equals(payload.items())) {
                replace(level, now.pos(), drops, before, payload.items());
            }
        } catch (Throwable t) {
            failed("breakByBlock", t);
        }
    }

    /** Keeps the entities of the entries left alone, and makes new ones for the others. */
    private void replace(
            ServerLevel level,
            BlockPos pos,
            List<ItemEntity> drops,
            List<ItemSnapshot> before,
            List<ItemSnapshot> after) {
        List<ItemEntity> old = new ArrayList<>(drops);
        List<ItemSnapshot> unused = new ArrayList<>(before);
        List<ItemEntity> kept = new ArrayList<>(after.size());
        for (ItemSnapshot item : after) {
            int index = unused.indexOf(item);
            if (index >= 0) {
                unused.remove(index);
                kept.add(old.remove(index));
                continue;
            }
            // As the game's popResource: nothing with tile drops off.
            if (!level.getGameRules().getBoolean(GameRules.RULE_DOBLOCKDROPS)) {
                continue;
            }
            List<ItemStack> stacks = new ArrayList<>(1);
            addStacks(stacks, item);
            for (ItemStack stack : stacks) {
                ItemEntity entity =
                        new ItemEntity(
                                level,
                                pos.getX() + 0.5,
                                pos.getY() + 0.375,
                                pos.getZ() + 0.5,
                                stack);
                entity.setDefaultPickUpDelay();
                kept.add(entity);
            }
        }
        drops.clear();
        drops.addAll(kept);
    }
}
