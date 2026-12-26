// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.HorseBridge;
import dev.brms.eris.bridge.InventoryBridge;
import dev.brms.eris.mc1211.platform.HorseTemperCarrier;
import dev.brms.eris.mc1211.platform.mixin.AbstractHorseFlagsAccess;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.horse.AbstractHorse;

/** The horse members of an entity (ADR-057 section 8), resolved on every call. */
final class McHorse implements HorseBridge {

    // AbstractHorse's private flag bits.
    private static final int FLAG_STANDING = 32;
    private static final int FLAG_OPEN_MOUTH = 64;

    private final McEntity entity;
    private final Breed breed;

    McHorse(McEntity entity, Breed breed) {
        this.entity = entity;
        this.breed = breed;
    }

    private AbstractHorse horse() {
        Entity live = entity.live();
        return live instanceof AbstractHorse horse ? horse : null;
    }

    private AbstractHorse written(String operation) {
        entity.bridge.requireMainThread(operation);
        return horse();
    }

    private boolean flag(int bit) {
        AbstractHorse horse = horse();
        return horse != null && ((AbstractHorseFlagsAccess) horse).eris$getFlag(bit);
    }

    private void flag(String operation, int bit, boolean value) {
        AbstractHorse horse = written(operation);
        if (horse != null) {
            ((AbstractHorseFlagsAccess) horse).eris$setFlag(bit, value);
        }
    }

    @Override
    public Breed breed() {
        return breed;
    }

    @Override
    public int domestication() {
        AbstractHorse horse = horse();
        return horse == null ? 0 : horse.getTemper();
    }

    @Override
    public void setDomestication(int temper) {
        AbstractHorse horse = written("horse domestication");
        if (horse != null) {
            horse.setTemper(temper);
        }
    }

    @Override
    public int maxDomestication() {
        AbstractHorse horse = horse();
        return horse == null ? 0 : horse.getMaxTemper();
    }

    @Override
    public void setMaxDomestication(int max) {
        AbstractHorse horse = written("horse max domestication");
        if (horse != null && max > 0) {
            ((HorseTemperCarrier) horse).eris$setMaxTemper(max);
        }
    }

    private AttributeInstance jumpAttribute(AbstractHorse horse) {
        return horse == null ? null : horse.getAttribute(Attributes.JUMP_STRENGTH);
    }

    @Override
    public double jumpStrength() {
        AttributeInstance jump = jumpAttribute(horse());
        return jump == null ? 0 : jump.getValue();
    }

    @Override
    public void setJumpStrength(double strength) {
        AttributeInstance jump = jumpAttribute(written("horse jump strength"));
        // A non-finite base would be saved with the entity.
        if (jump != null && Double.isFinite(strength)) {
            jump.setBaseValue(strength);
        }
    }

    @Override
    public boolean grazing() {
        AbstractHorse horse = horse();
        return horse != null && horse.isEating();
    }

    @Override
    public void setGrazing(boolean grazing) {
        AbstractHorse horse = written("horse grazing");
        if (horse != null) {
            horse.setEating(grazing);
        }
    }

    @Override
    public boolean rearing() {
        return flag(FLAG_STANDING);
    }

    @Override
    public void setRearing(boolean rearing) {
        flag("horse rearing", FLAG_STANDING, rearing);
    }

    @Override
    public boolean mouthOpen() {
        return flag(FLAG_OPEN_MOUTH);
    }

    @Override
    public void setMouthOpen(boolean open) {
        flag("horse mouth", FLAG_OPEN_MOUTH, open);
    }

    @Override
    public InventoryBridge inventory() {
        entity.bridge.requireMainThread("horse inventory");
        return McInventory.ofHorse(entity.bridge, entity);
    }
}
