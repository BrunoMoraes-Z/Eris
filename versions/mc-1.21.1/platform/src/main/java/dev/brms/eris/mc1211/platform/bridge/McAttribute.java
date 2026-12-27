// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.AttributeBridge;
import dev.brms.eris.bridge.AttributeModifierInfo;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;

/**
 * One attribute of one entity (ADR-066). It resolves the live entity on each call. The reads use
 * the {@code AttributeMap} getters, which do not create an instance; {@code getAttribute} does, and
 * only the main thread methods call it, as Paper's {@code CraftAttributeMap} does.
 */
final class McAttribute implements AttributeBridge {

    private final McEntity owner;
    private final String key;
    private final Holder<Attribute> attribute;

    McAttribute(McEntity owner, String key, Holder<Attribute> attribute) {
        this.owner = owner;
        this.key = key;
        this.attribute = attribute;
    }

    private LivingEntity living() {
        Entity entity = owner.live();
        return entity instanceof LivingEntity living
                        && living.getAttributes().hasAttribute(attribute)
                ? living
                : null;
    }

    @Override
    public String key() {
        return key;
    }

    @Override
    public double baseValue() {
        return read(false);
    }

    @Override
    public double value() {
        return read(true);
    }

    /** A racy read off the server thread that fails answers the default (ADR-009 rule 1). */
    private double read(boolean modified) {
        try {
            LivingEntity living = living();
            if (living == null) {
                return defaultValue();
            }
            return modified
                    ? living.getAttributes().getValue(attribute)
                    : living.getAttributes().getBaseValue(attribute);
        } catch (RuntimeException e) {
            if (owner.server.isSameThread()) {
                throw e;
            }
            return defaultValue();
        }
    }

    @Override
    public double defaultValue() {
        return attribute.value().getDefaultValue();
    }

    /** The entity's own instance, created on first use; null when gone. */
    private AttributeInstance instance(String operation) {
        owner.bridge.requireMainThread(operation);
        LivingEntity living = living();
        return living == null ? null : living.getAttribute(attribute);
    }

    /** As {@link #instance}, for a change: none on a mod machine (ADR-040 section 3). */
    private AttributeInstance writableInstance(String operation) {
        AttributeInstance found = instance(operation);
        return owner.writable() == null ? null : found;
    }

    @Override
    public void setBaseValue(double value) {
        AttributeInstance instance = writableInstance("attribute value");
        if (instance != null) {
            instance.setBaseValue(value);
        }
    }

    @Override
    public List<AttributeModifierInfo> modifiers() {
        AttributeInstance instance = instance("attribute modifiers");
        if (instance == null) {
            return List.of();
        }
        List<AttributeModifierInfo> result = new ArrayList<>();
        for (AttributeModifier modifier : instance.getModifiers()) {
            result.add(
                    new AttributeModifierInfo(
                            modifier.id().toString(),
                            modifier.amount(),
                            AttributeModifierInfo.Operation.values()[
                                    modifier.operation().ordinal()]));
        }
        return result;
    }

    @Override
    public void addModifier(AttributeModifierInfo modifier, boolean persistent) {
        ResourceLocation id = ResourceLocation.tryParse(modifier.key());
        if (id == null) {
            throw new IllegalArgumentException("Not a resource location: " + modifier.key());
        }
        AttributeInstance instance = writableInstance("attribute modifier");
        if (instance == null) {
            return;
        }
        AttributeModifier made =
                new AttributeModifier(
                        id,
                        modifier.amount(),
                        AttributeModifier.Operation.values()[modifier.operation().ordinal()]);
        // Both throw IllegalArgumentException for a key that is already there, as on Paper.
        if (persistent) {
            instance.addPermanentModifier(made);
        } else {
            instance.addTransientModifier(made);
        }
    }

    @Override
    public boolean removeModifier(String modifierKey) {
        ResourceLocation id = ResourceLocation.tryParse(modifierKey);
        AttributeInstance instance = writableInstance("attribute modifier");
        return id != null && instance != null && instance.removeModifier(id);
    }
}
