// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.SheepBridge;
import java.util.Optional;
import net.minecraft.world.entity.animal.Sheep;
import net.minecraft.world.item.DyeColor;

/**
 * The sheep members of an entity (ADR-071 "Mob data"), resolved on every call. The writes are the
 * game's own setters, as {@code CraftSheep} of Paper: no event and no wool.
 */
final class McSheep implements SheepBridge {

    private final McEntity entity;

    McSheep(McEntity entity) {
        this.entity = entity;
    }

    private Sheep written(String operation) {
        entity.bridge.requireMainThread(operation);
        return entity.writable() instanceof Sheep sheep ? sheep : null;
    }

    @Override
    public Optional<String> color() {
        return entity.handle() instanceof Sheep sheep
                ? Optional.of(sheep.getColor().getSerializedName())
                : Optional.empty();
    }

    @Override
    public void setColor(String color) {
        Sheep sheep = written("sheep color");
        DyeColor dye = color == null ? null : DyeColor.byName(color, null);
        if (sheep != null && dye != null) {
            sheep.setColor(dye);
        }
    }

    @Override
    public boolean sheared() {
        return entity.handle() instanceof Sheep sheep && sheep.isSheared();
    }

    @Override
    public void setSheared(boolean sheared) {
        Sheep sheep = written("sheep fleece");
        if (sheep != null) {
            sheep.setSheared(sheared);
        }
    }
}
