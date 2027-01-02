// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedSheep;

/** A sheep (ADR-071 W2), over its bridge view: a neutral answer when there is none. */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "cast"})
public class ErisSheep extends UnsupportedSheep {

    private final ErisServer server;

    public ErisSheep(ErisServer server, LivingEntityBridge bridge) {
        super(server, bridge);
        this.server = server;
    }

    private dev.brms.eris.bridge.SheepBridge view() {
        return ((dev.brms.eris.bridge.LivingEntityBridge) entityBridge()).sheep().orElse(null);
    }

    private void write(
            String member, java.util.function.Consumer<dev.brms.eris.bridge.SheepBridge> change) {
        dev.brms.eris.bridge.SheepBridge view = view();
        if (view == null) {
            server.objects().ignoreWrite("Sheep#" + member);
            return;
        }
        AsyncGuard.run(server, "Sheep#" + member, () -> change.accept(view));
    }

    @Override
    public org.bukkit.DyeColor getColor() {
        return view() == null
                ? org.bukkit.DyeColor.WHITE
                : view().color()
                        .map(name ->
                                org.bukkit.DyeColor.valueOf(
                                        name.toUpperCase(java.util.Locale.ROOT)))
                        .orElse(org.bukkit.DyeColor.WHITE);
    }

    @Override
    public void setColor(org.bukkit.DyeColor color) {
        String name = color.name().toLowerCase(java.util.Locale.ROOT);
        write("setColor", view -> view.setColor(name));
    }

    @Override
    public void setSheared(boolean sheared) {
        write("setSheared", view -> view.setSheared(sheared));
    }

    @Override
    public boolean isSheared() {
        return view() != null && view().sheared();
    }

    /** As {@code Sheep#readyForShearing}. */
    @Override
    public boolean readyToBeSheared() {
        return !isDead() && !isSheared() && isAdult();
    }
}
