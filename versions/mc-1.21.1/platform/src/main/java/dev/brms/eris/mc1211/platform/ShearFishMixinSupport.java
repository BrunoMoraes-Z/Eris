// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.dispenser.BlockSource;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.MushroomCow;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.common.util.FakePlayer;

/**
 * Entry of the shearing and fishing Mixins into the bridge (ADR-043 sections 6 and 7). Each hook
 * switch is one volatile handler field, null unless a plugin listens. The player hooks require a
 * real player (not a {@link FakePlayer}) on the server thread; the dispenser fires for any source.
 * A handler never throws: it answers with the game's own behaviour.
 */
public final class ShearFishMixinSupport {

    /** A real player or a dispenser is about to shear an entity. */
    public interface Shears {
        Shear byPlayer(
                ServerPlayer player, InteractionHand hand, LivingEntity entity, ItemStack shears);

        Shear byDispenser(BlockSource source, LivingEntity entity, ItemStack shears);
    }

    /**
     * The answer for one shearing.
     *
     * @param refused the entity and the shears are left alone
     * @param drops exactly these stacks fall instead of the game's own, or null
     */
    public record Shear(boolean refused, List<ItemStack> drops) {}

    /** A step of a real player's fishing. */
    public interface Fishing {
        boolean refusesCast(ServerPlayer player, FishingHook hook, InteractionHand hand);

        boolean refusesLure(FishingHook hook);

        boolean refusesBite(FishingHook hook);

        void failedAttempt(FishingHook hook);

        /**
         * A reel-in that is not a catch of loot, or of a hooked entity.
         *
         * @param biting a fish is on the line, so the catch itself is asked about later
         */
        boolean refusesReel(FishingHook hook, ItemStack rod, boolean biting);

        /** A catch of loot, before anything is spawned; null when the game goes on unchanged. */
        Catch catching(FishingHook hook, ItemStack rod, List<ItemStack> loot);
    }

    /** One stack of a catch: the loot stack, the entity it becomes and its experience. */
    public record Caught(ItemStack loot, ItemEntity entity, int experience) {}

    /** A catch the plugins were asked about, kept for the rest of one {@code retrieve} call. */
    public static final class Catch {
        private final boolean refused;
        private final List<Caught> items;
        private Caught current;

        public Catch(boolean refused, List<Caught> items) {
            this.refused = refused;
            this.items = new ArrayList<>(items);
        }

        public boolean refused() {
            return refused;
        }

        /** The entity to spawn for the loot stack the game is about to spawn. */
        public ItemEntity entity(ItemEntity built) {
            current = null;
            for (int i = 0; i < items.size(); i++) {
                if (items.get(i).loot() == built.getItem()) {
                    current = items.remove(i);
                    return current.entity();
                }
            }
            return built;
        }

        /** The value of the roll the game adds one to, for the item spawned last. */
        public int experienceRoll(int roll) {
            return current == null ? roll : current.experience() - 1;
        }

        /** Whether the item spawned last gives an experience orb. */
        public boolean givesExperience() {
            return current == null || current.experience() > 0;
        }
    }

    private static volatile Shears shears;
    private static volatile Fishing fishing;
    // Server thread only: the dispenser whose shear behaviour is running.
    private static BlockSource dispensing;

    private ShearFishMixinSupport() {}

    public static Shears shears() {
        return shears;
    }

    public static Fishing fishing() {
        return fishing;
    }

    public static void set(Shears shearHandler, Fishing fishHandler) {
        shears = shearHandler;
        fishing = fishHandler;
    }

    /** Switches off what {@code handler} still holds; a newer handler's switches stay. */
    public static void clear(Object handler) {
        if (shears == handler) {
            shears = null;
        }
        if (fishing == handler) {
            fishing = null;
        }
    }

    private static ServerPlayer realPlayer(Player player) {
        if (!(player instanceof ServerPlayer server) || server instanceof FakePlayer) {
            return null;
        }
        return FireMixinSupport.serverLevel(server.level()) == null ? null : server;
    }

    /** Records the dispenser of the shearing that follows; answers the one it replaces. */
    public static BlockSource dispenser(BlockSource source) {
        BlockSource previous = dispensing;
        dispensing = source;
        return previous;
    }

    /** The answer of {@code isShearable} for a player, after the plugins. */
    public static boolean playerShears(
            Shears handler,
            Player player,
            InteractionHand hand,
            LivingEntity entity,
            ItemStack stack,
            LocalRef<List<ItemStack>> drops) {
        ServerPlayer real = realPlayer(player);
        if (real == null) {
            return true;
        }
        ServerLevel level = real.serverLevel();
        boolean capturing = level.captureBlockSnapshots;
        level.captureBlockSnapshots = false;
        try {
            return apply(handler.byPlayer(real, hand, entity, stack), drops);
        } finally {
            level.captureBlockSnapshots = capturing;
        }
    }

    /** The answer of {@code isShearable} for a dispenser, after the plugins. */
    public static boolean dispenserShears(
            Shears handler, LivingEntity entity, ItemStack stack, LocalRef<List<ItemStack>> drops) {
        drops.set(null);
        BlockSource source = dispensing;
        if (source == null || FireMixinSupport.serverLevel(entity.level()) == null) {
            return true;
        }
        ServerLevel level = source.level();
        boolean capturing = level.captureBlockSnapshots;
        level.captureBlockSnapshots = false;
        try {
            return apply(handler.byDispenser(source, entity, stack), drops);
        } finally {
            level.captureBlockSnapshots = capturing;
        }
    }

    private static boolean apply(Shear answer, LocalRef<List<ItemStack>> drops) {
        if (answer == null) {
            return true;
        }
        if (answer.refused()) {
            return false;
        }
        drops.set(answer.drops());
        return true;
    }

    /** What falls after {@code onSheared}: the plugins' stacks, or the game's own. */
    public static List<ItemStack> drops(
            LivingEntity entity, List<ItemStack> game, LocalRef<List<ItemStack>> edited) {
        List<ItemStack> wanted = edited == null ? null : edited.get();
        if (wanted == null) {
            return game;
        }
        // A mod refused the conversion of a mooshroom: it keeps its mushrooms, so none may fall.
        if (game.isEmpty() && entity instanceof MushroomCow && !entity.isRemoved()) {
            return game;
        }
        return wanted;
    }

    /** Whether the bobber joins the world; a refused cast leaves no bobber behind. */
    public static boolean cast(
            Fishing handler, Level level, Entity bobber, Player player, InteractionHand hand) {
        ServerPlayer real = realPlayer(player);
        if (real == null || !(bobber instanceof FishingHook hook)) {
            return true;
        }
        ServerLevel serverLevel = real.serverLevel();
        boolean capturing = serverLevel.captureBlockSnapshots;
        serverLevel.captureBlockSnapshots = false;
        try {
            if (handler.refusesCast(real, hook, hand)) {
                // The bobber's constructor already made it the player's.
                real.fishing = null;
                return false;
            }
            return true;
        } finally {
            serverLevel.captureBlockSnapshots = capturing;
        }
    }

    /** The owner of the bobber when it is a real player on the server thread, else null. */
    public static ServerPlayer owner(FishingHook hook) {
        return realPlayer(hook.getPlayerOwner());
    }
}
