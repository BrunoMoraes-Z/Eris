// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.messaging;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * A plugin message (ADR-037): a custom payload that keeps its bytes, which NeoForge's {@code
 * DiscardedPayload} does not. It is never registered with NeoForge. It carries everything its
 * encoder needs: {@code CustomPayloadCodecMixin} writes it by class, whatever the channel registry
 * says and even after the plugin bridge closed.
 */
public final class ErisRawPayload implements CustomPacketPayload {

    private final ResourceLocation id;
    private final Type<ErisRawPayload> type;
    private final byte[] data;

    /**
     * @param data the payload bytes; {@code null} marks a message over the size limit, whose bytes
     *     were skipped
     */
    ErisRawPayload(ResourceLocation id, byte[] data) {
        this.id = id;
        this.type = new Type<>(id);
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
     * Writes the id and the bytes, as NeoForge's own codec lays a custom payload out. A payload
     * whose bytes were skipped cannot be written: it fails loudly instead of writing 0 bytes.
     */
    public void write(FriendlyByteBuf buf) {
        if (data == null) {
            throw new IllegalStateException(
                    "The plugin message on " + id + " was over the size limit and has no bytes");
        }
        buf.writeResourceLocation(id);
        buf.writeBytes(data);
    }

    /**
     * The codec of one channel nobody else serves, in place of NeoForge's discard codec. Decoding
     * never throws: a payload over the limit is skipped and returned without data (a decode
     * exception would disconnect the player; ADR-037 decision 4). Only decoding is Eris's: {@link
     * ErisRawPayload} is written before the codec lookup, so whatever reaches {@code encode} is a
     * foreign payload and goes to the replaced codec, which fails as on official NeoForge.
     */
    static final class Codec implements StreamCodec<FriendlyByteBuf, CustomPacketPayload> {

        private final ResourceLocation id;
        private final int limit;
        private final StreamCodec<FriendlyByteBuf, CustomPacketPayload> replaced;

        Codec(
                ResourceLocation id,
                int limit,
                StreamCodec<FriendlyByteBuf, CustomPacketPayload> replaced) {
            this.id = id;
            this.limit = limit;
            this.replaced = replaced;
        }

        @Override
        public CustomPacketPayload decode(FriendlyByteBuf buf) {
            int size = buf.readableBytes();
            if (size > limit) {
                buf.skipBytes(size);
                return new ErisRawPayload(id, null);
            }
            byte[] data = new byte[size];
            buf.readBytes(data);
            return new ErisRawPayload(id, data);
        }

        @Override
        public void encode(FriendlyByteBuf buf, CustomPacketPayload payload) {
            replaced.encode(buf, payload);
        }
    }
}
