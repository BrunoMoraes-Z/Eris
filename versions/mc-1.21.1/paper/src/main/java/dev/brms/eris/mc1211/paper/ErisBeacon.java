// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.EffectInfo;
import dev.brms.eris.mc1211.paper.generated.UnsupportedBeacon;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.GameMode;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.LivingEntity;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.BoundingBox;

/**
 * The {@code Beacon} state (ADR-071 W2), with its custom name, which protection and logging plugins
 * read of any block with a block entity, and its tier, effects and lock (ADR-063 Amendment B).
 */
@SuppressWarnings({"unchecked", "removal", "deprecation"}) // erased stubs inherited
public final class ErisBeacon extends UnsupportedBeacon {

    private static final String NAME = "CustomName";
    private static final String LEVELS = "Levels";
    private static final String PRIMARY = "primary_effect";
    private static final String SECONDARY = "secondary_effect";
    private static final String LOCK = "Lock";

    private static final AtomicBoolean RANGE_WARNED = new AtomicBoolean();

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

    /** The base the game counted when the state was made; it is not written. */
    @Override
    public int getTier() {
        return EntityData.number(stateData().entity().view(), LEVELS, 0);
    }

    @Override
    public PotionEffect getPrimaryEffect() {
        String primary = text(PRIMARY);
        boolean stronger = getTier() >= 4 && primary.equals(text(SECONDARY));
        return primary.isEmpty() ? null : effect(primary, stronger ? 1 : 0);
    }

    /** None below the fourth tier, nor when it is the primary one, which is then stronger. */
    @Override
    public PotionEffect getSecondaryEffect() {
        String secondary = text(SECONDARY);
        return getTier() >= 4 && !secondary.isEmpty() && !secondary.equals(text(PRIMARY))
                ? effect(secondary, 0)
                : null;
    }

    /** An effect no beacon offers is dropped by the game when it is written. */
    @Override
    public void setPrimaryEffect(PotionEffectType type) {
        put(PRIMARY, type == null ? "" : type.getKey().toString());
    }

    @Override
    public void setSecondaryEffect(PotionEffectType type) {
        put(SECONDARY, type == null ? "" : type.getKey().toString());
    }

    @Override
    public double getEffectRange() {
        return getTier() * 10 + 10;
    }

    @Override
    public void setEffectRange(double range) {
        if (RANGE_WARNED.compareAndSet(false, true)) {
            org.bukkit.Bukkit.getLogger()
                    .warning("Beacon#setEffectRange is not implemented in Eris and is ignored.");
        }
    }

    @Override
    public void resetEffectRange() {
        // No range is ever set.
    }

    /** The players, without spectators, that a pulse of the live beacon would reach. */
    @Override
    public Collection<LivingEntity> getEntitiesInRange() {
        Block block = getBlock();
        if (!(block.getState(false) instanceof org.bukkit.block.Beacon live)) {
            return List.of();
        }
        World world = block.getWorld();
        BoundingBox box =
                BoundingBox.of(block)
                        .expand(live.getEffectRange())
                        .expandDirectional(0, world.getMaxHeight() - world.getMinHeight(), 0);
        return world.getPlayers().stream()
                .filter(player -> player.getGameMode() != GameMode.SPECTATOR)
                .filter(player -> box.overlaps(player.getBoundingBox()))
                .map(LivingEntity.class::cast)
                .toList();
    }

    @Override
    public boolean isLocked() {
        return !getLock().isEmpty();
    }

    @Override
    public String getLock() {
        return text(LOCK);
    }

    @Override
    public void setLock(String key) {
        put(LOCK, key == null ? "" : key);
    }

    private String text(String key) {
        return stateData().entity().view().get(key) instanceof String value ? value : "";
    }

    private void put(String key, String value) {
        stateData().entity().edit(tags -> tags.put(key, value));
    }

    private PotionEffect effect(String key, int amplifier) {
        int ticks = (9 + getTier() * 2) * 20;
        return ErisLivingEntity.effect(new EffectInfo(key, ticks, amplifier, true, true, true));
    }
}
