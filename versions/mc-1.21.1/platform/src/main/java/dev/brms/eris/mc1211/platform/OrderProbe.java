// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.BlockUtil;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * Counters of the two test-only probe Mixins that stand in for another mod injecting at the head of
 * {@code AbstractContainerMenu#clicked} and {@code
 * ServerGamePacketListenerImpl#handleSetCarriedItem} with the default priority. They are applied
 * only when the system property {@code eris.test.mixinProbe} is true (the GameTest run), never in
 * production.
 */
public final class OrderProbe {

    /** Times the probe at the head of {@code clicked} ran. */
    public static final AtomicInteger MENU = new AtomicInteger();

    /** Times the probe at the head of {@code handleSetCarriedItem} ran. */
    public static final AtomicInteger HELD = new AtomicInteger();

    /** Times the probe at the return of the two block entity save methods ran (ADR-019). */
    public static final AtomicInteger BLOCK_SAVE = new AtomicInteger();

    /**
     * Enter and exit marks of the probe wrappers on {@code teleport(DDDFFSet)} and {@code
     * ServerPlayer#changeDimension}, in call order. A test that subscribes a plugin hook appends
     * its own mark, so one run shows how the Eris gate nests against mod wrappers of a lower and a
     * higher Mixin priority (ADR-030).
     */
    public static final List<String> TRACE = new CopyOnWriteArrayList<>();

    /**
     * Codecs the two {@code NetworkRegistry#getCodec} probes answer with at its "No registration"
     * point, as Forgified Fabric API does with its own type registry (ADR-037 amendment B). The
     * path of the id picks the probe: {@code high...} or {@code low...}. Empty outside the
     * GameTests.
     */
    public static final Map<ResourceLocation, StreamCodec<FriendlyByteBuf, CustomPacketPayload>>
            PAYLOAD_CODECS = new ConcurrentHashMap<>();

    /**
     * What the probe wrapper of the nether portal builder call answers instead of the game, as FTB
     * Chunks may (ADR-064); null outside its one test.
     */
    public static volatile Optional<BlockUtil.FoundRectangle> PORTAL_ANSWER;

    /** Turns the fire spread probes' recording on (ADR-039); off outside their one test. */
    public static volatile boolean FIRE_ARMED;

    /**
     * Turns the fluid and bucket value probes on (ADR-039): they record what they receive and try
     * to answer "go on"; off outside their one test.
     */
    public static volatile boolean FLUID_ARMED;

    /**
     * Turns the Cataclysm-shaped wrapper of the food heals on (ADR-043); it then scales the amount
     * by {@link #HEAL_FACTOR} or, with {@link #HEAL_SWALLOW}, drops the heal.
     */
    public static volatile boolean HEAL_ARMED;

    public static volatile boolean HEAL_SWALLOW;

    public static volatile float HEAL_FACTOR = 1;

    /**
     * Turns on the probes that refuse a placement around the game's check, as a mod might (ADR-071
     * B6); off outside their one test.
     */
    public static volatile boolean PLACE_REFUSED;

    private OrderProbe() {}
}
