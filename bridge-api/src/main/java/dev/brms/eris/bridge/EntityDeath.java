// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Optional;

/**
 * A living entity died. Not cancellable and carries no drops or experience yet (M3 and M4). The
 * platform fires it from {@code LivingDeathEvent} at the lowest priority and only when no mod
 * cancelled the death, so a plugin never sees a death that did not happen (ADR-008).
 *
 * @param entity the entity that died, still readable
 * @param damageTypeKey the damage type key, for example {@code minecraft:fall}
 * @param killer the entity that dealt the final blow, if any
 */
public record EntityDeath(
        LivingEntityBridge entity, String damageTypeKey, Optional<EntityBridge> killer) {}
