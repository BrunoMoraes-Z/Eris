// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.messaging;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * A plugin message (ADR-037): a custom payload that keeps its bytes, which NeoForge's {@code
 * DiscardedPayload} does not. It is never registered with NeoForge. {@link PluginChannels} hands
 * its codec to {@code NetworkRegistry#getCodec} only for a channel that NeoForge has no
 * registration for, in the PLAY phase.
 */
public final class ErisRawPayload implements CustomPacketPayload {

    private final ResourceLocation id;
    private final Type<ErisRawPayload> type;
    private final byte[] data;

    /**
     * @param data the payload bytes; {@code null} marks an inbound message over the size limit,
     *     whose bytes were skipped
     */
    ErisRawPayload(ResourceLocation id, Type<ErisRawPayload> type, byte[] data) {
        this.id = id;
        this.type = type;
        this.data = data;
    }

    public ResourceLocation id() {
        return id;
    }

    /** The payload bytes, shared and not to be modified; {@code null} when oversized. */
    public byte[] data() {
        return data;
    }

    @Override
    public Type<ErisRawPayload> type() {
        return type;
    }

    /**
     * The codec of one channel. Decoding never throws: a payload over {@link
     * PluginChannels#MAX_INBOUND} is skipped and returned without data (a decode exception would
     * disconnect the player; ADR-037 decision 4). Encoding writes the bytes of an {@link
     * ErisRawPayload} and nothing for any other payload, which is what {@code DiscardedPayload}'s
     * codec does for them.
     */
    static final class Codec implements StreamCodec<FriendlyByteBuf, CustomPacketPayload> {

        private final ResourceLocation id;
        private final Type<ErisRawPayload> type;

        Codec(ResourceLocation id) {
            this.id = id;
            this.type = new Type<>(id);
        }

        ErisRawPayload create(byte[] data) {
            return new ErisRawPayload(id, type, data);
        }

        @Override
        public CustomPacketPayload decode(FriendlyByteBuf buf) {
            int size = buf.readableBytes();
            if (size > PluginChannels.MAX_INBOUND) {
                buf.skipBytes(size);
                return new ErisRawPayload(id, type, null);
            }
            byte[] data = new byte[size];
            buf.readBytes(data);
            return new ErisRawPayload(id, type, data);
        }

        @Override
        public void encode(FriendlyByteBuf buf, CustomPacketPayload payload) {
            if (payload instanceof ErisRawPayload raw && raw.data != null) {
                buf.writeBytes(raw.data);
            }
        }
    }
}
