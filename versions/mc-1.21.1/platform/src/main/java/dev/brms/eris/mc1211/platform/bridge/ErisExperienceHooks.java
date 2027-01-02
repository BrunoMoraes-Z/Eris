// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.google.common.collect.MapMaker;
import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockExperience;
import dev.brms.eris.bridge.BlockRef;
import dev.brms.eris.bridge.EquipmentSlotKind;
import dev.brms.eris.bridge.ExperienceCooldown;
import dev.brms.eris.bridge.ExperienceGain;
import dev.brms.eris.bridge.ExperienceHooks;
import dev.brms.eris.bridge.ExperiencePickup;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.ItemMend;
import dev.brms.eris.bridge.LevelChange;
import dev.brms.eris.bridge.LiveStack;
import dev.brms.eris.bridge.OrbMerge;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.mc1211.platform.ExperienceMixinSupport;
import dev.brms.eris.mc1211.platform.ExperienceOrbData;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.GrindstoneMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantedItemInUse;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.GrindstoneEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerXpEvent;

/**
 * The experience hooks (ADR-071 track X1), and {@code BlockHooks#experience()}. Players are real
 * ones (ADR-016). The pickup and the grindstone are NeoForge events, listened to after every mod
 * and only while a plugin listens; the rest come from Mixins.
 */
final class ErisExperienceHooks
        implements ExperienceHooks,
                ExperienceMixinSupport.Cooldown,
                ExperienceMixinSupport.Gain,
                ExperienceMixinSupport.Mend,
                ExperienceMixinSupport.Level,
                ExperienceMixinSupport.OrbMerge,
                ExperienceMixinSupport.BlockExperience {

    private final ErisGameBridge bridge;
    private final System.Logger logger;
    private final SimpleHookPoint<ExperiencePickup> pickupHook;
    private final SimpleHookPoint<ExperienceGain> gainHook;
    private final SimpleHookPoint<LevelChange> levelHook;
    private final SimpleHookPoint<ExperienceCooldown> cooldownHook;
    private final SimpleHookPoint<ItemMend> mendHook;
    private final SimpleHookPoint<OrbMerge> mergeHook;
    private final SimpleHookPoint<BlockExperience> blockHook;
    private final ActivatingHookPoint<ExperiencePickup> pickupActive;
    private final ActivatingHookPoint<ExperienceGain> gainActive;
    private final ActivatingHookPoint<LevelChange> levelActive;
    private final ActivatingHookPoint<ExperienceCooldown> cooldownActive;
    private final ActivatingHookPoint<ItemMend> mendActive;
    private final ActivatingHookPoint<OrbMerge> mergeActive;
    private final ActivatingHookPoint<BlockExperience> blockActive;
    private final Consumer<PlayerXpEvent.PickupXp> pickupListener = this::onPickup;
    private final Consumer<GrindstoneEvent.OnTakeItem> grindstoneListener = this::onGrindstone;
    private final Consumer<PlayerEvent.Clone> cloneListener = this::onClone;
    private final Set<String> failures = ConcurrentHashMap.newKeySet();
    // By identity: a respawned player has the id, and so the equality, of the one it replaces.
    private final Map<ServerPlayer, Integer> replaced = new MapMaker().weakKeys().makeMap();
    // Guarded by this.
    private boolean pickupOn;
    private boolean grindstoneOn;
    private boolean cloneOn;
    private boolean closed;

    ErisExperienceHooks(ErisGameBridge bridge, System.Logger logger) {
        this.bridge = bridge;
        this.logger = logger;
        this.pickupHook = new SimpleHookPoint<>("player.experiencePickup", logger);
        this.gainHook = new SimpleHookPoint<>("player.experienceGain", logger);
        this.levelHook = new SimpleHookPoint<>("player.level", logger);
        this.cooldownHook = new SimpleHookPoint<>("player.experienceCooldown", logger);
        this.mendHook = new SimpleHookPoint<>("player.mend", logger);
        this.mergeHook = new SimpleHookPoint<>("entity.orbMerge", logger);
        this.blockHook = new SimpleHookPoint<>("block.experience", logger);
        this.pickupActive = new ActivatingHookPoint<>(pickupHook, this::sync);
        this.gainActive = new ActivatingHookPoint<>(gainHook, this::sync);
        this.levelActive = new ActivatingHookPoint<>(levelHook, this::sync);
        this.cooldownActive = new ActivatingHookPoint<>(cooldownHook, this::sync);
        this.mendActive = new ActivatingHookPoint<>(mendHook, this::sync);
        this.mergeActive = new ActivatingHookPoint<>(mergeHook, this::sync);
        this.blockActive = new ActivatingHookPoint<>(blockHook, this::sync);
    }

    @Override
    public HookPoint<ExperiencePickup> pickup() {
        return pickupActive;
    }

    @Override
    public HookPoint<ExperienceGain> gain() {
        return gainActive;
    }

    @Override
    public HookPoint<LevelChange> level() {
        return levelActive;
    }

    @Override
    public HookPoint<ExperienceCooldown> cooldown() {
        return cooldownActive;
    }

    @Override
    public HookPoint<ItemMend> mend() {
        return mendActive;
    }

    @Override
    public HookPoint<OrbMerge> orbMerge() {
        return mergeActive;
    }

    HookPoint<BlockExperience> blockExperience() {
        return blockActive;
    }

    private synchronized void sync() {
        if (closed) {
            return;
        }
        ExperienceMixinSupport.set(
                cooldownHook.hasSubscribers() ? this : null,
                gainHook.hasSubscribers() ? this : null,
                mendHook.hasSubscribers() ? this : null,
                levelHook.hasSubscribers() ? this : null,
                mergeHook.hasSubscribers() ? this : null,
                blockHook.hasSubscribers() ? this : null);
        boolean wantPickup = pickupHook.hasSubscribers();
        if (wantPickup != pickupOn) {
            pickupOn = wantPickup;
            if (wantPickup) {
                NeoForge.EVENT_BUS.addListener(
                        EventPriority.LOWEST, false, PlayerXpEvent.PickupXp.class, pickupListener);
            } else {
                NeoForge.EVENT_BUS.unregister(pickupListener);
            }
        }
        boolean wantClone = levelHook.hasSubscribers();
        if (wantClone != cloneOn) {
            cloneOn = wantClone;
            if (wantClone) {
                NeoForge.EVENT_BUS.addListener(PlayerEvent.Clone.class, cloneListener);
            } else {
                NeoForge.EVENT_BUS.unregister(cloneListener);
                replaced.clear();
            }
        }
        boolean wantGrindstone = blockHook.hasSubscribers();
        if (wantGrindstone != grindstoneOn) {
            grindstoneOn = wantGrindstone;
            if (wantGrindstone) {
                NeoForge.EVENT_BUS.addListener(
                        EventPriority.LOWEST,
                        false,
                        GrindstoneEvent.OnTakeItem.class,
                        grindstoneListener);
            } else {
                NeoForge.EVENT_BUS.unregister(grindstoneListener);
            }
        }
    }

    synchronized void close() {
        closed = true;
        ExperienceMixinSupport.clear(this);
        if (pickupOn) {
            pickupOn = false;
            NeoForge.EVENT_BUS.unregister(pickupListener);
        }
        if (cloneOn) {
            cloneOn = false;
            NeoForge.EVENT_BUS.unregister(cloneListener);
        }
        if (grindstoneOn) {
            grindstoneOn = false;
            NeoForge.EVENT_BUS.unregister(grindstoneListener);
        }
    }

    private boolean asked(ServerPlayer player) {
        return !(player instanceof FakePlayer) && player.server.isSameThread();
    }

    private void onPickup(PlayerXpEvent.PickupXp event) {
        try {
            if (event.getEntity() instanceof ServerPlayer player && asked(player)) {
                ExperiencePickup payload =
                        new ExperiencePickup(bridge.wrap(player), bridge.entity(event.getOrb()));
                pickupHook.fire(payload);
                if (payload.cancelled()) {
                    event.setCanceled(true);
                }
            }
        } catch (Throwable t) {
            failed("player.experiencePickup", t);
        }
    }

    @Override
    public int ticks(ServerPlayer player, int ticks) {
        try {
            if (!asked(player)) {
                return ticks;
            }
            ExperienceCooldown payload =
                    new ExperienceCooldown(
                            bridge.wrap(player), ExperienceCooldown.Reason.PICKUP_ORB, ticks);
            cooldownHook.fire(payload);
            return payload.ticks();
        } catch (Throwable t) {
            failed("player.experienceCooldown", t);
            return ticks;
        }
    }

    /**
     * The wait a plugin sets, asked as its own (ADR-071 G3). Without a listener it is the ticks
     * given.
     */
    int pluginCooldown(ServerPlayer player, int ticks) {
        try {
            if (!cooldownHook.hasSubscribers() || !asked(player)) {
                return ticks;
            }
            ExperienceCooldown payload =
                    new ExperienceCooldown(
                            bridge.wrap(player), ExperienceCooldown.Reason.PLUGIN, ticks);
            cooldownHook.fire(payload);
            // A negative wait never runs out: the game tests for exactly 0.
            return Math.max(0, payload.ticks());
        } catch (Throwable t) {
            failed("player.experienceCooldown", t);
            return ticks;
        }
    }

    @Override
    public int amount(ServerPlayer player, ExperienceOrb orb, int amount) {
        try {
            if (!asked(player)) {
                return amount;
            }
            ExperienceGain payload =
                    new ExperienceGain(bridge.wrap(player), bridge.entity(orb), amount);
            gainHook.fire(payload);
            return payload.amount();
        } catch (Throwable t) {
            failed("player.experienceGain", t);
            return amount;
        }
    }

    /**
     * Paper keeps the player object over a respawn, and with it the level it last reported; the new
     * object here starts from the level of the one it replaces.
     */
    private void onClone(PlayerEvent.Clone event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            replaced.put(player, event.getOriginal().experienceLevel);
        }
    }

    @Override
    public void changed(ServerPlayer player, int oldLevel, int newLevel) {
        try {
            int previous = oldLevel;
            if (previous == Integer.MIN_VALUE) {
                Integer before = replaced.remove(player);
                previous = before == null ? newLevel : before;
            }
            if (previous != newLevel && asked(player)) {
                levelHook.fire(new LevelChange(bridge.wrap(player), previous, newLevel));
            }
        } catch (Throwable t) {
            failed("player.level", t);
        }
    }

    @Override
    public int repair(
            ServerPlayer player,
            ExperienceOrb orb,
            ItemStack stack,
            Optional<EnchantedItemInUse> picked,
            int experience,
            int possible,
            int repair) {
        try {
            EquipmentSlotKind slot = picked.isPresent() ? slot(picked.get().inSlot()) : null;
            if (slot == null || !asked(player)) {
                return repair;
            }
            // Past its limit a mend ends, and the player keeps the rest.
            if (!ExperienceMixinSupport.mayAskMend()) {
                return -1;
            }
            EquipmentSlot worn = picked.get().inSlot();
            ItemStack held = player.getItemBySlot(worn);
            ItemMend payload =
                    new ItemMend(
                            bridge.wrap(player),
                            bridge.entity(orb),
                            liveStack(player, stack),
                            slot,
                            repair,
                            cost(repair, experience, possible));
            mendHook.fire(payload);
            // A handler that took the item away or changed it for another refused the repair.
            if (payload.cancelled() || stack.isEmpty() || player.getItemBySlot(worn) != held) {
                return -1;
            }
            int edited = payload.repair();
            // An unedited answer is the game's. With nothing to restore (a mod's repair ratio of
            // 0) no edit applies: the game would divide by zero.
            if (edited == repair || possible <= 0) {
                return repair;
            }
            // More than the damage would overflow the cost, or charge for nothing; nothing at all
            // keeps the experience with the player, as a refusal does.
            int answer = Math.min(edited, stack.getDamageValue());
            if (answer <= 0) {
                return -1;
            }
            // A smaller repair can cost nothing: the game would then mend again with the same
            // experience, one call deeper for each point of damage.
            if (cost(answer, experience, possible) == 0) {
                ExperienceMixinSupport.endMend();
            }
            return answer;
        } catch (Throwable t) {
            failed("player.mend", t);
            return repair;
        }
    }

    /**
     * {@code Player#giveExp} with mending ({@code McPlayer#applyMending}): as Paper, the orb of the
     * event is never in the world. Returns the experience left for the player.
     */
    int mendFromPoints(
            ServerPlayer player, EnchantedItemInUse picked, int points, int possible, int repair) {
        ItemStack stack = picked.itemStack();
        int answer = repair;
        if (ExperienceMixinSupport.mend() != null) {
            ExperienceMixinSupport.newMend();
            ExperienceOrb orb =
                    net.minecraft.world.entity.EntityType.EXPERIENCE_ORB.create(
                            player.serverLevel());
            if (orb != null) {
                orb.value = points;
                orb.setPos(player.getX(), player.getY(), player.getZ());
                answer = repair(player, orb, stack, Optional.of(picked), points, possible, repair);
            }
        }
        if (answer <= 0) {
            return points;
        }
        stack.setDamageValue(stack.getDamageValue() - answer);
        return points - Math.min(points, cost(answer, points, possible));
    }

    private static int cost(int repair, int experience, int possible) {
        return repair > 0 && possible > 0
                ? (int) Math.min(Integer.MAX_VALUE, (long) repair * experience / possible)
                : 0;
    }

    @Override
    public boolean allowed(ExperienceOrb target, ExperienceOrb source) {
        try {
            // The game merges from a list it took before any handler ran: an orb a handler
            // removed must not be merged, or its experience would count twice.
            // Nor two orbs a handler gave different values: the count of one would be paid
            // with the value of the other.
            if (!mergeable(target, source)) {
                return false;
            }
            if (!(target.level() instanceof ServerLevel level)
                    || !level.getServer().isSameThread()) {
                return true;
            }
            OrbMerge payload = new OrbMerge(bridge.entity(target), bridge.entity(source));
            mergeHook.fire(payload);
            return !payload.cancelled() && mergeable(target, source);
        } catch (Throwable t) {
            failed("entity.orbMerge", t);
            return true;
        }
    }

    private static boolean mergeable(ExperienceOrb target, ExperienceOrb source) {
        return !target.isRemoved()
                && !source.isRemoved()
                // A mod may merge unequal orbs: only an orb a plugin wrote must match.
                && (target.value == source.value || !written(target) && !written(source));
    }

    private static boolean written(ExperienceOrb orb) {
        return ((ExperienceOrbData) orb).eris$valueWritten();
    }

    @Override
    public int amount(ServerLevel level, BlockPos pos, int amount) {
        try {
            if (PromotionGuard.active() || !level.getServer().isSameThread()) {
                return amount;
            }
            BlockExperience payload =
                    new BlockExperience(
                            new BlockRef(
                                    level.dimension().location().toString(),
                                    new BlockCoord(pos.getX(), pos.getY(), pos.getZ())),
                            amount);
            blockHook.fire(payload);
            return payload.amount();
        } catch (Throwable t) {
            failed("block.experience", t);
            return amount;
        }
    }

    /**
     * The game empties the inputs after this event. A handler that closes the window would get them
     * back first, beside the result: they stay where they are while it is asked.
     */
    private void onGrindstone(GrindstoneEvent.OnTakeItem event) {
        try {
            AbstractContainerMenu menu =
                    event.getPlayer() == null ? null : event.getPlayer().containerMenu;
            event.getContainerAccess()
                    .execute((level, pos) -> {
                        if (level instanceof ServerLevel server) {
                            int given = event.getXp();
                            int answer = askGrindstone(server, pos, given, menu);
                            if (answer != given) {
                                event.setXp(answer);
                            }
                        }
                    });
            if (menu instanceof GrindstoneMenu && event.getPlayer().containerMenu != menu) {
                // The window is gone: what a mod leaves as new inputs has no slot to go to.
                event.getPlayer().getInventory().placeItemBackInInventory(event.getNewTopItem());
                event.getPlayer().getInventory().placeItemBackInInventory(event.getNewBottomItem());
                event.setNewTopItem(ItemStack.EMPTY);
                event.setNewBottomItem(ItemStack.EMPTY);
            }
        } catch (Throwable t) {
            failed("block.experience", t);
        }
    }

    private int askGrindstone(
            ServerLevel level, BlockPos pos, int given, AbstractContainerMenu menu) {
        if (!(menu instanceof GrindstoneMenu)) {
            return amount(level, pos, given);
        }
        var previous = ExperienceMixinSupport.consuming(menu.getSlot(0).container);
        try {
            return amount(level, pos, given);
        } finally {
            ExperienceMixinSupport.consuming(previous);
        }
    }

    /** A view of the stack's own slot in the player's inventory. */
    private LiveStack liveStack(ServerPlayer player, ItemStack stack) {
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            if (player.getInventory().getItem(slot) == stack) {
                McInventory home = (McInventory) bridge.wrap(player).inventory();
                return McLiveStack.inPlace(bridge, home, slot, stack, stack.getItem());
            }
        }
        McInventory held = McInventory.ofContainer(bridge, new SimpleContainer(stack), null);
        return McLiveStack.inPlace(bridge, held, 0, stack, stack.getItem());
    }

    private static EquipmentSlotKind slot(EquipmentSlot slot) {
        return switch (slot) {
            case MAINHAND -> EquipmentSlotKind.MAIN_HAND;
            case OFFHAND -> EquipmentSlotKind.OFF_HAND;
            case FEET -> EquipmentSlotKind.FEET;
            case LEGS -> EquipmentSlotKind.LEGS;
            case CHEST -> EquipmentSlotKind.CHEST;
            case HEAD -> EquipmentSlotKind.HEAD;
            case BODY -> null;
        };
    }

    private void failed(String what, Throwable t) {
        if (failures.add(what)) {
            logger.log(
                    System.Logger.Level.WARNING,
                    "Eris experience hook '"
                            + what
                            + "' failed and was skipped (the game goes on): "
                            + t);
        }
    }
}
