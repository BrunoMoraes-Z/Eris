// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.ConfiguredFeature;
import net.neoforged.neoforge.common.util.BlockSnapshot;

/**
 * Entry of the tree and bone meal Mixins into the bridge (ADR-064). The handler is null unless a
 * plugin listens to {@code StructureGrowEvent} or {@code BlockFertilizeEvent}; nothing is then
 * recorded and no capture is switched on.
 *
 * <p>Separate from {@link PlacementFrames}, which exists only while a plugin listens to placements:
 * a use of an item inside {@code CommonHooks#onPlaceItemIntoWorld} gets a {@link Use} here, which
 * the bone meal sites mark. Server thread only.
 *
 * <p>What spawns while bone meal or a growth runs (drops of broken plants and of emptied
 * containers, experience) is held back: a refusal would otherwise leave it on top of the restored
 * blocks.
 */
public final class BoneMealSupport {

    /** The plugin side. It never throws for a plugin's fault. */
    public interface Trees {
        /** Whether an event fires for a change that grew a feature, or bone meal made. */
        boolean wants(boolean grew, boolean fertilizing);

        /**
         * The captured blocks of a use of bone meal by an item, before NeoForge reports them. A
         * removed block is taken out of {@code snapshots}. Returns whether the use is refused.
         */
        boolean useRefused(
                ServerLevel level, Use use, Player player, List<BlockSnapshot> snapshots);

        /**
         * Runs bone meal that no placement captures (dispenser, villager, machine). Returns whether
         * it was refused; nothing is then changed.
         */
        boolean bonemeal(
                ServerLevel level, Use use, Player player, boolean dispenser, Runnable action);

        /**
         * Runs a natural growth, after the game removed the sapling at {@code saplings}. Returns
         * what {@code place} answered, or false when refused.
         */
        boolean natural(
                ServerLevel level,
                BlockPos pos,
                BlockState sapling,
                List<BlockPos> saplings,
                ConfiguredFeature<?, ?> feature,
                BooleanSupplier place);
    }

    /** One use of an item, or one bone meal without one. */
    public static final class Use {
        private final Use previous;
        private final UseOnContext context;
        private BlockPos at;
        private boolean bonemealed;
        private int grown;
        private String feature;
        private String earlierFeature;
        // Entities that spawned while the bone meal ran, not yet in the level.
        private final List<Entity> held = new ArrayList<>(0);

        private Use(Use previous, UseOnContext context) {
            this.previous = previous;
            this.context = context;
        }

        /** The block the bone meal was used on. */
        public BlockPos at() {
            return at;
        }

        /** Whether a feature grew: a tree, a huge mushroom or a huge fungus. */
        public boolean grew() {
            return grown > 0;
        }

        public List<Entity> held() {
            return held;
        }

        /** The key of the feature that grew, or null. */
        public String feature() {
            return feature;
        }
    }

    private static volatile Trees trees;

    // Server thread only.
    private static Use top;
    private static Use current;
    private static int running;
    private static int dispensing;
    private static boolean keepBoneMeal;
    // Where entities about to join a level go instead; null lets them join.
    private static List<Entity> holding;

    private BoneMealSupport() {}

    public static Trees trees() {
        return trees;
    }

    public static void set(Trees handler) {
        trees = handler;
    }

    /** Switches off what {@code handler} still holds. */
    public static void clear(Object handler) {
        if (trees == handler) {
            trees = null;
            discard();
        }
    }

    /**
     * Forgets every use. None is in progress between two ticks, so one still here was left by a
     * placement that threw (a mod's listener of NeoForge's event): the blocks it changed stay, and
     * so what it held joins.
     */
    public static void discard() {
        Use left = top;
        top = null;
        current = null;
        running = 0;
        dispensing = 0;
        keepBoneMeal = false;
        holding = null;
        for (Use use = left; use != null; use = use.previous) {
            releaseAll(use.context, use);
        }
    }

    /**
     * Holds what spawns from now on in {@code into}, or nothing when null.
     *
     * @return what to give back to this method afterwards
     */
    public static List<Entity> holdIn(List<Entity> into) {
        List<Entity> before = holding;
        holding = into;
        return before;
    }

    public static boolean holding() {
        return holding != null;
    }

    /**
     * An entity is about to join a level: whether it was taken and must not. Only drops and
     * experience are: anything else, such as the animals of a chunk generated meanwhile, joins.
     */
    public static boolean take(Entity entity) {
        if (holding == null || !(entity instanceof ItemEntity || entity instanceof ExperienceOrb)) {
            return false;
        }
        holding.add(entity);
        return true;
    }

    /**
     * Lets the held entities join, except those at a position a plugin removed from the change,
     * which are discarded, and empties the list.
     */
    public static void release(ServerLevel level, List<Entity> held, Set<BlockPos> removed) {
        if (held.isEmpty()) {
            return;
        }
        List<Entity> entities = new ArrayList<>(held);
        held.clear();
        for (Entity entity : entities) {
            boolean dropped = entity.level() == level && removed.contains(entity.blockPosition());
            if (!entity.isRemoved() && !dropped && entity.level() instanceof ServerLevel own) {
                own.addFreshEntity(entity);
            }
        }
    }

    private static void releaseAll(UseOnContext context, Use use) {
        if (context.getLevel() instanceof ServerLevel level) {
            release(level, use.held, Set.of());
        }
    }

    /**
     * {@code Item#useOn} of a placement returned. When NeoForge's event will decide, not the tree
     * or fertilize events, what was held joins now, while {@link PlacementFrames} still records it
     * for a refused placement.
     */
    public static void useReturned(UseOnContext context) {
        Use use = of(context);
        if (use != null && !use.held.isEmpty() && !replacesPlaceEvent(context)) {
            releaseAll(context, use);
        }
    }

    /** Before {@code Item#useOn} of a placement. Null when nothing listens. */
    public static Use beginUse(UseOnContext context) {
        if (trees == null || FireMixinSupport.serverLevel(context.getLevel()) == null) {
            return null;
        }
        top = new Use(top, context);
        return top;
    }

    /** The placement of {@code context} returned, or its use threw. */
    public static void endUse(UseOnContext context) {
        Use ended = of(context);
        if (ended == null) {
            return;
        }
        Use left = top;
        top = ended.previous;
        // Nothing was asked: no block changed, or the use threw. So did any use above this one.
        for (Use use = left; use != ended.previous; use = use.previous) {
            releaseAll(use.context, use);
        }
    }

    private static Use of(UseOnContext context) {
        for (Use use = top; use != null; use = use.previous) {
            if (use.context == context) {
                return use;
            }
        }
        return null;
    }

    /**
     * Whether the placement of {@code context} is bone meal for which a tree or fertilize event
     * fires, so {@code BlockPlaceEvent} must not: Paper fires none for bone meal. When no such
     * event fires for this use, the placement event stays, or claims would be open.
     */
    public static boolean replacesPlaceEvent(UseOnContext context) {
        Trees handler = trees;
        if (handler == null) {
            return false;
        }
        Use use = of(context);
        return use != null && use.bonemealed && handler.wants(use.grew(), true);
    }

    /**
     * NeoForge's answer for the placement of {@code context} ({@code true} is refused). Asks the
     * plugins when the use was bone meal and no mod refused it.
     */
    public static boolean placementRefused(
            boolean refused, UseOnContext context, List<BlockSnapshot> snapshots) {
        Trees handler = trees;
        Use use = of(context);
        if (handler == null || refused) {
            // A mod refused: what spawned stays, as without Eris.
            if (use != null) {
                releaseAll(context, use);
            }
            return refused;
        }
        if (use == null || !use.bonemealed || !(context.getLevel() instanceof ServerLevel level)) {
            return false;
        }
        return handler.useRefused(level, use, context.getPlayer(), snapshots);
    }

    /**
     * {@code BonemealableBlock#performBonemeal} of {@code BoneMealItem#applyBonemeal}: inside the
     * capture of a placement it only marks the use, otherwise the handler asks around it.
     */
    public static void bonemeal(
            Trees handler, ServerLevel level, BlockPos pos, Player player, Runnable action) {
        keepBoneMeal = false;
        Use placement = level.captureBlockSnapshots ? top : null;
        if (placement != null) {
            placement.at = pos.immutable();
            placement.bonemealed = true;
            run(placement, action);
            return;
        }
        Use use = new Use(null, null);
        use.at = pos.immutable();
        use.bonemealed = true;
        keepBoneMeal = handler.bonemeal(level, use, player, dispensing > 0, () -> run(use, action));
    }

    /** Water plants grown by an item's use: marks the use of the placement, if any. */
    public static void waterPlanted(Level level, BlockPos pos) {
        Use placement = top;
        if (placement != null
                && level instanceof ServerLevel server
                && server.captureBlockSnapshots) {
            placement.at = pos.immutable();
            placement.bonemealed = true;
        }
    }

    /**
     * Water plants grown by a dispenser. Returns whether it was refused; nothing is then changed.
     */
    public static boolean dispensedWaterPlant(
            Trees handler, ServerLevel level, BlockPos pos, Runnable action) {
        Use use = new Use(null, null);
        use.at = pos.immutable();
        use.bonemealed = true;
        return handler.bonemeal(level, use, null, true, () -> run(use, action));
    }

    private static void run(Use use, Runnable action) {
        Use before = current;
        current = use;
        running++;
        List<Entity> outer = holdIn(use.held);
        try {
            action.run();
        } finally {
            holdIn(outer);
            running--;
            current = before;
        }
    }

    /** Whether the game's {@code shrink} of the bone meal is skipped; forgets it. */
    public static boolean takeKeepBoneMeal() {
        boolean keep = keepBoneMeal;
        keepBoneMeal = false;
        return keep;
    }

    /** Whether a bone meal is being applied: its own site decides, not the feature's. */
    public static boolean applying() {
        return running > 0;
    }

    /** A dispenser is using bone meal, until {@link #dispensed}. */
    public static void dispensing() {
        dispensing++;
    }

    public static void dispensed() {
        dispensing--;
    }

    /** A feature is about to grow out of the current bone meal, as the mods left it. */
    public static void growing(String featureKey) {
        if (current != null) {
            current.grown++;
            current.earlierFeature = current.feature;
            current.feature = featureKey;
        }
    }

    /** A feature of the current bone meal did not fit; earlier ones that grew still count. */
    public static void notGrown() {
        if (current != null && current.grown > 0) {
            current.grown--;
            current.feature = current.earlierFeature;
        }
    }
}
