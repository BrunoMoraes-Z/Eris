// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.brms.eris.mc1211.platform.BlockEntityPluginData;
import dev.brms.eris.mc1211.platform.BlockEntityPluginDataCarrier;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Target: the final methods {@code BlockEntity#saveWithoutMetadata}, {@code #saveCustomOnly},
 * {@code #loadWithComponents} and {@code #loadCustomOnly}. Reason: plugin data is stored as on
 * Paper in the root compound {@code PublicBukkitValues} (ADR-019 Amendment A), NeoForge has no
 * event for either, and every save and load path goes through these four, whether or not a mod's
 * {@code saveAdditional} or {@code loadAdditional} calls {@code super}.
 *
 * <p>Deliberately not behind a "plugins are active" check (ADR-019 decision 3): the hooks look at
 * the data only, so it survives the last save and a start without plugins. A block entity without
 * data saves and loads as on official NeoForge.
 *
 * <p>Both injectors set {@link ProtectionMixinPriority#VALUE_ORDER}, which applies them before the
 * ones of mods: a mod that sets the return value at {@code RETURN} leaves the method, and would
 * otherwise drop the data from the save. Neither sets {@code allow}: a mod that overwrites a save
 * method with several returns must not stop the server. A mod that cancels at {@code HEAD} still
 * skips them.
 */
@Mixin(value = BlockEntity.class, priority = ProtectionMixinPriority.VALUE)
abstract class BlockEntityPluginDataMixin implements BlockEntityPluginDataCarrier {

    // Volatile: read off the server thread.
    @Unique private volatile CompoundTag eris$blockPluginData;

    @Override
    public CompoundTag eris$blockPluginData() {
        return eris$blockPluginData;
    }

    @Override
    public void eris$blockPluginData(CompoundTag values) {
        eris$blockPluginData = values;
    }

    @ModifyReturnValue(
            method = {
                "saveWithoutMetadata(Lnet/minecraft/core/HolderLookup$Provider;)"
                        + "Lnet/minecraft/nbt/CompoundTag;",
                "saveCustomOnly(Lnet/minecraft/core/HolderLookup$Provider;)"
                        + "Lnet/minecraft/nbt/CompoundTag;"
            },
            at = @At("RETURN"),
            require = 2,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private CompoundTag eris$save(CompoundTag saved) {
        if (eris$blockPluginData != null) {
            BlockEntityPluginData.save((BlockEntity) (Object) this, saved);
        }
        return saved;
    }

    @Inject(
            method = {
                "loadWithComponents(Lnet/minecraft/nbt/CompoundTag;"
                        + "Lnet/minecraft/core/HolderLookup$Provider;)V",
                "loadCustomOnly(Lnet/minecraft/nbt/CompoundTag;"
                        + "Lnet/minecraft/core/HolderLookup$Provider;)V"
            },
            at = @At("TAIL"),
            require = 2,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private void eris$load(CompoundTag tag, HolderLookup.Provider registries, CallbackInfo ci) {
        BlockEntityPluginData.load((BlockEntity) (Object) this, tag);
    }
}
