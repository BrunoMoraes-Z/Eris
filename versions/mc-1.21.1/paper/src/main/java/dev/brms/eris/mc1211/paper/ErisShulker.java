// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedShulker;

/** A shulker (ADR-071 W2), over its bridge view: a neutral answer when there is none. */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "cast"})
public class ErisShulker extends UnsupportedShulker {

    private final ErisServer server;

    public ErisShulker(ErisServer server, LivingEntityBridge bridge) {
        super(server, bridge);
        this.server = server;
    }

    private dev.brms.eris.bridge.ShulkerBridge view() {
        return ((dev.brms.eris.bridge.LivingEntityBridge) entityBridge()).shulker().orElse(null);
    }

    private void write(
            String member, java.util.function.Consumer<dev.brms.eris.bridge.ShulkerBridge> change) {
        dev.brms.eris.bridge.ShulkerBridge view = view();
        if (view == null) {
            server.objects().ignoreWrite("Shulker#" + member);
            return;
        }
        AsyncGuard.run(server, "Shulker#" + member, () -> change.accept(view));
    }

    /** Null for a shulker without dye, as Paper. */
    @Override
    public org.bukkit.DyeColor getColor() {
        return view() == null
                ? null
                : view().color()
                        .map(name ->
                                org.bukkit.DyeColor.valueOf(
                                        name.toUpperCase(java.util.Locale.ROOT)))
                        .orElse(null);
    }

    @Override
    public void setColor(org.bukkit.DyeColor color) {
        String name = color == null ? null : color.name().toLowerCase(java.util.Locale.ROOT);
        write("setColor", view -> view.setColor(name));
    }

    @Override
    public float getPeek() {
        return view() == null ? 0.0F : view().peek() / 100.0F;
    }

    /** As {@code CraftShulker}. */
    @Override
    public void setPeek(float peek) {
        com.google.common.base.Preconditions.checkArgument(
                peek >= 0 && peek <= 1, "value needs to be in between or equal to 0 and 1");
        write("setPeek", view -> view.setPeek((int) (peek * 100.0F)));
    }

    @Override
    public org.bukkit.block.BlockFace getAttachedFace() {
        return view() == null
                ? org.bukkit.block.BlockFace.DOWN
                : org.bukkit.block.BlockFace.valueOf(view().attachedFace().name());
    }

    @Override
    public void setAttachedFace(org.bukkit.block.BlockFace face) {
        dev.brms.eris.bridge.BlockSide side = dev.brms.eris.bridge.BlockSide.valueOf(face.name());
        write("setAttachedFace", view -> view.setAttachedFace(side));
    }
}
