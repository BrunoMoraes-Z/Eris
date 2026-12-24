// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;
import java.util.Optional;

/**
 * A living entity died, fired on the main thread once for each death and only when no mod cancelled
 * it, so a plugin never sees a death that did not happen (ADR-008). Not cancellable.
 *
 * <p>It fires when the game is about to put the drops into the world and every mod had its say
 * (ADR-044), so {@link #drops()} is what will really fall: empty when a mod cancelled the drops or
 * took the items. The platform applies the edits of {@code drops} after the handlers returned, and
 * spawns the added stacks itself when the game drops nothing. A player's inventory has already been
 * emptied into the drops by then; for players the moment may move earlier in a later version. A
 * death that drops nothing at all (a spectator, a villager that turns into a zombie) fires with no
 * drops, at the latest at the end of the tick.
 *
 * @param entity the entity that died, still readable
 * @param damageTypeKey the damage type key, for example {@code minecraft:fall}
 * @param killer the entity that dealt the final blow, if any
 * @param drops the items about to fall, editable while the hook runs
 * @param keepsInventory whether the game leaves a player's items in the inventory (the {@code
 *     keepInventory} rule, or a spectator); false for other entities. Read-only: the binding
 *     discards every edit of the drops when a plugin asks for another answer, because the platform
 *     cannot give items back and applying the edits alone would destroy or copy them
 */
public record EntityDeath(
        LivingEntityBridge entity,
        String damageTypeKey,
        Optional<EntityBridge> killer,
        DeathDrops drops,
        boolean keepsInventory) {

    public EntityDeath {
        Objects.requireNonNull(drops, "drops");
    }

    /** A death without drops. */
    public EntityDeath(
            LivingEntityBridge entity, String damageTypeKey, Optional<EntityBridge> killer) {
        this(entity, damageTypeKey, killer, DeathDrops.none(), false);
    }
}
