// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockRef;
import dev.brms.eris.bridge.Brew;
import dev.brms.eris.bridge.BrewFuel;
import dev.brms.eris.bridge.FurnaceBurn;
import dev.brms.eris.bridge.FurnaceExtract;
import dev.brms.eris.bridge.FurnaceHooks;
import dev.brms.eris.bridge.FurnaceSmelt;
import dev.brms.eris.bridge.FurnaceStart;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.LiveStack;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.RecipeInfo;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.mc1211.platform.FurnaceMixinSupport;
import dev.brms.eris.mc1211.platform.mixin.BrewingStandAccess;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.AbstractCookingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BrewingStandBlockEntity;

/**
 * The furnace and brewing stand hooks of ADR-070 tracks B and M ({@code FurnaceBurnEvent}, {@code
 * FurnaceStartSmeltEvent}, {@code FurnaceSmeltEvent}, {@code FurnaceExtractEvent}, {@code
 * BrewingStandFuelEvent}, {@code BrewEvent}).
 *
 * <p>The tick has read its fuel and its input before a plugin is asked. A handler that removed the
 * block, or put another stack where one of them was, would make the game take from a stack that is
 * nowhere, or overwrite the new one with the remainder of the old fuel, so the tick is then treated
 * as refused: nothing is consumed and the plugins are asked again on the next tick. A brew whose
 * ingredient was replaced or removed is refused too.
 */
final class ErisFurnaceHooks
        implements FurnaceHooks,
                FurnaceMixinSupport.Burn,
                FurnaceMixinSupport.Fuel,
                FurnaceMixinSupport.Brew,
                FurnaceMixinSupport.Extract,
                FurnaceMixinSupport.Start,
                FurnaceMixinSupport.Smelt {

    private static final int INPUT = 0;
    private static final int FURNACE_FUEL = 1;
    private static final int OUTPUT = 2;
    private static final int STAND_FUEL = 4;

    private final ErisGameBridge bridge;
    private final System.Logger logger;
    private final SimpleHookPoint<FurnaceBurn> burnHook;
    private final SimpleHookPoint<FurnaceExtract> extractHook;
    private final SimpleHookPoint<BrewFuel> fuelHook;
    private final SimpleHookPoint<Brew> brewHook;
    private final SimpleHookPoint<FurnaceStart> startHook;
    private final SimpleHookPoint<FurnaceSmelt> smeltHook;
    private final ActivatingHookPoint<FurnaceStart> startActive;
    private final ActivatingHookPoint<FurnaceSmelt> smeltActive;
    private final ActivatingHookPoint<FurnaceBurn> burnActive;
    private final ActivatingHookPoint<FurnaceExtract> extractActive;
    private final ActivatingHookPoint<BrewFuel> fuelActive;
    private final ActivatingHookPoint<Brew> brewActive;
    private final Set<String> failures = ConcurrentHashMap.newKeySet();
    // Guarded by this.
    private boolean closed;

    ErisFurnaceHooks(ErisGameBridge bridge, System.Logger logger) {
        this.bridge = bridge;
        this.logger = logger;
        this.burnHook = new SimpleHookPoint<>("furnace.burn", logger);
        this.extractHook = new SimpleHookPoint<>("furnace.extract", logger);
        this.fuelHook = new SimpleHookPoint<>("brewing.fuel", logger);
        this.brewHook = new SimpleHookPoint<>("brewing.brew", logger);
        this.startHook = new SimpleHookPoint<>("furnace.startSmelt", logger);
        this.smeltHook = new SimpleHookPoint<>("furnace.smelt", logger);
        this.startActive = new ActivatingHookPoint<>(startHook, this::sync);
        this.smeltActive = new ActivatingHookPoint<>(smeltHook, this::sync);
        this.burnActive = new ActivatingHookPoint<>(burnHook, this::sync);
        this.extractActive = new ActivatingHookPoint<>(extractHook, this::sync);
        this.fuelActive = new ActivatingHookPoint<>(fuelHook, this::sync);
        this.brewActive = new ActivatingHookPoint<>(brewHook, this::sync);
    }

    @Override
    public HookPoint<FurnaceBurn> burn() {
        return burnActive;
    }

    @Override
    public HookPoint<FurnaceStart> startSmelt() {
        return startActive;
    }

    @Override
    public HookPoint<FurnaceSmelt> smelt() {
        return smeltActive;
    }

    @Override
    public HookPoint<FurnaceExtract> extract() {
        return extractActive;
    }

    @Override
    public HookPoint<BrewFuel> brewFuel() {
        return fuelActive;
    }

    @Override
    public HookPoint<Brew> brew() {
        return brewActive;
    }

    private synchronized void sync() {
        if (closed) {
            return;
        }
        FurnaceMixinSupport.set(
                burnHook.hasSubscribers() ? this : null,
                fuelHook.hasSubscribers() ? this : null,
                brewHook.hasSubscribers() ? this : null,
                extractHook.hasSubscribers() ? this : null);
        FurnaceMixinSupport.smelting(
                startHook.hasSubscribers() ? this : null, smeltHook.hasSubscribers() ? this : null);
    }

    synchronized void close() {
        closed = true;
        FurnaceMixinSupport.clear(this);
    }

    private void failed(String what, Throwable t) {
        if (failures.add(what)) {
            logger.log(
                    System.Logger.Level.WARNING,
                    "Eris furnace hook '"
                            + what
                            + "' failed and was skipped (the game goes on): "
                            + t);
        }
    }

    @Override
    public FurnaceMixinSupport.BurnAnswer burn(
            AbstractFurnaceBlockEntity furnace, ItemStack fuel, int ticks) {
        try {
            ServerLevel level = serverLevel(furnace.getLevel());
            if (level == null || !burnHook.hasSubscribers()) {
                return null;
            }
            LiveStack live = inventory(level, furnace).live(FURNACE_FUEL);
            ItemStack input = furnace.getItem(INPUT);
            FurnaceBurn payload =
                    new FurnaceBurn(
                            ref(level, furnace.getBlockPos()),
                            live,
                            Math.max(0, ticks),
                            true,
                            true);
            int before = payload.ticks();
            burnHook.fire(payload);
            boolean keep = !payload.consume() || !payload.burning();
            if (payload.cancelled()
                    || furnace.isRemoved()
                    || furnace.getItem(INPUT) != input
                    || input.isEmpty()
                    || (!keep && (furnace.getItem(FURNACE_FUEL) != fuel || fuel.isEmpty()))) {
                return new FurnaceMixinSupport.BurnAnswer(0, false);
            }
            int decided = payload.ticks() == before ? ticks : payload.ticks();
            return new FurnaceMixinSupport.BurnAnswer(decided, keep);
        } catch (Throwable t) {
            failed("burn", t);
            return null;
        }
    }

    @Override
    public int start(AbstractFurnaceBlockEntity furnace, RecipeHolder<?> recipe, int totalTicks) {
        try {
            ServerLevel level = serverLevel(furnace.getLevel());
            if (level == null || !startHook.hasSubscribers()) {
                return totalTicks;
            }
            ItemStack input = furnace.getItem(INPUT);
            RecipeInfo.Cooking info = McCookingRecipes.info(bridge, level, recipe, input);
            if (info == null) {
                return totalTicks;
            }
            FurnaceStart payload =
                    new FurnaceStart(
                            ref(level, furnace.getBlockPos()),
                            inventory(level, furnace).live(INPUT),
                            info,
                            totalTicks);
            startHook.fire(payload);
            return furnace.isRemoved() || replaced(furnace, input) ? -1 : payload.totalTicks();
        } catch (Throwable t) {
            failed("startSmelt", t);
            return totalTicks;
        }
    }

    @Override
    public FurnaceMixinSupport.SmeltAnswer smelt(
            AbstractFurnaceBlockEntity furnace, RecipeHolder<?> recipe) {
        try {
            ServerLevel level = serverLevel(furnace.getLevel());
            if (level == null
                    || !smeltHook.hasSubscribers()
                    || !(recipe.value() instanceof AbstractCookingRecipe cooking)) {
                return null;
            }
            ItemStack input = furnace.getItem(INPUT);
            RecipeInfo.Cooking info = McCookingRecipes.info(bridge, level, recipe, input);
            ItemSnapshot shown =
                    bridge.itemCodec()
                            .snapshot(
                                    cooking.assemble(
                                            new SingleRecipeInput(input), level.registryAccess()));
            FurnaceSmelt payload =
                    new FurnaceSmelt(
                            ref(level, furnace.getBlockPos()),
                            inventory(level, furnace).live(INPUT),
                            info,
                            shown);
            return afterSmelt(furnace, input, shown, payload);
        } catch (Throwable t) {
            failed("smelt", t);
            return null;
        }
    }

    /**
     * Asks the plugins and reads their answer. From here on a failure is a refusal and never null:
     * the handlers may have changed the furnace, and null would skip the checks on what they left.
     */
    private FurnaceMixinSupport.SmeltAnswer afterSmelt(
            AbstractFurnaceBlockEntity furnace,
            ItemStack input,
            ItemSnapshot shown,
            FurnaceSmelt payload) {
        try {
            smeltHook.fire(payload);
            // The game reads the input after the plugins and takes one whatever it places.
            if (payload.cancelled() || furnace.isRemoved() || replaced(furnace, input)) {
                return new FurnaceMixinSupport.SmeltAnswer(true, null);
            }
            if (payload.result() == shown) {
                return new FurnaceMixinSupport.SmeltAnswer(false, null);
            }
            ItemStack result = bridge.itemCodec().toStack(payload.result());
            return fits(furnace, result)
                    ? new FurnaceMixinSupport.SmeltAnswer(false, result)
                    : new FurnaceMixinSupport.SmeltAnswer(true, null);
        } catch (Throwable t) {
            failed("smelt", t);
            return new FurnaceMixinSupport.SmeltAnswer(true, null);
        }
    }

    /** Whether the input the tick read is gone: another item in its place, or none. */
    private static boolean replaced(AbstractFurnaceBlockEntity furnace, ItemStack input) {
        ItemStack now = furnace.getItem(INPUT);
        return now.isEmpty() || (now != input && !ItemStack.isSameItemSameComponents(now, input));
    }

    /**
     * Whether the game can put a plugin's result into the output: it takes the input first and
     * places what it can, so a result that does not stack or goes over the limit would be lost.
     */
    private static boolean fits(AbstractFurnaceBlockEntity furnace, ItemStack result) {
        if (result.isEmpty()) {
            return true;
        }
        ItemStack output = furnace.getItem(OUTPUT);
        int limit = Math.min(furnace.getMaxStackSize(), result.getMaxStackSize());
        if (output.isEmpty()) {
            return result.getCount() <= limit;
        }
        return ItemStack.isSameItemSameComponents(output, result)
                && output.getCount() + result.getCount() <= limit;
    }

    @Override
    public FurnaceMixinSupport.FuelAnswer fuel(BrewingStandBlockEntity stand, ItemStack fuel) {
        try {
            ServerLevel level = serverLevel(stand.getLevel());
            if (level == null || !fuelHook.hasSubscribers()) {
                return null;
            }
            BrewFuel payload =
                    new BrewFuel(
                            ref(level, stand.getBlockPos()),
                            inventory(level, stand).live(STAND_FUEL),
                            20,
                            true);
            fuelHook.fire(payload);
            if (payload.cancelled()
                    || stand.isRemoved()
                    || (payload.consume()
                            && (stand.getItem(STAND_FUEL) != fuel || fuel.isEmpty()))) {
                return new FurnaceMixinSupport.FuelAnswer(0, false);
            }
            return new FurnaceMixinSupport.FuelAnswer(payload.power(), payload.consume());
        } catch (Throwable t) {
            failed("brewFuel", t);
            return null;
        }
    }

    @Override
    public FurnaceMixinSupport.BrewAnswer brew(
            Level world, BlockPos pos, NonNullList<ItemStack> items) {
        try {
            ServerLevel level = serverLevel(world);
            if (level == null
                    || !brewHook.hasSubscribers()
                    || !(level.getBlockEntity(pos) instanceof BrewingStandBlockEntity stand)) {
                return null;
            }
            ItemStack ingredient = items.get(3);
            List<ItemSnapshot> computed = new ArrayList<>(3);
            for (int i = 0; i < 3; i++) {
                computed.add(
                        bridge.itemCodec()
                                .snapshot(level.potionBrewing().mix(items.get(3), items.get(i))));
            }
            Brew payload =
                    new Brew(
                            ref(level, pos),
                            inventory(level, stand),
                            ((BrewingStandAccess) stand).eris$fuel(),
                            computed);
            return afterBrew(stand, items, ingredient, computed, payload);
        } catch (Throwable t) {
            failed("brew", t);
            return null;
        }
    }

    /** As {@link #afterSmelt}: once the plugins are asked, a failure refuses the brew. */
    private FurnaceMixinSupport.BrewAnswer afterBrew(
            BrewingStandBlockEntity stand,
            NonNullList<ItemStack> items,
            ItemStack ingredient,
            List<ItemSnapshot> computed,
            Brew payload) {
        try {
            brewHook.fire(payload);
            // The game reads the ingredient after the plugins: another stack in its place would
            // be eaten, and results would come from an empty one for free. It reads the list it
            // had before them, which a reload of the stand's data leaves behind.
            if (payload.cancelled()
                    || stand.isRemoved()
                    || items.get(3) != ingredient
                    || stand.getItem(3) != ingredient
                    || ingredient.isEmpty()) {
                return new FurnaceMixinSupport.BrewAnswer(true, null);
            }
            ItemStack[] edits = null;
            for (int i = 0; i < 3; i++) {
                ItemSnapshot now = payload.results().get(i);
                if (now != computed.get(i)) {
                    if (edits == null) {
                        edits = new ItemStack[3];
                    }
                    edits[i] = bridge.itemCodec().toStack(now);
                }
            }
            return new FurnaceMixinSupport.BrewAnswer(false, edits);
        } catch (Throwable t) {
            failed("brew", t);
            return new FurnaceMixinSupport.BrewAnswer(true, null);
        }
    }

    @Override
    public int experience(FurnaceMixinSupport.Taking taking, int experience) {
        try {
            ServerLevel level = serverLevel(taking.furnace().getLevel());
            if (level == null || !extractHook.hasSubscribers()) {
                return experience;
            }
            FurnaceExtract payload =
                    new FurnaceExtract(
                            ref(level, taking.furnace().getBlockPos()),
                            bridge.wrap(taking.player()),
                            bridge.itemCodec().snapshot(taking.item()),
                            taking.amount(),
                            experience);
            extractHook.fire(payload);
            return payload.experience();
        } catch (Throwable t) {
            failed("extract", t);
            return experience;
        }
    }

    private McInventory inventory(ServerLevel level, BlockEntity entity) {
        BlockPos pos = entity.getBlockPos();
        return McInventory.ofBlock(
                bridge,
                (net.minecraft.world.Container) entity,
                new LocationRecord(
                        level.dimension().location().toString(),
                        pos.getX(),
                        pos.getY(),
                        pos.getZ(),
                        0,
                        0));
    }

    /** The level while this is its server thread, else null: the hook is then left alone. */
    private ServerLevel serverLevel(Level level) {
        return level instanceof ServerLevel server
                        && bridge.server().isSameThread()
                        && !PromotionGuard.active()
                ? server
                : null;
    }

    private static BlockRef ref(ServerLevel level, BlockPos pos) {
        return new BlockRef(
                level.dimension().location().toString(),
                new BlockCoord(pos.getX(), pos.getY(), pos.getZ()));
    }
}
