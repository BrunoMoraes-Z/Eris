// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.mc1211.paper.generated.UnsupportedBeacon;
import java.util.Map;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;

/**
 * The {@code Beacon} state (ADR-071 W2), with its custom name, which protection and logging plugins
 * read of any block with a block entity. The rest of the interface is not implemented.
 */
@SuppressWarnings({"unchecked", "removal", "deprecation"}) // erased stubs inherited
public final class ErisBeacon extends UnsupportedBeacon {

    private static final String NAME = "CustomName";

    ErisBeacon(ErisBlock block, ErisBlockData data, boolean placed, StateData pluginData) {
        super(block, data, placed, pluginData);
    }

    @Override
    public Component customName() {
        Map<String, Object> view = stateData().entity().view();
        return view.get(NAME) instanceof String json
                ? GsonComponentSerializer.gson().deserialize(json)
                : null;
    }

    /** As {@link ErisBanner}, {@code update} cannot take a name away. */
    @Override
    public void customName(Component name) {
        stateData()
                .entity()
                .edit(tags -> {
                    if (name == null) {
                        tags.remove(NAME);
                    } else {
                        tags.put(NAME, GsonComponentSerializer.gson().serialize(name));
                    }
                });
    }

    @Override
    public String getCustomName() {
        Component name = customName();
        return name == null ? null : LegacyComponentSerializer.legacySection().serialize(name);
    }

    @Override
    public void setCustomName(String name) {
        customName(
                name == null ? null : LegacyComponentSerializer.legacySection().deserialize(name));
    }

    // What the bridge does not carry answers a neutral value: a read in a listener never throws.

    @Override
    public int getTier() {
        return 0;
    }

    @Override
    public org.bukkit.potion.PotionEffect getPrimaryEffect() {
        return null;
    }

    @Override
    public org.bukkit.potion.PotionEffect getSecondaryEffect() {
        return null;
    }

    /** Paper's formula at tier 0. */
    @Override
    public double getEffectRange() {
        return 10;
    }

    @Override
    public java.util.Collection<org.bukkit.entity.LivingEntity> getEntitiesInRange() {
        return java.util.List.of();
    }

    @Override
    public boolean isLocked() {
        return false;
    }

    @Override
    public String getLock() {
        return "";
    }
}
