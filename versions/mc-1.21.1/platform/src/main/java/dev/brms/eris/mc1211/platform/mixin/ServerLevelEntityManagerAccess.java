// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.entity.PersistentEntitySectionManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * ADR-070 track K. Target: the {@code entityManager} field of {@code ServerLevel}. Reason: an
 * entity manager does not know its level, and an empty chunk has no entity to ask.
 */
@Mixin(value = ServerLevel.class, priority = ProtectionMixinPriority.VALUE)
public interface ServerLevelEntityManagerAccess {

    @Accessor("entityManager")
    PersistentEntitySectionManager<Entity> eris$entityManager();
}
