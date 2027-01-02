// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import com.google.common.collect.ImmutableList;
import dev.brms.eris.bridge.ItemSnapshot;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.bukkit.configuration.serialization.DelegateDeserialization;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.CrossbowMeta;

/**
 * Meta of a crossbow (ADR-048 Amendment B): the loaded projectiles are the component {@code
 * minecraft:charged_projectiles}, a list of stacks. The rules are those of Paper's {@code
 * CraftMetaCrossbow} (build 133): a null or empty list takes the component away, a null or empty
 * item is refused, and any other item is accepted, an arrow or not.
 */
@DelegateDeserialization(ErisItemMeta.class)
@SuppressWarnings({"deprecation", "removal", "unchecked"})
final class ErisCrossbowMeta extends ErisItemMeta implements CrossbowMeta {

    private static final String PROJECTILES = "minecraft:charged_projectiles";

    ErisCrossbowMeta(ErisServer server, ItemSnapshot data) {
        super(server, data);
    }

    /** The stored stacks, as they are: one that is not rewritten keeps its every component. */
    private List<Object> loaded() {
        return tree(PROJECTILES) instanceof List<?> list
                ? new ArrayList<>(list)
                : new ArrayList<>();
    }

    @Override
    public boolean hasChargedProjectiles() {
        return !loaded().isEmpty();
    }

    @Override
    public List<ItemStack> getChargedProjectiles() {
        ImmutableList.Builder<ItemStack> result = ImmutableList.builder();
        for (Object entry : loaded()) {
            if (entry instanceof Map<?, ?> tree) {
                result.add(server().items().stack(PaperMetaFormat.nestedStack(tree)));
            }
        }
        return result.build();
    }

    @Override
    public void setChargedProjectiles(List<ItemStack> projectiles) {
        clear(PROJECTILES);
        if (projectiles != null) {
            projectiles.forEach(this::addChargedProjectile);
        }
    }

    @Override
    public void addChargedProjectile(ItemStack item) {
        if (item == null) {
            throw new IllegalArgumentException("item");
        }
        ItemSnapshot snapshot = server().items().snapshotOf(item);
        if (snapshot.isEmpty()) {
            throw new IllegalArgumentException("Item cannot be empty");
        }
        List<Object> stored = loaded();
        stored.add(PaperMetaFormat.nestedStack(snapshot));
        put(PROJECTILES, stored);
    }

    @Override
    public ErisCrossbowMeta clone() {
        return (ErisCrossbowMeta) super.clone();
    }
}
