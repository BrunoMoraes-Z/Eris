// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import com.google.common.base.Preconditions;
import dev.brms.eris.bridge.HorseBridge;
import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedAbstractHorse;
import org.bukkit.entity.Horse;
import org.bukkit.inventory.AbstractHorseInventory;

/**
 * An {@code AbstractHorse}: a horse, donkey, mule, llama, camel, or a mod's horse known by its game
 * class (ADR-057 section 8). Owner and tame state are those of {@link ErisTameable}. The members
 * follow {@code CraftAbstractHorse} of Paper 1.21.1 build 133 (read with {@code javap -c}): its
 * argument checks here, then one read or write of the {@link HorseBridge}. The interfaces of the
 * single breeds ({@code Horse}, {@code Llama}, ...) are not given.
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "cast"})
public class ErisAbstractHorse extends UnsupportedAbstractHorse {

    private final ErisServer server;

    public ErisAbstractHorse(ErisServer server, LivingEntityBridge bridge) {
        super(server, bridge);
        this.server = server;
    }

    /** Null when the platform gives no view: reads are then neutral and writes ignored. */
    private HorseBridge horse() {
        return entityBridge().horse().orElse(null);
    }

    private void write(String member, java.util.function.Consumer<HorseBridge> change) {
        HorseBridge horse = horse();
        if (horse == null) {
            server.objects().ignoreWrite("AbstractHorse#" + member);
            return;
        }
        AsyncGuard.run(server, "AbstractHorse#" + member, () -> change.accept(horse));
    }

    /** As Paper, which answers the breed's own constant; a mod's horse, its nearest breed. */
    @Override
    public Horse.Variant getVariant() {
        if (horse() == null) {
            return Horse.Variant.HORSE;
        }
        return switch (horse().breed()) {
            case HORSE -> Horse.Variant.HORSE;
            case DONKEY -> Horse.Variant.DONKEY;
            case MULE -> Horse.Variant.MULE;
            case ZOMBIE_HORSE -> Horse.Variant.UNDEAD_HORSE;
            case SKELETON_HORSE -> Horse.Variant.SKELETON_HORSE;
            case LLAMA -> Horse.Variant.LLAMA;
            case CAMEL -> Horse.Variant.CAMEL;
        };
    }

    @Override
    public void setVariant(Horse.Variant variant) {
        throw new UnsupportedOperationException("Not supported.");
    }

    @Override
    public int getDomestication() {
        return horse() == null ? 0 : horse().domestication();
    }

    @Override
    public void setDomestication(int level) {
        int max = getMaxDomestication();
        Preconditions.checkArgument(
                level >= 0 && level <= max,
                "Domestication level (%s) need to be between %s and %s (max domestication)",
                level,
                0,
                max);
        write("setDomestication", horse -> horse.setDomestication(level));
    }

    @Override
    public int getMaxDomestication() {
        return horse() == null ? 100 : horse().maxDomestication();
    }

    @Override
    public void setMaxDomestication(int level) {
        Preconditions.checkArgument(
                level > 0, "Max domestication (%s) cannot be zero or less", level);
        write("setMaxDomestication", horse -> horse.setMaxDomestication(level));
    }

    @Override
    public double getJumpStrength() {
        return horse() == null ? 0.0 : horse().jumpStrength();
    }

    @Override
    public void setJumpStrength(double strength) {
        Preconditions.checkArgument(
                strength >= 0, "Jump strength (%s) cannot be less than zero", strength);
        write("setJumpStrength", horse -> horse.setJumpStrength(strength));
    }

    @Override
    public boolean isEatingHaystack() {
        return horse() != null && horse().grazing();
    }

    @Override
    public void setEatingHaystack(boolean eating) {
        write("setEatingHaystack", horse -> horse.setGrazing(eating));
    }

    @Override
    public boolean isEatingGrass() {
        return horse() != null && horse().grazing();
    }

    @Override
    public void setEatingGrass(boolean eating) {
        write("setEatingGrass", horse -> horse.setGrazing(eating));
    }

    @Override
    public boolean isRearing() {
        return horse() != null && horse().rearing();
    }

    @Override
    public void setRearing(boolean rearing) {
        write("setRearing", horse -> horse.setRearing(rearing));
    }

    @Override
    public boolean isEating() {
        return horse() != null && horse().mouthOpen();
    }

    @Override
    public void setEating(boolean eating) {
        write("setEating", horse -> horse.setMouthOpen(eating));
    }

    @Override
    public AbstractHorseInventory getInventory() {
        HorseBridge horse = horse();
        if (horse == null) {
            return (AbstractHorseInventory) CarriedInventories.of(server, entityBridge(), self());
        }
        dev.brms.eris.bridge.InventoryBridge view =
                server.readOnMainThread("horse inventory", horse::inventory);
        org.bukkit.inventory.InventoryHolder holder = (org.bukkit.inventory.InventoryHolder) self();
        ErisInventory known = server.objects().inventory(view, holder);
        // A view first seen after the horse was gone has no holder, and so not this class.
        return known instanceof AbstractHorseInventory saddled
                ? saddled
                : (AbstractHorseInventory) server.objects().newInventory(view, holder);
    }
}
