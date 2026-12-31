// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockRef;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.EntityShear;
import dev.brms.eris.bridge.EquipmentSlotKind;
import dev.brms.eris.bridge.FishingHookBridge;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.PlayerFish;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.mc1211.platform.ShearFishMixinSupport;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.dispenser.BlockSource;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.MushroomCow;
import net.minecraft.world.entity.animal.Sheep;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.storage.loot.BuiltInLootTables;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;

/**
 * The shearing and fishing hooks of ADR-043 (sections 6 and 7), decided at the action site after
 * every mod had its say, so a cancel is final. Each switch ({@link ShearFishMixinSupport}) is on
 * only while a plugin listens to its event.
 */
final class ErisShearFishHooks
        implements ShearFishMixinSupport.Shears, ShearFishMixinSupport.Fishing {

    private final ErisGameBridge bridge;
    private final System.Logger logger;
    private final SimpleHookPoint<EntityShear> shearHook;
    private final SimpleHookPoint<PlayerFish> fishHook;
    private final ActivatingHookPoint<EntityShear> shearActive;
    private final ActivatingHookPoint<PlayerFish> fishActive;
    private final Set<String> failures = ConcurrentHashMap.newKeySet();
    // Guarded by this.
    private boolean closed;

    ErisShearFishHooks(ErisGameBridge bridge, System.Logger logger) {
        this.bridge = bridge;
        this.logger = logger;
        this.shearHook = new SimpleHookPoint<>("entity.shear", logger);
        this.fishHook = new SimpleHookPoint<>("player.fish", logger);
        this.shearActive = new ActivatingHookPoint<>(shearHook, this::sync);
        this.fishActive = new ActivatingHookPoint<>(fishHook, this::sync);
    }

    HookPoint<EntityShear> shear() {
        return shearActive;
    }

    HookPoint<PlayerFish> fish() {
        return fishActive;
    }

    private synchronized void sync() {
        if (closed) {
            return;
        }
        ShearFishMixinSupport.set(
                shearHook.hasSubscribers() ? this : null, fishHook.hasSubscribers() ? this : null);
    }

    synchronized void close() {
        closed = true;
        ShearFishMixinSupport.clear(this);
    }

    private void failed(String what, Throwable t) {
        if (failures.add(what)) {
            logger.log(
                    System.Logger.Level.WARNING,
                    "Eris " + what + " hook failed and was skipped (the game goes on): " + t);
        }
    }

    // --- shearing ---------------------------------------------------------------------------

    @Override
    public ShearFishMixinSupport.Shear byPlayer(
            ServerPlayer player, InteractionHand hand, LivingEntity entity, ItemStack shears) {
        try {
            if (!shearHook.hasSubscribers()) {
                return null;
            }
            return fire(
                    EntityShear.byPlayer(
                            bridge.wrap(player),
                            bridge.entity(entity),
                            hand == InteractionHand.OFF_HAND,
                            () -> snapshot(shears),
                            () -> forecast(entity)));
        } catch (Throwable t) {
            failed("shear", t);
            return null;
        }
    }

    @Override
    public ShearFishMixinSupport.Shear byDispenser(
            BlockSource source, LivingEntity entity, ItemStack shears) {
        try {
            if (!shearHook.hasSubscribers() || PromotionGuard.active()) {
                return null;
            }
            BlockPos at = source.pos();
            BlockRef dispenser =
                    new BlockRef(
                            source.level().dimension().location().toString(),
                            new BlockCoord(at.getX(), at.getY(), at.getZ()));
            return fire(
                    EntityShear.byDispenser(
                            dispenser,
                            bridge.entity(entity),
                            () -> snapshot(shears),
                            () -> forecast(entity)));
        } catch (Throwable t) {
            failed("shear", t);
            return null;
        }
    }

    private ShearFishMixinSupport.Shear fire(EntityShear payload) {
        shearHook.fire(payload);
        if (payload.cancelled()) {
            return new ShearFishMixinSupport.Shear(true, null);
        }
        if (!payload.dropsEdited()) {
            return null;
        }
        List<ItemStack> drops = new ArrayList<>();
        for (ItemSnapshot drop : payload.drops()) {
            ItemStack stack = bridge.itemCodec().toStack(drop);
            if (!stack.isEmpty()) {
                drops.add(stack);
            }
        }
        return new ShearFishMixinSupport.Shear(false, drops);
    }

    private ItemSnapshot snapshot(ItemStack stack) {
        return bridge.itemCodec().snapshot(stack.copy());
    }

    /**
     * What the game's own entities are expected to drop, without touching the entity or its random
     * source; a mod's entity gives an empty list (ADR-043 section 6).
     */
    private List<ItemSnapshot> forecast(LivingEntity entity) {
        List<ItemSnapshot> drops = new ArrayList<>();
        if (entity.getType() == EntityType.SHEEP && entity instanceof Sheep sheep) {
            ItemStack wool =
                    new ItemStack(
                            BuiltInRegistries.ITEM.get(
                                    ResourceLocation.withDefaultNamespace(
                                            sheep.getColor().getName() + "_wool")));
            for (int i = 1 + RandomSource.create().nextInt(3); i > 0; i--) {
                drops.add(snapshot(wool));
            }
        } else if (entity.getType() == EntityType.MOOSHROOM && entity instanceof MushroomCow cow) {
            ItemStack mushroom =
                    new ItemStack(
                            cow.getVariant() == MushroomCow.MushroomType.BROWN
                                    ? Items.BROWN_MUSHROOM
                                    : Items.RED_MUSHROOM);
            for (int i = 0; i < 5; i++) {
                drops.add(snapshot(mushroom));
            }
        } else if (entity.getType() == EntityType.SNOW_GOLEM) {
            drops.add(snapshot(new ItemStack(Items.CARVED_PUMPKIN)));
        } else if (entity.getType() == EntityType.BOGGED
                && entity.level() instanceof ServerLevel level) {
            LootParams params =
                    new LootParams.Builder(level)
                            .withParameter(LootContextParams.ORIGIN, entity.position())
                            .withParameter(LootContextParams.THIS_ENTITY, entity)
                            .create(LootContextParamSets.SHEARING);
            for (ItemStack stack :
                    level.getServer()
                            .reloadableRegistries()
                            .getLootTable(BuiltInLootTables.BOGGED_SHEAR)
                            .getRandomItems(params, RandomSource.create().nextLong())) {
                drops.add(snapshot(stack));
            }
        }
        return drops;
    }

    // --- fishing ----------------------------------------------------------------------------

    private FishingHookBridge hook(FishingHook hook) {
        return (FishingHookBridge) bridge.entity(hook);
    }

    private PlayerFish payload(
            ServerPlayer player,
            PlayerFish.State state,
            FishingHook hook,
            EntityBridge caught,
            EquipmentSlotKind hand,
            int experience) {
        return new PlayerFish(
                bridge.wrap(player),
                state,
                hook(hook),
                Optional.ofNullable(caught),
                Optional.ofNullable(hand),
                experience);
    }

    private static EquipmentSlotKind hand(ServerPlayer player, ItemStack rod) {
        return rod == player.getMainHandItem()
                ? EquipmentSlotKind.MAIN_HAND
                : EquipmentSlotKind.OFF_HAND;
    }

    /** A step the player does not cause, or a cast: asks and answers whether it is refused. */
    private boolean asked(FishingHook hook, PlayerFish.State state, EquipmentSlotKind hand) {
        try {
            ServerPlayer player = ShearFishMixinSupport.owner(hook);
            if (player == null || !fishHook.hasSubscribers() || PromotionGuard.active()) {
                return false;
            }
            ServerLevel level = player.serverLevel();
            boolean capturing = level.captureBlockSnapshots;
            level.captureBlockSnapshots = false;
            try {
                PlayerFish payload = payload(player, state, hook, null, hand, 0);
                fishHook.fire(payload);
                return payload.cancelled();
            } finally {
                level.captureBlockSnapshots = capturing;
            }
        } catch (Throwable t) {
            failed("fishing", t);
            return false;
        }
    }

    @Override
    public boolean refusesCast(ServerPlayer player, FishingHook hook, InteractionHand hand) {
        return asked(
                hook,
                PlayerFish.State.FISHING,
                hand == InteractionHand.OFF_HAND
                        ? EquipmentSlotKind.OFF_HAND
                        : EquipmentSlotKind.MAIN_HAND);
    }

    @Override
    public boolean refusesLure(FishingHook hook) {
        return asked(hook, PlayerFish.State.LURED, null);
    }

    @Override
    public boolean refusesBite(FishingHook hook) {
        return asked(hook, PlayerFish.State.BITE, null);
    }

    @Override
    public void failedAttempt(FishingHook hook) {
        asked(hook, PlayerFish.State.FAILED_ATTEMPT, null);
    }

    @Override
    public boolean refusesReel(FishingHook hook, ItemStack rod, boolean biting) {
        try {
            ServerPlayer player = ShearFishMixinSupport.owner(hook);
            if (player == null || !fishHook.hasSubscribers()) {
                return false;
            }
            PlayerFish.State state;
            EntityBridge caught = null;
            if (hook.getHookedIn() != null) {
                state = PlayerFish.State.CAUGHT_ENTITY;
                caught = bridge.entity(hook.getHookedIn());
            } else if (biting) {
                return false;
            } else {
                state = hook.onGround() ? PlayerFish.State.IN_GROUND : PlayerFish.State.REEL_IN;
            }
            ServerLevel level = player.serverLevel();
            boolean capturing = level.captureBlockSnapshots;
            level.captureBlockSnapshots = false;
            try {
                PlayerFish payload = payload(player, state, hook, caught, hand(player, rod), 0);
                fishHook.fire(payload);
                return payload.cancelled();
            } finally {
                level.captureBlockSnapshots = capturing;
            }
        } catch (Throwable t) {
            failed("fishing", t);
            return false;
        }
    }

    @Override
    public ShearFishMixinSupport.Catch catching(
            FishingHook hook, ItemStack rod, List<ItemStack> loot) {
        try {
            ServerPlayer player = ShearFishMixinSupport.owner(hook);
            if (player == null || !fishHook.hasSubscribers()) {
                return null;
            }
            ServerLevel level = player.serverLevel();
            boolean capturing = level.captureBlockSnapshots;
            level.captureBlockSnapshots = false;
            try {
                // One refusal refuses the whole catch: nothing is spawned before all were asked.
                List<ShearFishMixinSupport.Caught> items = new ArrayList<>(loot.size());
                for (ItemStack stack : loot) {
                    if (stack.isEmpty()) {
                        continue;
                    }
                    ItemEntity entity =
                            new ItemEntity(level, hook.getX(), hook.getY(), hook.getZ(), stack);
                    PlayerFish payload =
                            payload(
                                    player,
                                    PlayerFish.State.CAUGHT_FISH,
                                    hook,
                                    bridge.entity(entity),
                                    hand(player, rod),
                                    hook.getRandom().nextInt(6) + 1);
                    fishHook.fire(payload);
                    if (payload.cancelled()) {
                        return new ShearFishMixinSupport.Catch(true, List.of());
                    }
                    items.add(
                            new ShearFishMixinSupport.Caught(stack, entity, payload.experience()));
                }
                return new ShearFishMixinSupport.Catch(false, items);
            } finally {
                level.captureBlockSnapshots = capturing;
            }
        } catch (Throwable t) {
            failed("fishing", t);
            return null;
        }
    }
}
