// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import com.llamalad7.mixinextras.sugar.ref.LocalIntRef;
import dev.brms.eris.mc1211.platform.AnimalMixinSupport;
import dev.brms.eris.mc1211.platform.BreedingAnimal;
import dev.brms.eris.mc1211.platform.SpawnTypeCarrier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-071 track E1: love mode, births and the food and experience of both. */
@Mixin(value = Animal.class, priority = ProtectionMixinPriority.VALUE)
abstract class AnimalBreedingMixin implements BreedingAnimal {

    @Unique private ItemStack eris$breedItem;

    // The answer a feeding site already got, encoded as AnimalMixinSupport#encodeLove; 0 none.
    @Unique private int eris$loveAnswer;

    // The experience of the birth in progress plus one; 0 leaves the game's roll.
    @Unique private int eris$birthExperience;

    @Override
    public ItemStack eris$breedItem() {
        return eris$breedItem;
    }

    @Override
    public void eris$answerLove(int encoded) {
        eris$loveAnswer = encoded;
    }

    @Override
    public void eris$keepFood(ItemStack food) {
        eris$breedItem = food;
    }

    @Override
    public void eris$birthExperience(int encoded) {
        eris$birthExperience = encoded;
    }

    @Override
    public int eris$birthExperience() {
        return eris$birthExperience;
    }

    /**
     * Target: {@code Animal#setInLove}. Reason: {@code EntityEnterLoveModeEvent} for every way into
     * love, unless the feeding site asked already; a refusal leaves the animal as it was.
     */
    @WrapMethod(method = "setInLove(Lnet/minecraft/world/entity/player/Player;)V", require = 1)
    private void eris$love(Player player, Operation<Void> original) {
        Animal self = (Animal) (Object) this;
        int answered = eris$loveAnswer;
        int ticks;
        if (answered != 0) {
            eris$loveAnswer = 0;
            ticks = answered - 1;
        } else {
            AnimalMixinSupport.Handler handler = AnimalMixinSupport.love();
            if (handler == null || !AnimalMixinSupport.inWorld(self)) {
                original.call(player);
                return;
            }
            ticks = handler.love(self, player, null);
            if (ticks == AnimalMixinSupport.REFUSED) {
                return;
            }
        }
        original.call(player);
        if (ticks != AnimalMixinSupport.LOVE_TICKS) {
            self.setInLoveTime(ticks);
        }
    }

    /**
     * Target: the food {@code Animal#mobInteract} takes on the way into love. Reason: plugins are
     * asked before it is used up; a refusal keeps it.
     */
    @WrapOperation(
            method =
                    "mobInteract(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/InteractionHand;)Lnet/minecraft/world/InteractionResult;",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/animal/Animal;usePlayerItem(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/InteractionHand;Lnet/minecraft/world/item/ItemStack;)V",
                            ordinal = 0),
            require = 1)
    private void eris$feed(
            Animal self,
            Player player,
            InteractionHand hand,
            ItemStack stack,
            Operation<Void> original,
            @Share("eris$love") LocalIntRef love) {
        AnimalMixinSupport.Handler handler = AnimalMixinSupport.love();
        if (handler == null) {
            if (AnimalMixinSupport.keepsFood()) {
                eris$breedItem = stack.copy();
            }
            original.call(self, player, hand, stack);
            return;
        }
        int ticks = handler.love(self, player, stack);
        love.set(AnimalMixinSupport.encodeLove(ticks));
        if (ticks == AnimalMixinSupport.REFUSED) {
            AnimalMixinSupport.resync(player, self);
            return;
        }
        eris$breedItem = stack.copy();
        original.call(self, player, hand, stack);
    }

    /** Target: the {@code setInLove} after that food. Reason: one question per feeding. */
    @WrapOperation(
            method =
                    "mobInteract(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/InteractionHand;)Lnet/minecraft/world/InteractionResult;",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/animal/Animal;setInLove(Lnet/minecraft/world/entity/player/Player;)V"),
            require = 1)
    private void eris$fedLove(
            Animal self,
            Player player,
            Operation<Void> original,
            @Share("eris$love") LocalIntRef love) {
        int answered = love.get();
        if (answered == AnimalMixinSupport.REFUSED) {
            return;
        }
        eris$loveAnswer = answered;
        try {
            original.call(self, player);
        } finally {
            eris$loveAnswer = 0;
        }
    }

    /**
     * Target: the {@code finalizeSpawnChildFromBreeding} call of {@code
     * Animal#spawnChildFromBreeding}, after NeoForge's {@code BabyEntitySpawnEvent} and with the
     * child made. Reason: {@code EntityBreedEvent}; a refusal leaves the parents in love and adds
     * no child, as on Paper.
     */
    @WrapOperation(
            method =
                    "spawnChildFromBreeding(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/animal/Animal;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/animal/Animal;finalizeSpawnChildFromBreeding(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/animal/Animal;Lnet/minecraft/world/entity/AgeableMob;)V"),
            require = 1)
    private void eris$birth(
            Animal self,
            ServerLevel level,
            Animal partner,
            AgeableMob child,
            Operation<Void> original,
            @Share("eris$refused") LocalBooleanRef refused) {
        AnimalMixinSupport.Handler handler = AnimalMixinSupport.breed();
        if (handler == null) {
            original.call(self, level, partner, child);
            return;
        }
        ServerPlayer breeder = self.getLoveCause();
        int experience =
                handler.breed(
                        child, self, partner, breeder != null ? breeder : partner.getLoveCause());
        if (experience == AnimalMixinSupport.REFUSED) {
            refused.set(true);
            return;
        }
        int before = eris$birthExperience;
        eris$birthExperience = experience + 1;
        try {
            original.call(self, level, partner, child);
        } finally {
            eris$birthExperience = before;
        }
    }

    /**
     * Target: the child joining the world in {@code Animal#spawnChildFromBreeding}. Reason: a
     * refused birth adds none; the child says why it spawns ({@code CreatureSpawnEvent}).
     */
    @WrapWithCondition(
            method =
                    "spawnChildFromBreeding(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/animal/Animal;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerLevel;addFreshEntityWithPassengers(Lnet/minecraft/world/entity/Entity;)V"),
            require = 1)
    private boolean eris$addChild(
            ServerLevel level, Entity child, @Share("eris$refused") LocalBooleanRef refused) {
        if (refused.get()) {
            return false;
        }
        if (child instanceof SpawnTypeCarrier carrier) {
            carrier.eris$spawnedAs(MobSpawnType.BREEDING);
        }
        return true;
    }

    /** Target: the experience orb of a birth. Reason: the amount a plugin set. */
    @WrapOperation(
            method =
                    "finalizeSpawnChildFromBreeding(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/animal/Animal;Lnet/minecraft/world/entity/AgeableMob;)V",
            at =
                    @At(
                            value = "NEW",
                            target =
                                    "(Lnet/minecraft/world/level/Level;DDDI)Lnet/minecraft/world/entity/ExperienceOrb;"),
            require = 1)
    private ExperienceOrb eris$orb(
            Level level,
            double x,
            double y,
            double z,
            int value,
            Operation<ExperienceOrb> original) {
        int noted = eris$birthExperience;
        return original.call(level, x, y, z, noted == 0 ? value : noted - 1);
    }

    /** Target: that orb joining the world. Reason: a plugin that set no experience gets no orb. */
    @WrapOperation(
            method =
                    "finalizeSpawnChildFromBreeding(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/animal/Animal;Lnet/minecraft/world/entity/AgeableMob;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerLevel;addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z"),
            require = 1)
    private boolean eris$addOrb(ServerLevel level, Entity orb, Operation<Boolean> original) {
        return eris$birthExperience != 1 && original.call(level, orb);
    }
}
