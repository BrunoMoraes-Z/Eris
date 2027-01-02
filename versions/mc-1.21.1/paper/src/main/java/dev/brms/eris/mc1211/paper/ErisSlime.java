// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedSlime;

/** A slime (ADR-071 W2), over its bridge view: a neutral answer when there is none. */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "cast"})
public class ErisSlime extends UnsupportedSlime {

    private final ErisServer server;

    public ErisSlime(ErisServer server, LivingEntityBridge bridge) {
        super(server, bridge);
        this.server = server;
    }

    private dev.brms.eris.bridge.SlimeBridge view() {
        return ((dev.brms.eris.bridge.LivingEntityBridge) entityBridge()).slime().orElse(null);
    }

    private void write(
            String member, java.util.function.Consumer<dev.brms.eris.bridge.SlimeBridge> change) {
        dev.brms.eris.bridge.SlimeBridge view = view();
        if (view == null) {
            server.objects().ignoreWrite("Slime#" + member);
            return;
        }
        AsyncGuard.run(server, "Slime#" + member, () -> change.accept(view));
    }

    /** Positive, also once the slime is gone: plugins divide by it. */
    @Override
    public int getSize() {
        return view() == null ? 1 : Math.max(1, view().size());
    }

    @Override
    public boolean canWander() {
        return view() == null || view().canWander();
    }

    @Override
    public void setSize(int size) {
        write("setSize", view -> view.setSize(size));
    }

    @Override
    public void setWander(boolean wander) {
        write("setWander", view -> view.setWander(wander));
    }
}
