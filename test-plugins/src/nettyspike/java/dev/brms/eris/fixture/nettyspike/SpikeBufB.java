// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.nettyspike;

import io.netty.buffer.ByteBuf;
import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;

/**
 * A subclass of a game class that the jar ships as a data file ({@code SpikeBufB.bin}, renamed at
 * packaging), so the plugin loader cannot find it by name: the spike defines it at run time the way
 * a runtime code generator does.
 */
public final class SpikeBufB extends FriendlyByteBuf implements Supplier<String> {

    public SpikeBufB(ByteBuf source) {
        super(source);
    }

    @Override
    public String get() {
        return "SpikeBufB:" + readableBytes();
    }
}
