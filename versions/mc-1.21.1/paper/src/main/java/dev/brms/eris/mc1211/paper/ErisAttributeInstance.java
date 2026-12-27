// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import com.google.common.base.Preconditions;
import dev.brms.eris.bridge.AttributeBridge;
import dev.brms.eris.bridge.AttributeModifierInfo;
import dev.brms.eris.mc1211.paper.generated.UnsupportedAttributeInstance;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.kyori.adventure.key.Key;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.inventory.EquipmentSlotGroup;

/**
 * An {@code AttributeInstance} over an {@link AttributeBridge} (ADR-066), with the checks of
 * Paper's {@code CraftAttributeInstance} (1.21.1 build 133, {@code javap}). Modifiers are
 * identified by their key; a {@code UUID} becomes the key Paper's {@code AttributeMappings} gives
 * it.
 */
final class ErisAttributeInstance extends UnsupportedAttributeInstance {

    /**
     * Paper's table of the ids vanilla used before modifiers had keys, {@code AttributeMappings}.
     */
    private static final Map<UUID, String> OLD_IDS = new HashMap<>();

    static {
        add("c1c72771-8b8e-ba4a-ace0-81a93c8928b2", "armor.body");
        add("7107de5e-7ce8-4030-940e-514c1f160890", "effect.slowness");
        add("60b1b7db-fffd-4ad0-817c-d6c6a93d8a45", "enchantment.aqua_affinity");
        add("49455a49-7ec5-45ba-b886-3b90b23a1718", "attacking");
        add("020e0dfb-87ae-4653-9556-831010e291a0", "attacking");
        add("55fced67-e92a-486e-9800-b47f202c4386", "effect.minining_fatigue");
        add("b9716dbd-50df-4080-850e-70347d24e687", "enchantment.soul_speed");
        add("92437d00-c3a7-4f2e-8f6c-1f21585d5dd0", "enchantment.swift_sneak");
        add("5cd17e52-a79a-43d3-a529-90fde04b181e", "drinking");
        add("736565d2-e1a7-403d-a3f8-1aeb3e302542", "creative_mode_block_range");
        add("3ceb37c0-db62-46b5-bd02-785457b01d96", "enchantment.efficiency");
        add("5d6f0ba2-1186-46ac-b896-c61c5cee99cc", "effect.health_boost");
        add("7e0292f2-9434-48d5-a29f-9583af7df27f", "covered");
        add("eae29cf0-701e-4ed6-883a-96f798f3dab5", "effect.absorption");
        add("98491ef6-97b1-4584-ae82-71a8cc85cf73", "creative_mode_entity_range");
        add("cc5af142-2bd2-4215-b636-2605aed11727", "effect.unluck");
        add("d8499b04-0e66-4726-ab29-64469d734e0d", "armor.leggings");
        add("5d3d087b-debe-4037-b53e-d84f3ff51f17", "enchantment.sweeping_edge");
        add("91aeaa56-376b-4498-935b-2f7f68070635", "effect.speed");
        add("87f46a96-686f-4796-b035-22e16ee9e038", "enchantment.soul_speed");
        add("07a65791-f64d-4e79-86c7-f83932f007ec", "enchantment.respiration");
        add("9e362924-01de-4ddd-a2b2-d0f7a405a174", "suffocating");
        add("662a6b8d-da3e-4c1c-8813-96ea6097278d", "sprinting");
        add("9f3d476d-c118-4544-8365-64846904b48e", "armor.chestplate");
        add("b572ecd2-ac0c-4071-abde-9594af072a37", "enchantment.fire_protection");
        add("648d7064-6a60-4f59-8abe-c2c23a6dd7a9", "effect.strength");
        add("fa233e1c-4180-4865-b01b-bcce9785aca3", "base_attack_speed");
        add("c0105bf3-aef8-46b0-9ebc-92943757ccbe", "effect.jump_boost");
        add("03c3c89d-7037-4b42-869f-b146bcb64d2e", "effect.luck");
        add("1eaf83ff-7207-4596-b37a-d7a07b3ec4ce", "powder_snow");
        add("845db27c-c624-495f-8c9f-6020a9a58b6b", "armor.boots");
        add("af8b6e3f-3328-4c0a-aa36-5ba2bb9dbef3", "effect.haste");
        add("2ad3f246-fee1-4e67-b886-69fd380bb150", "armor.helmet");
        add("b9766b59-9566-4402-bc1f-2ee2a276d836", "baby");
        add("22653b89-116e-49dc-9b6b-9971489b5be5", "effect.weakness");
        add("40a9968f-5c66-4e2f-b7f4-2ec2f4b3e450", "enchantment.blast_protection");
        add("6555be74-63b3-41f1-a245-77833b3c2562", "evil");
        add("766bfa64-11f3-11ea-8d71-362b9e155667", "baby");
        add("11dc269a-4476-46c0-aff3-9e17d7eb6801", "enchantment.depth_strider");
        add("cb3f55d3-645c-4f38-a497-9c13a33db5cf", "base_attack_damage");
    }

    private static void add(String id, String path) {
        OLD_IDS.put(UUID.fromString(id), path);
    }

    static NamespacedKey keyOf(UUID uuid) {
        String old = OLD_IDS.get(uuid);
        return NamespacedKey.minecraft(old != null ? old : uuid.toString());
    }

    private final ErisServer server;
    private final AttributeBridge bridge;
    private final Attribute attribute;

    ErisAttributeInstance(ErisServer server, AttributeBridge bridge, Attribute attribute) {
        this.server = server;
        this.bridge = bridge;
        this.attribute = attribute;
    }

    @Override
    public Attribute getAttribute() {
        return attribute;
    }

    @Override
    public double getBaseValue() {
        return bridge.baseValue();
    }

    @Override
    public void setBaseValue(double value) {
        AsyncGuard.run(server, "AttributeInstance#setBaseValue", () -> bridge.setBaseValue(value));
    }

    @Override
    public double getValue() {
        return bridge.value();
    }

    @Override
    public double getDefaultValue() {
        return bridge.defaultValue();
    }

    @Override
    public Collection<AttributeModifier> getModifiers() {
        List<AttributeModifierInfo> found =
                server.readOnMainThread("attribute modifiers", bridge::modifiers);
        List<AttributeModifier> result = new ArrayList<>(found.size());
        for (AttributeModifierInfo modifier : found) {
            result.add(toBukkit(modifier));
        }
        return result;
    }

    private static AttributeModifier toBukkit(AttributeModifierInfo info) {
        return new AttributeModifier(
                NamespacedKey.fromString(info.key()),
                info.amount(),
                AttributeModifier.Operation.values()[info.operation().ordinal()],
                EquipmentSlotGroup.ANY);
    }

    @Override
    public AttributeModifier getModifier(Key key) {
        Preconditions.checkArgument(key != null, "Key cannot be null");
        String wanted = key.asString();
        for (AttributeModifier modifier : getModifiers()) {
            if (modifier.getKey().asString().equals(wanted)) {
                return modifier;
            }
        }
        return null;
    }

    @Override
    public void removeModifier(Key key) {
        Preconditions.checkArgument(key != null, "Key cannot be null");
        remove(key.asString());
    }

    private void remove(String key) {
        AsyncGuard.run(
                server, "AttributeInstance#removeModifier", () -> bridge.removeModifier(key));
    }

    @Override
    @SuppressWarnings("removal") // the UUID methods plugins still call
    public AttributeModifier getModifier(UUID uuid) {
        Preconditions.checkArgument(uuid != null, "UUID cannot be null");
        return getModifier((Key) keyOf(uuid));
    }

    @Override
    @SuppressWarnings("removal")
    public void removeModifier(UUID uuid) {
        Preconditions.checkArgument(uuid != null, "UUID cannot be null");
        remove(keyOf(uuid).asString());
    }

    @Override
    public void addModifier(AttributeModifier modifier) {
        add(modifier, true);
    }

    @Override
    public void addTransientModifier(AttributeModifier modifier) {
        add(modifier, false);
    }

    private void add(AttributeModifier modifier, boolean persistent) {
        Preconditions.checkArgument(modifier != null, "modifier");
        AttributeModifierInfo info =
                new AttributeModifierInfo(
                        modifier.getKey().asString(),
                        modifier.getAmount(),
                        AttributeModifierInfo.Operation.values()[
                                modifier.getOperation().ordinal()]);
        AsyncGuard.run(
                server,
                "AttributeInstance#addModifier",
                () -> bridge.addModifier(info, persistent));
    }

    @Override
    public void removeModifier(AttributeModifier modifier) {
        Preconditions.checkArgument(modifier != null, "modifier");
        remove(modifier.getKey().asString());
    }
}
