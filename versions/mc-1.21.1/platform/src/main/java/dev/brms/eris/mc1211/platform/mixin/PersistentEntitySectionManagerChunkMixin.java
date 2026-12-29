// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.mc1211.platform.ChunkMixinSupport;
import dev.brms.eris.mc1211.platform.EntityChunkView;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.entity.EntityAccess;
import net.minecraft.world.level.entity.EntitySectionStorage;
import net.minecraft.world.level.entity.PersistentEntitySectionManager;
import net.minecraft.world.level.entity.Visibility;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * ADR-070 track K. Targets: {@code processPendingLoads} (entities arrived), {@code processUnloads}
 * and the head of {@code processChunkUnload} (entities about to go). Reason: {@code
 * EntitiesLoadEvent} and {@code EntitiesUnloadEvent}, which NeoForge has no event for.
 *
 * <p>Plugins are not asked from inside {@code processUnloads}' {@code removeIf}: a handler that
 * loads a chunk changes the very set being iterated. They are asked over a copy first, and a chunk
 * that was not asked in the pass waits for the next tick.
 */
@Mixin(value = PersistentEntitySectionManager.class, priority = ProtectionMixinPriority.VALUE)
abstract class PersistentEntitySectionManagerChunkMixin<T extends EntityAccess>
        implements EntityChunkView {

    @Shadow @Final private EntitySectionStorage<T> sectionStorage;
    @Shadow @Final private Long2ObjectMap<Visibility> chunkVisibility;
    @Shadow @Final private LongSet chunksToUnload;

    @Shadow
    public abstract boolean areEntitiesLoaded(long pos);

    /** The chunks asked in the current pass of {@code processUnloads}; null outside one. */
    @Unique private LongSet eris$asked;

    /** The chunks whose unload is being asked now, so a nested save does not ask again. */
    @Unique private LongSet eris$asking;

    @Override
    public List<Entity> eris$entitiesOfChunk(long pos) {
        List<Entity> entities = new ArrayList<>();
        sectionStorage
                .getExistingSectionsInChunk(pos)
                .forEach(section ->
                        section.getEntities()
                                .forEach(entity -> {
                                    if (entity instanceof Entity found
                                            && !(found instanceof Player)) {
                                        entities.add(found);
                                    }
                                }));
        return entities;
    }

    @Override
    public boolean eris$entitiesLoaded(long pos) {
        return areEntitiesLoaded(pos);
    }

    @WrapOperation(
            method = "processPendingLoads()V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lit/unimi/dsi/fastutil/longs/Long2ObjectMap;put(JLjava/lang/Object;)Ljava/lang/Object;"),
            require = 1)
    private Object eris$loaded(
            Long2ObjectMap<Object> statuses, long pos, Object status, Operation<Object> original) {
        Object previous = original.call(statuses, pos, status);
        ChunkMixinSupport.Handler handler = ChunkMixinSupport.handler();
        if (handler != null) {
            handler.entitiesLoaded(eris$self(), pos);
        }
        return previous;
    }

    @WrapMethod(method = "processUnloads()V", require = 1)
    private void eris$unloads(Operation<Void> original) {
        ChunkMixinSupport.Handler handler = ChunkMixinSupport.handler();
        if (handler == null || !handler.wantsEntityUnload() || chunksToUnload.isEmpty()) {
            original.call();
            return;
        }
        LongSet asked = new LongOpenHashSet();
        for (long pos : chunksToUnload.toLongArray()) {
            if (chunksToUnload.contains(pos)
                    && chunkVisibility.get(pos) == Visibility.HIDDEN
                    && areEntitiesLoaded(pos)
                    // Asked not long ago: left loaded, so the removeIf below passes it over.
                    && !handler.entitiesHeld(eris$self(), pos)) {
                asked.add(pos);
                eris$ask(handler, pos);
            }
        }
        LongSet outer = eris$asked;
        eris$asked = asked;
        try {
            original.call();
        } finally {
            eris$asked = outer;
        }
    }

    @Inject(method = "processChunkUnload(J)Z", at = @At("HEAD"), cancellable = true, require = 1)
    private void eris$unload(long pos, CallbackInfoReturnable<Boolean> result) {
        ChunkMixinSupport.Handler handler = ChunkMixinSupport.handler();
        if (handler == null || !handler.wantsEntityUnload() || !areEntitiesLoaded(pos)) {
            return;
        }
        if (eris$asked != null) {
            if (!eris$asked.contains(pos)) {
                result.setReturnValue(false);
            }
            return;
        }
        // The saves ask here: they iterate a copy of their own. A chunk asked not long ago is
        // stored without asking, because a full save repeats until every chunk is.
        if (handler.entitiesHeld(eris$self(), pos)) {
            return;
        }
        eris$ask(handler, pos);
        if (chunkVisibility.get(pos) != Visibility.HIDDEN) {
            result.setReturnValue(false);
        }
    }

    @Unique
    private void eris$ask(ChunkMixinSupport.Handler handler, long pos) {
        if (eris$asking == null) {
            eris$asking = new LongOpenHashSet();
        }
        if (!eris$asking.add(pos)) {
            return;
        }
        try {
            handler.entitiesUnloading(eris$self(), pos);
            if (chunkVisibility.get(pos) != Visibility.HIDDEN) {
                handler.entitiesKept(eris$self(), pos);
            }
        } finally {
            eris$asking.remove(pos);
        }
    }

    @Unique
    private PersistentEntitySectionManager<?> eris$self() {
        return (PersistentEntitySectionManager<?>) (Object) this;
    }
}
