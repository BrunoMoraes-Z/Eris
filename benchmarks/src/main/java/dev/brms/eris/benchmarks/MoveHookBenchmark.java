// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.benchmarks;

import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.MoveThreshold;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.bridge.PlayerMove;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.bridge.Subscription;
import java.lang.reflect.Proxy;
import java.util.concurrent.TimeUnit;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.CompilerControl;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.TearDown;

/**
 * The cost of the ADR-030 movement hook against its budget table (ADR-030, "Performance budget").
 *
 * <p>The {@code benchmarks} module imports no Minecraft, so the Mixin is replicated with the same
 * shape the Mixin processor generates, checked against the exported {@code
 * ServerGamePacketListenerImpl} of 21.1.268: a host method that builds a {@code CallbackInfo}
 * before calling a tiny shell, which reads a volatile switch and returns. {@link CallbackInfo} is a
 * field-for-field copy of the Mixin class (name, cancellable, cancelled; 24 B). What this proves is
 * that the <em>shape</em> is free once C2 compiles it; it cannot prove that C2's escape analysis
 * also succeeds inside the real, huge {@code handleMovePlayer}, which the platform GameTest {@code
 * NoPluginAllocationGameTests} measures in place.
 *
 * <p>Each pair of methods is a baseline (the host without the injection) and the injected host; the
 * hook cost is the difference. The cases of the budget table:
 *
 * <ul>
 *   <li>{@link #baselineMove} / {@link #inactiveMove}: no plugin, one volatile read (3 ns, 0 B/op).
 *   <li>{@link #belowThreshold}: subscriber present, packet below the threshold (15 ns, 0 B/op).
 *   <li>{@link #aboveThreshold}: above the threshold, one no-op handler (300 ns, 200 B/op).
 *   <li>{@link #baselineTeleport} / {@link #inactiveTeleport}: the teleport gate with no plugin (3
 *       ns, 0 B/op).
 * </ul>
 *
 * The allocation gate runs everything except {@link #aboveThreshold}, which allocates by design.
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
public class MoveHookBenchmark {

    private static final int RING = 1024;
    private static final int MASK = RING - 1;

    /** Mirrors {@code PlatformHooks.Hook}: a volatile flag behind {@code active()}. */
    static final class Switch {
        private volatile boolean active;

        boolean active() {
            return active;
        }

        void set(boolean value) {
            active = value;
        }
    }

    /**
     * Field-for-field copy of {@code org.spongepowered.asm.mixin.injection.callback.CallbackInfo}.
     */
    static final class CallbackInfo {
        private final String name;
        private final boolean cancellable;
        private boolean cancelled;

        CallbackInfo(String name, boolean cancellable) {
            this.name = name;
            this.cancellable = cancellable;
        }

        boolean isCancelled() {
            return cancelled;
        }

        void cancel() {
            if (!cancellable) {
                throw new IllegalStateException("The call " + name + " is not cancellable.");
            }
            cancelled = true;
        }
    }

    /** The shape of MixinExtras' {@code Operation}: the original method as an object. */
    interface Operation {
        void call(double x, double y, double z, float yaw, float pitch, Object relative);
    }

    private final Switch off = new Switch();
    private final Switch on = new Switch();

    private final double[] hostX = new double[RING];
    private final double[] hostY = new double[RING];
    private final double[] hostZ = new double[RING];
    // Positions that stay inside the threshold of the seeded position, and positions that always
    // leave it (they alternate between two points a block apart).
    private final double[] nearX = new double[RING];
    private final double[] farX = new double[RING];

    private SimpleHookPoint<PlayerMove> hook;
    private Subscription subscription;
    private PlayerBridge player;
    private int counter;
    private PlayerMove escaped;
    private int sink;

    // The Mixin's last-reported position (Paper's lastPosX, ...), seeded.
    private double lastX;
    private double lastY = 64.0;
    private double lastZ;
    private float lastYaw;
    private float lastPitch;
    private boolean seeded = true;
    private int generation = 1;
    private int seededGeneration = 1;
    private Object level = new Object();
    private Object seededLevel = level;

    private int next;
    private double teleportState;

    @Setup
    public void setUp() {
        for (int i = 0; i < RING; i++) {
            hostX[i] = i * 0.37;
            hostY[i] = 64.0 + (i & 7);
            hostZ[i] = i * 0.11;
            nearX[i] = 0.001 * (i & 3);
            farX[i] = (i & 1) == 0 ? 0.0 : 1.0;
        }
        player =
                (PlayerBridge)
                        Proxy.newProxyInstance(
                                PlayerBridge.class.getClassLoader(),
                                new Class<?>[] {PlayerBridge.class},
                                (proxy, method, args) -> {
                                    throw new UnsupportedOperationException(method.getName());
                                });
        hook = new SimpleHookPoint<>("bench.move", System.getLogger("bench"));
        // One subscriber that reads nothing and cancels nothing. It stores the payload, so the
        // payload escapes as it does in the binding (which hands it to the event bus); without
        // this, C2 would delete the allocation and the number would be a lie.
        subscription =
                hook.subscribe(move -> {
                    escaped = move;
                    counter++;
                });
        on.set(true);
        off.set(false);
    }

    @TearDown
    public void tearDown() {
        subscription.close();
    }

    // ---- the host method: stands for handleMovePlayer's work before and after the injection ----

    private double before(int i) {
        return hostX[i & MASK] * 0.5 + hostY[i & MASK] - hostZ[i & MASK];
    }

    private double after(int i) {
        return hostZ[i & MASK] * 0.25 + hostX[(i + 1) & MASK];
    }

    /** No injection: the baseline of {@link #inactiveMove}. */
    @Benchmark
    public double baselineMove() {
        int i = next++;
        return before(i) + after(i);
    }

    /** The generated code of the {@code @Inject}: build the CallbackInfo, call the shell, test. */
    @Benchmark
    public double inactiveMove() {
        int i = next++;
        double a = before(i);
        CallbackInfo ci = new CallbackInfo("handleMovePlayer", true);
        shell(off, 0.0, ci);
        if (ci.isCancelled()) {
            return a;
        }
        return a + after(i);
    }

    /** Hook on, subscriber present, every packet inside the threshold: nothing fires. */
    @Benchmark
    public double belowThreshold() {
        int i = next++;
        double a = before(i);
        CallbackInfo ci = new CallbackInfo("handleMovePlayer", true);
        shell(on, nearX[i & MASK], ci);
        if (ci.isCancelled()) {
            return a;
        }
        return a + after(i);
    }

    /** Hook on, every packet leaves the threshold: records, payload, one no-op handler. */
    @Benchmark
    public double aboveThreshold() {
        int i = next++;
        double a = before(i);
        CallbackInfo ci = new CallbackInfo("handleMovePlayer", true);
        shell(on, farX[i & MASK], ci);
        if (ci.isCancelled()) {
            return a;
        }
        return a + after(i);
    }

    /** The shell of the {@code @Inject} handler: switch off, return; otherwise the slow path. */
    private void shell(Switch gate, double x, CallbackInfo ci) {
        if (!gate.active()) {
            return;
        }
        if (slow(x)) {
            ci.cancel();
        }
    }

    /** The slow path of {@code ServerGamePacketListenerImplMoveMixin#eris$moveSlow}, primitives. */
    // The real slow path is 349 bytes and never inlined; DONT_INLINE keeps that in the JMH run.
    // It must not receive the CallbackInfo: a call that takes it makes it escape on every call
    // (24 B, seen in the unit-test JVM and in the real Mixin before this was fixed).
    @CompilerControl(CompilerControl.Mode.DONT_INLINE)
    private boolean slow(double x) {
        double y = 64.0;
        double z = 0.0;
        float yaw = 0.0f;
        float pitch = 0.0f;
        if (!seeded || seededGeneration != generation || seededLevel != level) {
            seed(x, y, z, yaw, pitch);
            return false;
        }
        if (!MoveThreshold.exceeds(lastX, lastY, lastZ, lastYaw, lastPitch, x, y, z, yaw, pitch)) {
            return false;
        }
        double fromX = lastX;
        seed(x, y, z, yaw, pitch);
        // MoveSupport.Handler#move: the two records and the payload, fired to the hook point.
        PlayerMove move =
                new PlayerMove(
                        player,
                        new LocationRecord("minecraft:overworld", fromX, lastY, lastZ, 0f, 0f),
                        new LocationRecord("minecraft:overworld", x, y, z, yaw, pitch));
        hook.fire(move);
        return move.cancelled();
    }

    private void seed(double x, double y, double z, float yaw, float pitch) {
        lastX = x;
        lastY = y;
        lastZ = z;
        lastYaw = yaw;
        lastPitch = pitch;
        seeded = true;
        seededGeneration = generation;
        seededLevel = level;
    }

    // ---- the teleport gate (G1): a @WrapMethod around ServerGamePacketListenerImpl#teleport ----

    private void teleportOriginal(
            double x, double y, double z, float yaw, float pitch, Object relative) {
        teleportState += x + y + z + yaw + pitch;
    }

    /** The unwrapped method, the baseline of {@link #inactiveTeleport}. */
    @Benchmark
    public double baselineTeleport() {
        int i = next++;
        teleportOriginal(hostX[i & MASK], hostY[i & MASK], hostZ[i & MASK], 0f, 0f, null);
        return teleportState;
    }

    /**
     * The wrapped method as MixinExtras builds it: the target forwards to the handler with an
     * {@code Operation} that captures the arguments, and the handler calls it back when the gate is
     * off.
     */
    @Benchmark
    public double inactiveTeleport() {
        int i = next++;
        double x = hostX[i & MASK];
        double y = hostY[i & MASK];
        double z = hostZ[i & MASK];
        Operation original =
                (ox, oy, oz, oyaw, opitch, orel) ->
                        teleportOriginal(ox, oy, oz, oyaw, opitch, orel);
        gateTeleport(x, y, z, 0f, 0f, null, original);
        return teleportState;
    }

    private void gateTeleport(
            double x,
            double y,
            double z,
            float yaw,
            float pitch,
            Object relative,
            Operation original) {
        if (!off.active()) {
            original.call(x, y, z, yaw, pitch, relative);
            return;
        }
        // Gate on (not exercised here): a plugin decides.
        sink++;
    }
}
