// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/**
 * Stand-in for a mod that registers a payload with NeoForge (ADR-037 D2 core): plugin messaging
 * must leave its channel to NeoForge. Part of the GameTest source set only; it never ships.
 */
@EventBusSubscriber(modid = ErisPlatform.MOD_ID)
public final class TestModPayloads {

    /** The channel the test mod owns. */
    public static final String CHANNEL = "eris_testmod:payload";

    /** The payload of the test mod. */
    public record Ping(int value) implements CustomPacketPayload {
        static final Type<Ping> TYPE = new Type<>(ResourceLocation.parse(CHANNEL));
        static final StreamCodec<FriendlyByteBuf, Ping> CODEC =
                StreamCodec.of(
                        (buf, ping) -> buf.writeInt(ping.value), buf -> new Ping(buf.readInt()));

        @Override
        public Type<Ping> type() {
            return TYPE;
        }
    }

    private TestModPayloads() {}

    @SubscribeEvent
    public static void onRegister(RegisterPayloadHandlersEvent event) {
        event.registrar("1").optional().playToServer(Ping.TYPE, Ping.CODEC, (ping, context) -> {});
    }
}
