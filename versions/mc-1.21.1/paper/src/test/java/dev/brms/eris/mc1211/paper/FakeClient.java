// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.BorderView;
import dev.brms.eris.bridge.ClientBridge;
import dev.brms.eris.bridge.EffectInfo;
import dev.brms.eris.bridge.EquipmentSlotKind;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.ResourcePack;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

/** What one client was sent (ADR-072), one line per call in order. */
final class FakeClient implements ClientBridge {

    final List<String> sent = new CopyOnWriteArrayList<>();
    final List<ResourcePack> packs = new CopyOnWriteArrayList<>();
    volatile Optional<BorderView> border = Optional.empty();

    @Override
    public void blockDamage(int sourceId, int x, int y, int z, int stage) {
        sent.add("damage " + sourceId + " " + x + "," + y + "," + z + " " + stage);
    }

    @Override
    public void signText(
            int x, int y, int z, List<String> linesJson, String color, boolean glowing) {
        sent.add("sign " + x + "," + y + "," + z + " " + linesJson + " " + color + " " + glowing);
    }

    @Override
    public void equipment(int entityId, Map<EquipmentSlotKind, ItemSnapshot> equipment) {
        sent.add("equipment " + entityId + " " + new java.util.TreeMap<>(equipment));
    }

    @Override
    public void effect(int entityId, EffectInfo effect) {
        sent.add("effect " + entityId + " " + effect);
    }

    @Override
    public void removeEffect(int entityId, String effectKey) {
        sent.add("removeEffect " + entityId + " " + effectKey);
    }

    @Override
    public void experience(float progress, int level) {
        sent.add("experience " + progress + " " + level);
    }

    @Override
    public void hurtAnimation(int entityId, float yaw) {
        sent.add("hurt " + entityId + " " + yaw);
    }

    @Override
    public void entityEvent(int entityId, int event) {
        sent.add("event " + entityId + " " + event);
    }

    @Override
    public void showCredits() {
        sent.add("credits");
    }

    @Override
    public void showDemo() {
        sent.add("demo");
    }

    @Override
    public void showElderGuardian(boolean silent) {
        sent.add("guardian " + silent);
    }

    @Override
    public void completions(Completions change, List<String> words) {
        sent.add("completions " + change + " " + words);
    }

    @Override
    public void addResourcePack(ResourcePack pack) {
        packs.add(pack);
        sent.add("pack " + pack.id());
    }

    @Override
    public void removeResourcePack(Optional<UUID> id) {
        packs.removeIf(pack -> id.isEmpty() || pack.id().equals(id.get()));
        sent.add("removePack " + id.map(UUID::toString).orElse("all"));
    }

    @Override
    public void permissionLevel(int level) {
        sent.add("permission " + level);
    }

    @Override
    public void border(Optional<BorderView> border) {
        this.border = border;
        sent.add("border " + border);
    }

    @Override
    public void transfer(String host, int port) {
        sent.add("transfer " + host + ":" + port);
    }
}
