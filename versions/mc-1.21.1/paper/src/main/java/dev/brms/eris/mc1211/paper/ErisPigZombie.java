// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedPigZombie;

/**
 * A zombified piglin, which {@code PigZapEvent} demands by type (ADR-050). Anger, age and
 * conversion are not implemented.
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "cast"})
public class ErisPigZombie extends UnsupportedPigZombie {

    public ErisPigZombie(ErisServer server, LivingEntityBridge bridge) {
        super(server, bridge);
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

    // What the bridge does not carry answers a neutral value: a read in a listener never throws.

    @Override
    public int getAnger() {
        return 0;
    }

    @Override
    public boolean isAngry() {
        return false;
    }

    /** A zombified piglin never converts. */
    @Override
    public boolean isConverting() {
        return false;
    }

    /** As {@code CraftPigZombie}, which has no conversion at all. */
    @Override
    public int getConversionTime() {
        throw new UnsupportedOperationException("Not supported by this Entity.");
    }

    @Override
    public boolean canBreakDoors() {
        return false;
    }

    @Override
    public boolean isArmsRaised() {
        return false;
    }

    @Override
    public boolean isDrowning() {
        return false;
    }

    @Override
    public boolean isVillager() {
        return false;
    }

    @Override
    public boolean shouldBurnInDay() {
        return false;
    }

    @Override
    public boolean supportsBreakingDoors() {
        return true;
    }

    @Override
    public org.bukkit.entity.Villager.Profession getVillagerProfession() {
        return null;
    }
}
