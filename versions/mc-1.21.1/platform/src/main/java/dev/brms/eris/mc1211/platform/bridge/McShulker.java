// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.BlockSide;
import dev.brms.eris.bridge.ShulkerBridge;
import dev.brms.eris.mc1211.platform.mixin.ShulkerAccess;
import java.util.Optional;
import net.minecraft.world.entity.monster.Shulker;
import net.minecraft.world.item.DyeColor;

/** The shulker members of an entity (ADR-071 "Mob data"), resolved on every call. */
final class McShulker implements ShulkerBridge {

    private final McEntity entity;

    McShulker(McEntity entity) {
        this.entity = entity;
    }

    private Shulker read() {
        return entity.handle() instanceof Shulker shulker ? shulker : null;
    }

    private Shulker written(String operation) {
        entity.bridge.requireMainThread(operation);
        return entity.writable() instanceof Shulker shulker ? shulker : null;
    }

    @Override
    public Optional<String> color() {
        Shulker shulker = read();
        DyeColor dye = shulker == null ? null : shulker.getColor();
        return dye == null ? Optional.empty() : Optional.of(dye.getSerializedName());
    }

    @Override
    public void setColor(String color) {
        Shulker shulker = written("shulker color");
        if (shulker == null) {
            return;
        }
        if (color == null) {
            shulker.setVariant(Optional.empty());
            return;
        }
        DyeColor dye = DyeColor.byName(color, null);
        if (dye != null) {
            shulker.setVariant(Optional.of(dye));
        }
    }

    @Override
    public int peek() {
        Shulker shulker = read();
        return shulker == null ? 0 : ((ShulkerAccess) shulker).eris$rawPeek();
    }

    @Override
    public void setPeek(int percent) {
        Shulker shulker = written("shulker peek");
        if (shulker != null) {
            ((ShulkerAccess) shulker).eris$setRawPeek(Math.max(0, Math.min(100, percent)));
        }
    }

    @Override
    public BlockSide attachedFace() {
        Shulker shulker = read();
        return shulker == null ? BlockSide.DOWN : BlockSide.valueOf(shulker.getAttachFace().name());
    }

    @Override
    public void setAttachedFace(BlockSide side) {
        Shulker shulker = written("shulker attached face");
        if (shulker != null && side != null) {
            ((ShulkerAccess) shulker).eris$setAttachFace(McWorldWrites.direction(side));
        }
    }
}
