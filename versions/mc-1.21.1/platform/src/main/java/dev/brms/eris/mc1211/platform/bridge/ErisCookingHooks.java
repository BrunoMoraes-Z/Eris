// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockRef;
import dev.brms.eris.bridge.CampfireCook;
import dev.brms.eris.bridge.Compost;
import dev.brms.eris.bridge.CookStart;
import dev.brms.eris.bridge.CrafterCraft;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.RecipeInfo;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.mc1211.platform.CookingMixinSupport;
import dev.brms.eris.mc1211.platform.FurnaceMixinSupport;
import dev.brms.eris.mc1211.platform.mixin.BrewingStandAccess;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Containers;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CampfireCookingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.ComposterBlock;
import net.minecraft.world.level.block.entity.BrewingStandBlockEntity;
import net.minecraft.world.level.block.entity.CampfireBlockEntity;
import net.minecraft.world.level.block.entity.CrafterBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.util.FakePlayer;

/**
 * The composter, brewing start, campfire and crafter hooks (ADR-071 I7): {@code CompostItemEvent},
 * {@code EntityCompostItemEvent}, {@code BrewingStartEvent}, {@code CampfireStartEvent}, {@code
 * BlockCookEvent} and {@code CrafterCraftEvent}. Every question comes before a stack moves. A
 * handler that removed or changed what was asked about counts as a refusal where the event can be
 * refused, and nothing the game would take is left in a block that is gone. Nothing is asked inside
 * a chunk promotion ({@link PromotionGuard}).
 */
final class ErisCookingHooks implements CookingMixinSupport.Handler {

    private static final int BREW_INGREDIENT = 3;
    // The time the game starts a brew with.
    private static final int BREW_TICKS = 400;

    private final ErisGameBridge bridge;
    private final SimpleHookPoint<Compost> compostHook;
    private final SimpleHookPoint<CookStart> startHook;
    private final SimpleHookPoint<CampfireCook> cookHook;
    private final SimpleHookPoint<CrafterCraft> crafterHook;
    private final ActivatingHookPoint<Compost> compostActive;
    private final ActivatingHookPoint<CookStart> startActive;
    private final ActivatingHookPoint<CampfireCook> cookActive;
    private final ActivatingHookPoint<CrafterCraft> crafterActive;
    private final System.Logger logger;
    private final Set<String> failures = ConcurrentHashMap.newKeySet();
    // Server thread only: what is being asked about, so a change made from inside an event at the
    // same place does not ask again (ADR-070 rule 6).
    private final Set<BlockRef> composting = new HashSet<>();
    private final Set<BlockRef> starting = new HashSet<>();
    private final Set<BlockRef> crafting = new HashSet<>();
    // Guarded by this.
    private boolean closed;

    ErisCookingHooks(ErisGameBridge bridge, System.Logger logger) {
        this.bridge = bridge;
        this.logger = logger;
        this.compostHook = new SimpleHookPoint<>("block.compost", logger);
        this.startHook = new SimpleHookPoint<>("block.cookStart", logger);
        this.cookHook = new SimpleHookPoint<>("block.campfireCook", logger);
        this.crafterHook = new SimpleHookPoint<>("block.crafter", logger);
        this.compostActive = new ActivatingHookPoint<>(compostHook, this::sync);
        this.startActive = new ActivatingHookPoint<>(startHook, this::sync);
        this.cookActive = new ActivatingHookPoint<>(cookHook, this::sync);
        this.crafterActive = new ActivatingHookPoint<>(crafterHook, this::sync);
    }

    HookPoint<Compost> compost() {
        return compostActive;
    }

    HookPoint<CookStart> cookStart() {
        return startActive;
    }

    HookPoint<CampfireCook> campfireCooked() {
        return cookActive;
    }

    HookPoint<CrafterCraft> crafter() {
        return crafterActive;
    }

    private synchronized void sync() {
        if (closed) {
            return;
        }
        CookingMixinSupport.set(
                compostHook.hasSubscribers() ? this : null,
                startHook.hasSubscribers() ? this : null,
                cookHook.hasSubscribers() ? this : null,
                crafterHook.hasSubscribers() ? this : null);
    }

    synchronized void close() {
        closed = true;
        CookingMixinSupport.clear(this);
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

    private static boolean gone(Entity entity) {
        return !entity.isAlive()
                || entity.isRemoved()
                || (entity instanceof ServerPlayer player
                        && !(player instanceof FakePlayer)
                        && player.hasDisconnected());
    }

    private static boolean holds(Entity entity, ItemStack stack) {
        return entity instanceof LivingEntity living
                && (living.getMainHandItem() == stack || living.getOffhandItem() == stack);
    }

    // --- composter ------------------------------------------------------------------------

    /** As the game's own condition: the first item of an empty composter always counts. */
    private static boolean roll(LevelAccessor level, BlockState state, float chance) {
        double roll = level.getRandom().nextDouble();
        return (state.getValue(ComposterBlock.LEVEL) == 0 && chance > 0) || roll < chance;
    }

    private Compost ask(
            ServerLevel level,
            BlockPos pos,
            ItemStack stack,
            Optional<EntityBridge> entity,
            boolean raises) {
        return new Compost(ref(level, pos), bridge.itemCodec().snapshot(stack), entity, raises);
    }

    @Override
    public Boolean entityCompost(
            Level world,
            BlockPos pos,
            BlockState state,
            ItemStack stack,
            Entity entity,
            float chance) {
        boolean raises = roll(world, state, chance);
        boolean asked = false;
        try {
            if (!(world instanceof ServerLevel level) || !asks(compostHook, level)) {
                return raises;
            }
            // A handler broke the composter in an earlier call with this state, as in the
            // villager's loop: the game would write it back.
            if (level.getBlockState(pos) != state) {
                return null;
            }
            BlockRef at = ref(level, pos);
            if (!composting.add(at)) {
                return raises;
            }
            try {
                boolean machine = entity instanceof FakePlayer;
                boolean held = holds(entity, stack);
                ItemStack before = stack.copy();
                Compost payload =
                        ask(
                                level,
                                pos,
                                stack,
                                machine ? Optional.empty() : Optional.of(bridge.entity(entity)),
                                raises);
                asked = true;
                compostHook.fire(payload);
                if (payload.cancelled()
                        || level.getBlockState(pos) != state
                        || !ItemStack.matches(stack, before)
                        || (held && !holds(entity, stack))
                        || (!machine && gone(entity))) {
                    return null;
                }
                return payload.raises();
            } finally {
                composting.remove(at);
            }
        } catch (Throwable t) {
            failed("compost", t);
            return asked ? null : raises;
        }
    }

    @Override
    public float compost(
            LevelAccessor world,
            BlockPos pos,
            BlockState state,
            ItemStack stack,
            Entity entity,
            float chance) {
        try {
            if (!(world instanceof ServerLevel level) || !asks(compostHook, level)) {
                return chance;
            }
            BlockRef at = ref(level, pos);
            if (!composting.add(at)) {
                return chance;
            }
            try {
                BlockState current = level.getBlockState(pos);
                ItemStack one = stack.copyWithCount(1);
                Compost payload =
                        ask(level, pos, stack, Optional.empty(), roll(level, state, chance));
                compostHook.fire(payload);
                if (level.getBlockState(pos) != current) {
                    // The hopper has given the item up: it lies where the composter was.
                    // Not popResource, which drops nothing with doTileDrops off.
                    Containers.dropItemStack(level, pos.getX(), pos.getY(), pos.getZ(), one);
                    return -1;
                }
                return payload.raises() ? 2 : -1;
            } finally {
                composting.remove(at);
            }
        } catch (Throwable t) {
            failed("compost", t);
            return chance;
        }
    }

    // --- brewing and campfire -------------------------------------------------------------

    @Override
    public int brewStart(BrewingStandBlockEntity stand, int fuel) {
        boolean asked = false;
        try {
            if (!(stand.getLevel() instanceof ServerLevel level) || !asks(startHook, level)) {
                return fuel;
            }
            // Ingredient and bottles as the game read them.
            ItemStack[] copies = new ItemStack[BREW_INGREDIENT + 1];
            for (int i = 0; i < copies.length; i++) {
                copies[i] = stand.getItem(i).copy();
            }
            CookStart payload =
                    new CookStart(
                            ref(level, stand.getBlockPos()),
                            CookStart.Kind.BREWING,
                            bridge.itemCodec().snapshot(stand.getItem(BREW_INGREDIENT)),
                            Optional.empty(),
                            BREW_TICKS,
                            BREW_TICKS);
            asked = true;
            startHook.fire(payload);
            // The tick writes the stand's block state later: not of a stand a plugin removed.
            FurnaceMixinSupport.noteRemoved(stand);
            if (stand.isRemoved()) {
                return 0;
            }
            for (int i = 0; i < copies.length; i++) {
                if (!ItemStack.matches(stand.getItem(i), copies[i])) {
                    return 0;
                }
            }
            int left = ((BrewingStandAccess) stand).eris$fuel();
            if (left > 0) {
                CookingMixinSupport.brewTimeAnswered(payload.total());
            }
            return left;
        } catch (Throwable t) {
            failed("cookStart", t);
            return asked ? 0 : fuel;
        }
    }

    private RecipeHolder<CampfireCookingRecipe> campfireRecipe(ServerLevel level, ItemStack input) {
        return level.getRecipeManager()
                .getRecipeFor(RecipeType.CAMPFIRE_COOKING, new SingleRecipeInput(input), level)
                .orElse(null);
    }

    @Override
    public int campfireStart(
            CampfireBlockEntity campfire, LivingEntity entity, ItemStack stack, int ticks) {
        boolean asked = false;
        try {
            if (!(campfire.getLevel() instanceof ServerLevel level)
                    || !asks(startHook, level)
                    || stack.isEmpty()
                    || campfire.getItems().stream().noneMatch(ItemStack::isEmpty)) {
                return ticks;
            }
            RecipeHolder<CampfireCookingRecipe> holder = campfireRecipe(level, stack);
            RecipeInfo.Cooking info =
                    holder == null ? null : McCookingRecipes.info(bridge, level, holder, stack);
            // A mod may put something on that nothing cooks; the event needs a recipe.
            if (info == null) {
                return ticks;
            }
            BlockPos pos = campfire.getBlockPos();
            BlockRef at = ref(level, pos);
            if (!starting.add(at)) {
                return ticks;
            }
            try {
                BlockState state = level.getBlockState(pos);
                ItemStack before = stack.copy();
                boolean held = entity != null && holds(entity, stack);
                CookStart payload =
                        new CookStart(
                                at,
                                CookStart.Kind.CAMPFIRE,
                                bridge.itemCodec().snapshot(stack),
                                Optional.of(info),
                                ticks,
                                ticks);
                asked = true;
                startHook.fire(payload);
                if (level.getBlockState(pos) != state
                        || level.getBlockEntity(pos) != campfire
                        || !ItemStack.matches(stack, before)
                        || (held && (!holds(entity, stack) || gone(entity)))) {
                    return -1;
                }
                return payload.total();
            } finally {
                starting.remove(at);
            }
        } catch (Throwable t) {
            failed("cookStart", t);
            return asked ? -1 : ticks;
        }
    }

    @Override
    public ItemStack campfireCook(
            Level world,
            BlockPos pos,
            CampfireBlockEntity campfire,
            ItemStack source,
            ItemStack result) {
        boolean asked = false;
        try {
            if (!(world instanceof ServerLevel level) || !asks(cookHook, level)) {
                return result;
            }
            RecipeHolder<CampfireCookingRecipe> holder = campfireRecipe(level, source);
            RecipeInfo.Cooking info =
                    holder == null ? null : McCookingRecipes.info(bridge, level, holder, source);
            // Without a recipe the input comes back as it is, and there is no payload for it.
            if (info == null) {
                return result;
            }
            BlockState state = level.getBlockState(pos);
            ItemStack before = source.copy();
            ItemSnapshot shown = bridge.itemCodec().snapshot(result);
            CampfireCook payload =
                    new CampfireCook(
                            ref(level, pos), bridge.itemCodec().snapshot(source), info, shown);
            asked = true;
            cookHook.fire(payload);
            if (payload.cancelled()
                    || level.getBlockState(pos) != state
                    || level.getBlockEntity(pos) != campfire
                    || !contains(campfire.getItems(), source)
                    || !ItemStack.matches(source, before)) {
                return null;
            }
            return shown.equals(payload.result())
                    ? result
                    : bridge.itemCodec().toStack(payload.result());
        } catch (Throwable t) {
            failed("campfireCook", t);
            return asked ? null : result;
        }
    }

    private static boolean contains(List<ItemStack> items, ItemStack stack) {
        for (ItemStack item : items) {
            if (item == stack) {
                return true;
            }
        }
        return false;
    }

    // --- crafter --------------------------------------------------------------------------

    @Override
    public ItemStack craft(
            ServerLevel level, BlockPos pos, RecipeHolder<?> recipe, ItemStack result) {
        boolean asked = false;
        try {
            if (!asks(crafterHook, level)
                    || !(level.getBlockEntity(pos) instanceof CrafterBlockEntity crafterEntity)) {
                return result;
            }
            BlockRef at = ref(level, pos);
            if (!crafting.add(at)) {
                return result;
            }
            try {
                BlockState state = level.getBlockState(pos);
                List<ItemStack> grid = crafterEntity.getItems();
                ItemStack[] stacks = grid.toArray(ItemStack[]::new);
                ItemStack[] copies = new ItemStack[stacks.length];
                for (int i = 0; i < stacks.length; i++) {
                    copies[i] = stacks[i].copy();
                }
                ItemSnapshot shown = bridge.itemCodec().snapshot(result);
                CrafterCraft payload = new CrafterCraft(at, recipe.id().toString(), shown);
                asked = true;
                crafterHook.fire(payload);
                if (payload.cancelled()
                        || level.getBlockState(pos) != state
                        || level.getBlockEntity(pos) != crafterEntity
                        || changed(crafterEntity.getItems(), stacks, copies)) {
                    return null;
                }
                if (shown.equals(payload.result())) {
                    return result;
                }
                ItemStack edited = bridge.itemCodec().toStack(payload.result());
                if (edited.getCount() > Item.ABSOLUTE_MAX_STACK_SIZE) {
                    edited.setCount(Item.ABSOLUTE_MAX_STACK_SIZE);
                }
                return edited;
            } finally {
                crafting.remove(at);
            }
        } catch (Throwable t) {
            failed("crafter", t);
            return asked ? null : result;
        }
    }

    /** The game takes one from whatever lies in the grid afterwards. */
    private static boolean changed(List<ItemStack> grid, ItemStack[] stacks, ItemStack[] copies) {
        for (int i = 0; i < stacks.length; i++) {
            ItemStack now = grid.get(i);
            if (now != stacks[i] || !ItemStack.matches(now, copies[i])) {
                return true;
            }
        }
        return false;
    }
}
