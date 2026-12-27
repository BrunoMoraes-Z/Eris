// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.brms.eris.mc1211.platform.ItemMixinSupport;
import dev.brms.eris.mc1211.platform.PickupMixinSupport;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * ADR-044: merging ({@code ItemMergeEvent}) and despawning ({@code ItemDespawnEvent}) item
 * entities. NeoForge has no event for a merge, and {@code ItemExpireEvent} only gives extra life:
 * it cannot say "not now".
 *
 * <p>ADR-067: picking up. The NeoForge event carries the decision; these hooks give the game what a
 * plugin changed inside it.
 */
@Mixin(value = ItemEntity.class, priority = ProtectionMixinPriority.VALUE)
abstract class ItemEntityMixin implements PickupMixinSupport.Touch {

    @Unique private int eris$touch;

    @Shadow private int age;

    @Shadow public int lifespan;

    @Shadow
    public abstract ItemStack getItem();

    @Override
    public int eris$touch() {
        return eris$touch;
    }

    @Override
    public void eris$touch(int flags) {
        eris$touch = flags;
    }

    /**
     * Target: the item entity given to {@code EventHooks#fireItemPickupPre} in {@code playerTouch}.
     * Reason: the pickup delay is the game's rule for its own touch only, and a mod that posts the
     * event itself must be told apart from it. It also forgets the last touch.
     */
    @ModifyArg(
            method = "playerTouch(Lnet/minecraft/world/entity/player/Player;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/neoforged/neoforge/event/EventHooks;fireItemPickupPre(Lnet/minecraft/world/entity/item/ItemEntity;Lnet/minecraft/world/entity/player/Player;)Lnet/neoforged/neoforge/event/entity/player/ItemEntityPickupEvent$Pre;"),
            index = 0,
            require = 1)
    private ItemEntity eris$startTouch(ItemEntity self) {
        eris$touch = PickupMixinSupport.items() ? PickupMixinSupport.TOUCHING : 0;
        return self;
    }

    /**
     * Target: the stack local of {@code playerTouch}, at the first use of the event's result.
     * Reason: it was read before the event, so a stack a plugin replaced would be picked up in its
     * old form while the new one stayed on the ground: a duplicate.
     */
    @ModifyVariable(
            method = "playerTouch(Lnet/minecraft/world/entity/player/Player;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/neoforged/neoforge/common/util/TriState;isFalse()Z"),
            ordinal = 0,
            require = 1)
    private ItemStack eris$replacedStack(ItemStack held) {
        return (eris$touch & PickupMixinSupport.REPLACED) == 0 ? held : getItem();
    }

    /** As {@code eris$replacedStack}, for the item local that the statistic is counted with. */
    @ModifyVariable(
            method = "playerTouch(Lnet/minecraft/world/entity/player/Player;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/neoforged/neoforge/common/util/TriState;isFalse()Z"),
            ordinal = 0,
            require = 1)
    private Item eris$replacedItem(Item held) {
        return (eris$touch & PickupMixinSupport.REPLACED) == 0 ? held : getItem().getItem();
    }

    /**
     * Target: {@code Player#take} in {@code playerTouch}. Reason: a plugin's {@code
     * setFlyAtPlayer(false)} hides the animation; the pickup itself is unchanged.
     */
    @WrapWithCondition(
            method = "playerTouch(Lnet/minecraft/world/entity/player/Player;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/player/Player;take(Lnet/minecraft/world/entity/Entity;I)V"),
            require = 1)
    private boolean eris$flyAtPlayer(Player player, Entity item, int count) {
        return (eris$touch & PickupMixinSupport.NO_FLY) == 0;
    }

    /**
     * Target: both calls of the private four-argument {@code merge} in {@code tryToMerge}. Reason:
     * the game and the mods have agreed by then, and the arguments say which entity disappears (the
     * third) and which grows (the first).
     */
    @WrapWithCondition(
            method = "tryToMerge(Lnet/minecraft/world/entity/item/ItemEntity;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/item/ItemEntity;merge(Lnet/minecraft/world/entity/item/ItemEntity;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/entity/item/ItemEntity;Lnet/minecraft/world/item/ItemStack;)V"),
            require = 2)
    private boolean eris$merge(
            ItemEntity target, ItemStack targetStack, ItemEntity item, ItemStack itemStack) {
        ItemMixinSupport.Merge handler = ItemMixinSupport.merge();
        return handler == null
                || ItemMixinSupport.mergeAllowed(handler, target, targetStack, item, itemStack);
    }

    /**
     * Target: {@code EventHooks#onItemExpire} in {@code tick}. Reason: the despawn is decided here,
     * after the mods gave their extra life. A refusal restarts the age and adds no life, because
     * {@code lifespan} is clamped and an old item no longer merges.
     */
    @ModifyExpressionValue(
            method = "tick()V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/neoforged/neoforge/event/EventHooks;onItemExpire(Lnet/minecraft/world/entity/item/ItemEntity;)I"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private int eris$despawn(int extraLife) {
        ItemMixinSupport.Despawn handler = ItemMixinSupport.despawn();
        // The game's own sum and clamp: an item the mods' extra life keeps does not despawn.
        if (handler == null
                || age < Mth.clamp(lifespan + extraLife, 0, Short.MAX_VALUE - 1)
                || !ItemMixinSupport.despawnRefused(handler, (ItemEntity) (Object) this)) {
            return extraLife;
        }
        age = 0;
        return lifespan < 1 ? 1 - lifespan : 0;
    }
}
