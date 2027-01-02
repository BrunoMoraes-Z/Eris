// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.PiglinBridge;
import dev.brms.eris.mc1211.platform.mixin.AbstractPiglinAccess;
import dev.brms.eris.mc1211.platform.mixin.PiglinAccess;
import net.minecraft.world.entity.ai.Brain;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.monster.piglin.AbstractPiglin;
import net.minecraft.world.entity.monster.piglin.Piglin;

/**
 * The piglin members of an entity (ADR-071 "Mob data"), resolved on every call. Hunting, the
 * crossbow and the dance are the {@code Piglin}'s; a brute answers {@code false} and takes nothing.
 */
final class McPiglin implements PiglinBridge {

    private final McEntity entity;

    McPiglin(McEntity entity) {
        this.entity = entity;
    }

    private AbstractPiglin read() {
        return entity.handle() instanceof AbstractPiglin piglin ? piglin : null;
    }

    private AbstractPiglin written(String operation) {
        entity.bridge.requireMainThread(operation);
        return entity.writable() instanceof AbstractPiglin piglin ? piglin : null;
    }

    @Override
    public boolean immuneToZombification() {
        AbstractPiglin piglin = read();
        return piglin != null && ((AbstractPiglinAccess) piglin).eris$immune();
    }

    @Override
    public void setImmuneToZombification(boolean immune) {
        AbstractPiglin piglin = written("piglin immunity");
        if (piglin != null) {
            piglin.setImmuneToZombification(immune);
        }
    }

    @Override
    public boolean converting() {
        AbstractPiglin piglin = read();
        return piglin != null && piglin.isConverting();
    }

    @Override
    public int conversionTicks() {
        AbstractPiglin piglin = read();
        return piglin != null && piglin.isConverting()
                ? ((AbstractPiglinAccess) piglin).eris$timeInOverworld()
                : 0;
    }

    @Override
    public void setConversionTicks(int ticks) {
        AbstractPiglin piglin = written("piglin conversion");
        if (piglin != null) {
            ((AbstractPiglinAccess) piglin).eris$setTimeInOverworld(ticks);
        }
    }

    @Override
    public boolean canHunt() {
        AbstractPiglin piglin = read();
        return piglin != null && ((AbstractPiglinAccess) piglin).eris$canHunt();
    }

    @Override
    public void setCanHunt(boolean hunt) {
        if (written("piglin hunting") instanceof Piglin piglin) {
            ((PiglinAccess) piglin).eris$setCannotHunt(!hunt);
        }
    }

    @Override
    public boolean chargingCrossbow() {
        return read() instanceof Piglin piglin && ((PiglinAccess) piglin).eris$chargingCrossbow();
    }

    @Override
    public void setChargingCrossbow(boolean charging) {
        if (written("piglin crossbow") instanceof Piglin piglin) {
            piglin.setChargingCrossbow(charging);
        }
    }

    @Override
    public boolean dancing() {
        return read() instanceof Piglin piglin && piglin.isDancing();
    }

    /** As {@code CraftPiglin#setDancing}: the two memories the piglin's own tick reads. */
    @Override
    public void setDancing(long ticks) {
        if (!(written("piglin dance") instanceof Piglin piglin)) {
            return;
        }
        Brain<Piglin> brain = piglin.getBrain();
        if (ticks == 0) {
            brain.eraseMemory(MemoryModuleType.DANCING);
            brain.eraseMemory(MemoryModuleType.CELEBRATE_LOCATION);
        } else if (ticks < 0) {
            brain.setMemory(MemoryModuleType.DANCING, true);
            brain.setMemory(MemoryModuleType.CELEBRATE_LOCATION, piglin.getOnPos());
        } else {
            brain.setMemoryWithExpiry(MemoryModuleType.DANCING, true, ticks);
            brain.setMemoryWithExpiry(
                    MemoryModuleType.CELEBRATE_LOCATION, piglin.getOnPos(), ticks);
        }
    }
}
