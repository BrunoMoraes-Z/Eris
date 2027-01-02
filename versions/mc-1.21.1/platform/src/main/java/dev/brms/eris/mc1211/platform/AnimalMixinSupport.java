// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.Sheep;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * Entry of the animal Mixins into the bridge (ADR-071 track E1). Each hook switch is one volatile
 * handler field, null unless a plugin listens. A handler never throws: it answers with the game's
 * own behaviour, and what a plugin refused is answered as refused.
 */
public final class AnimalMixinSupport {

    /** The answer of {@link Handler#love}, {@code breed} and {@code fertilize} for a refusal. */
    public static final int REFUSED = -1;

    /** The ticks of love the game gives. */
    public static final int LOVE_TICKS = 600;

    /** What the Mixins call; implemented by the bridge's animal hooks. */
    public interface Handler {
        /**
         * An animal is about to fall in love.
         *
         * @param by who fed it, or null
         * @param food the stack that is about to be used up, or null when none is known
         * @return the ticks of love, or {@link AnimalMixinSupport#REFUSED}
         */
        int love(Animal animal, Player by, ItemStack food);

        /** A child is about to be born: the experience, or {@link AnimalMixinSupport#REFUSED}. */
        int breed(AgeableMob child, Animal mother, Animal father, ServerPlayer breeder);

        /** Two villagers are about to have a child; false when refused. */
        boolean villagerBreed(Villager child, Villager mother, Villager father);

        /**
         * Eggs are about to be fertilised: the experience, or {@link AnimalMixinSupport#REFUSED},
         * with both parents' love reset.
         */
        int fertilize(Animal mother, Animal father);

        /** A player is about to dye an entity: the colour to use, or null when refused. */
        DyeColor dye(Entity entity, DyeColor color, Player player, ItemStack dye);

        boolean regrow(Sheep sheep);

        boolean sit(Entity entity, boolean sitting);

        /** The death message of a pet, or null when refused. */
        Component petDeath(TamableAnimal pet, Component message);

        /** Whether the entity goes into the block. */
        boolean enterBlock(Entity entity, BlockEntity block, BlockPos pos);
    }

    private static volatile Handler love;
    private static volatile Handler breed;
    private static volatile Handler fertilize;
    private static volatile Handler dye;
    private static volatile Handler regrow;
    private static volatile Handler sit;
    private static volatile Handler petDeath;
    private static volatile Handler enterBlock;

    private AnimalMixinSupport() {}

    public static Handler love() {
        return love;
    }

    public static Handler breed() {
        return breed;
    }

    public static Handler fertilize() {
        return fertilize;
    }

    public static Handler dye() {
        return dye;
    }

    public static Handler regrow() {
        return regrow;
    }

    public static Handler sit() {
        return sit;
    }

    public static Handler petDeath() {
        return petDeath;
    }

    public static Handler enterBlock() {
        return enterBlock;
    }

    /** Whether the food of love is to be remembered: a breeding event can still ask for it. */
    public static boolean keepsFood() {
        return breed != null || fertilize != null;
    }

    /** Each argument is the handler while its hook has a listener, else null. */
    public static void set(
            Handler loveHandler,
            Handler breedHandler,
            Handler fertilizeHandler,
            Handler dyeHandler,
            Handler regrowHandler,
            Handler sitHandler,
            Handler petDeathHandler,
            Handler enterBlockHandler) {
        love = loveHandler;
        breed = breedHandler;
        fertilize = fertilizeHandler;
        dye = dyeHandler;
        regrow = regrowHandler;
        sit = sitHandler;
        petDeath = petDeathHandler;
        enterBlock = enterBlockHandler;
    }

    /** Switches off what {@code held} still holds; a newer handler's switches stay. */
    public static void clear(Handler held) {
        set(
                love == held ? null : love,
                breed == held ? null : breed,
                fertilize == held ? null : fertilize,
                dye == held ? null : dye,
                regrow == held ? null : regrow,
                sit == held ? null : sit,
                petDeath == held ? null : petDeath,
                enterBlock == held ? null : enterBlock);
    }

    /**
     * Whether the sitting state of {@code entity} may be asked about: it is in a level on the
     * server side. An entity being built or loaded is not.
     */
    public static boolean inWorld(Entity entity) {
        return !entity.level().isClientSide && entity.isAddedToLevel();
    }

    /** Feeding a single animal: the ticks of love, encoded for a Mixin's shared local. */
    public static int encodeLove(int ticks) {
        return ticks == REFUSED ? REFUSED : ticks + 1;
    }

    /**
     * A horse, llama or camel is fed into love: asks, before the game counts the food as used for
     * love. False when refused, so the food is used only if it did something else.
     */
    public static boolean feedIntoLove(Animal animal, Player player, ItemStack food) {
        if (animal.level().isClientSide) {
            return true;
        }
        Handler handler = love;
        if (handler == null) {
            if (keepsFood()) {
                ((BreedingAnimal) animal).eris$keepFood(food.copy());
            }
            return true;
        }
        ItemStack copy = food.copy();
        int ticks = handler.love(animal, player, food);
        if (ticks == REFUSED) {
            resync(player, animal);
            return false;
        }
        BreedingAnimal fed = (BreedingAnimal) animal;
        fed.eris$keepFood(copy);
        fed.eris$answerLove(encodeLove(ticks));
        return true;
    }

    /** Tells {@code player} its inventory and the entity again after a refusal. */
    public static void resync(Player player, Entity entity) {
        if (player instanceof ServerPlayer server) {
            ClientResync.entityAndInventory(server, entity);
        }
    }
}
