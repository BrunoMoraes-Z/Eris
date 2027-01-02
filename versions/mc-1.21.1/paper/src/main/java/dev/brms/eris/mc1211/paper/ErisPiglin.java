// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedPiglin;

/** A piglin (ADR-071 W2), a baby or not. The rest of what the interface adds is not implemented. */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "cast"})
public class ErisPiglin extends UnsupportedPiglin {

    private final ErisServer server;

    public ErisPiglin(ErisServer server, LivingEntityBridge bridge) {
        super(server, bridge);
        this.server = server;
    }

    /** As {@code CraftPiglinAbstract} and {@code CraftZombie}: the age tells a baby. */
    @Override
    public boolean isBaby() {
        return !isAdult();
    }

    @Override
    public void setBaby(boolean baby) {
        if (baby) {
            setBaby();
        } else {
            setAdult();
        }
    }

    private dev.brms.eris.bridge.PiglinBridge view() {
        return ((dev.brms.eris.bridge.LivingEntityBridge) entityBridge()).piglin().orElse(null);
    }

    private void write(
            String member, java.util.function.Consumer<dev.brms.eris.bridge.PiglinBridge> change) {
        dev.brms.eris.bridge.PiglinBridge view = view();
        if (view == null) {
            server.objects().ignoreWrite("Piglin#" + member);
            return;
        }
        AsyncGuard.run(server, "Piglin#" + member, () -> change.accept(view));
    }

    @Override
    public boolean isImmuneToZombification() {
        return view() != null && view().immuneToZombification();
    }

    @Override
    public boolean isConverting() {
        return view() != null && view().converting();
    }

    /** As {@code CraftPiglinAbstract}: only a piglin that is converting has a time. */
    @Override
    public int getConversionTime() {
        com.google.common.base.Preconditions.checkState(isConverting(), "Entity not converting");
        return view().conversionTicks();
    }

    @Override
    public void setConversionTime(int ticks) {
        write(
                "setConversionTime",
                view -> {
                    view.setConversionTicks(ticks < 0 ? -1 : ticks);
                    if (ticks < 0) {
                        view.setImmuneToZombification(false);
                    }
                });
    }

    @Override
    public void setImmuneToZombification(boolean immune) {
        write("setImmuneToZombification", view -> view.setImmuneToZombification(immune));
    }

    /** The names are followed, not Paper's inverted field (ADR-071). */
    @Override
    public boolean isAbleToHunt() {
        return view() != null && view().canHunt();
    }

    @Override
    public void setIsAbleToHunt(boolean hunt) {
        write("setIsAbleToHunt", view -> view.setCanHunt(hunt));
    }

    @Override
    public boolean isChargingCrossbow() {
        return view() != null && view().chargingCrossbow();
    }

    @Override
    public void setChargingCrossbow(boolean charging) {
        write("setChargingCrossbow", view -> view.setChargingCrossbow(charging));
    }

    @Override
    public boolean isDancing() {
        return view() != null && view().dancing();
    }

    @Override
    public void setDancing(boolean dancing) {
        write("setDancing", view -> view.setDancing(dancing ? -1 : 0));
    }

    @Override
    public void setDancing(long ticks) {
        write("setDancing", view -> view.setDancing(ticks));
    }

    /** The lists exist only in Paper: empty, which is true here, and never changed. */
    @Override
    public java.util.Set<org.bukkit.Material> getBarterList() {
        return java.util.Set.of();
    }

    @Override
    public java.util.Set<org.bukkit.Material> getInterestList() {
        return java.util.Set.of();
    }

    private boolean ignored(String member) {
        server.objects().ignoreWrite("Piglin#" + member);
        return false;
    }

    @Override
    public boolean addBarterMaterial(org.bukkit.Material material) {
        return ignored("addBarterMaterial");
    }

    @Override
    public boolean removeBarterMaterial(org.bukkit.Material material) {
        return ignored("removeBarterMaterial");
    }

    @Override
    public boolean addMaterialOfInterest(org.bukkit.Material material) {
        return ignored("addMaterialOfInterest");
    }

    @Override
    public boolean removeMaterialOfInterest(org.bukkit.Material material) {
        return ignored("removeMaterialOfInterest");
    }

    @Override
    public org.bukkit.inventory.Inventory getInventory() {
        return CarriedInventories.of(server, entityBridge(), self());
    }
}
