// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.EntityKind;
import io.papermc.paper.tag.EntitySetTag;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.EntityType;

/**
 * {@code EntityTags.HORSES} and {@code MINECARTS} (ADR-057 section 7): Paper's members, plus the
 * mods' types whose entities were seen to be horses or minecarts. The answers grow while the server
 * runs; the tag is locked, so plugins cannot change it. Public, so that a plugin may call its
 * methods by reflection.
 */
public final class LearnedEntityTag extends EntitySetTag {

    private final EntityKind kind;

    LearnedEntityTag(NamespacedKey key, Collection<EntityType> members, EntityKind kind) {
        super(key, members);
        this.kind = kind;
    }

    @Override
    public boolean isTagged(EntityType type) {
        return super.isTagged(type) || ModdedEnums.isLearned(type, kind);
    }

    @Override
    public Set<EntityType> getValues() {
        Set<EntityType> values = EnumSet.noneOf(EntityType.class);
        values.addAll(super.getValues());
        ModdedEnums.learned(kind).forEach(values::add);
        return Collections.unmodifiableSet(values);
    }
}
