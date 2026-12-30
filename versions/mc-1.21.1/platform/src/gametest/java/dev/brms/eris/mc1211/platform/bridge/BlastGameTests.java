// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.CombatHooks;
import dev.brms.eris.bridge.ExplosionPrime;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.Knockback;
import dev.brms.eris.bridge.PlayerVelocity;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.bridge.Vec3d;
import dev.brms.eris.mc1211.platform.BlastMixinSupport;
import dev.brms.eris.mc1211.platform.EffectMixinSupport;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.MixinAudit;
import dev.brms.eris.mc1211.platform.PluginService;
import io.netty.channel.embedded.EmbeddedChannel;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.server.level.ServerEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.monster.hoglin.Hoglin;
import net.minecraft.world.entity.monster.hoglin.HoglinBase;
import net.minecraft.world.entity.projectile.FireworkRocketEntity;
import net.minecraft.world.entity.projectile.LargeFireball;
import net.minecraft.world.entity.projectile.WitherSkull;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.entity.vehicle.MinecartTNT;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.FireworkExplosion;
import net.minecraft.world.item.component.Fireworks;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingKnockBackEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The explosion prime, firework, knockback and velocity hooks of ADR-071 track B3. Every test
 * subscribes and closes its listeners in the same tick. Explosions of the game's entities are
 * refused at NeoForge's own start event after their radius is read, as a mod would, so no test digs
 * into another.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings("try") // a subscription is held open, not called
public final class BlastGameTests {

    private static final String BATCH = "eris_blast";

    private BlastGameTests() {}

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    private static CombatHooks hooks(GameTestHelper helper) {
        ErisGameBridge bridge = PluginService.bridge();
        if (bridge == null) {
            helper.fail("The plugin service has no live bridge");
        }
        return bridge.entityHooks().combat();
    }

    private static BlockPos room(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos centre = helper.absolutePos(new BlockPos(3, 3, 3));
        for (BlockPos pos :
                BlockPos.betweenClosed(centre.offset(-3, -2, -3), centre.offset(3, 3, 3))) {
            level.setBlock(
                    pos,
                    pos.getY() == centre.getY() - 1
                            ? Blocks.STONE.defaultBlockState()
                            : Blocks.AIR.defaultBlockState(),
                    2 | 16);
        }
        return centre;
    }

    private static <T extends Entity> T spawn(
            GameTestHelper helper, EntityType<T> type, BlockPos at) {
        T entity = type.create(helper.getLevel());
        entity.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0, 0);
        if (entity instanceof Mob mob) {
            mob.setPersistenceRequired();
        }
        helper.getLevel().addFreshEntity(entity);
        return entity;
    }

    /** Runs {@code body} while every explosion is read and refused, as a mod would. */
    private static List<Float> explosions(Runnable body) {
        List<Float> radii = new ArrayList<>();
        Consumer<ExplosionEvent.Start> veto =
                event -> {
                    radii.add(event.getExplosion().radius());
                    event.setCanceled(true);
                };
        NeoForge.EVENT_BUS.addListener(
                EventPriority.NORMAL, false, ExplosionEvent.Start.class, veto);
        try {
            body.run();
        } finally {
            NeoForge.EVENT_BUS.unregister(veto);
        }
        return radii;
    }

    // --- the Mixins and the switches ---------------------------------------------------------

    @GameTest(template = "empty", batch = BATCH)
    public static void theBlastMixinsApplied(GameTestHelper helper) throws ClassNotFoundException {
        // Loaded on first use, which may be after this test.
        for (Class<?> target :
                List.of(
                        net.minecraft.world.entity.ai.behavior.RamTarget.class,
                        net.minecraft.world.entity.ai.behavior.warden.SonicBoom.class,
                        net.minecraft.world.entity.monster.Ravager.class,
                        net.minecraft.world.entity.boss.enderdragon.EnderDragon.class,
                        HoglinBase.class)) {
            Class.forName(target.getName(), true, target.getClassLoader());
        }
        for (String mixin :
                List.of(
                        "CreeperBlastMixin",
                        "PrimedTntBlastMixin",
                        "MinecartTntBlastMixin",
                        "LargeFireballBlastMixin",
                        "WitherSkullBlastMixin",
                        "WitherBossBlastMixin",
                        "EndCrystalMixin",
                        "FireworkExplodeMixin",
                        "LivingKnockbackMixin",
                        "MobKnockbackMixin",
                        "RamTargetKnockbackMixin",
                        "AbstractArrowPushMixin",
                        "EnderDragonPushMixin",
                        "HoglinPushMixin",
                        "RavagerPushMixin",
                        "SonicBoomPushMixin",
                        "PlayerAttackPushMixin",
                        "ExplosionKnockbackMixin",
                        "ServerEntityVelocityMixin")) {
            require(helper, MixinAudit.isApplied(mixin), mixin + " was not applied");
        }
        helper.succeed();
    }

    private static List<Boolean> switches() {
        return List.of(
                BlastMixinSupport.prime() != null,
                BlastMixinSupport.firework() != null,
                BlastMixinSupport.push() != null,
                BlastMixinSupport.velocity() != null);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void eachBlastSiteIsSwitchedOnOnlyByItsOwnListeners(GameTestHelper helper) {
        CombatHooks hooks = hooks(helper);
        require(helper, switches().equals(List.of(false, false, false, false)), "idle");
        try (Subscription a = hooks.explosionPrime().subscribe(e -> {})) {
            require(helper, switches().equals(List.of(true, false, false, false)), "prime");
        }
        try (Subscription b = hooks.fireworkExplode().subscribe(e -> {})) {
            require(helper, switches().equals(List.of(false, true, false, false)), "firework");
        }
        try (Subscription c = hooks.knockback().subscribe(e -> {})) {
            require(helper, switches().equals(List.of(false, false, true, false)), "knockback");
        }
        try (Subscription d = hooks.velocity().subscribe(e -> {})) {
            require(helper, switches().equals(List.of(false, false, false, true)), "velocity");
        }
        require(helper, switches().equals(List.of(false, false, false, false)), "after");
        helper.succeed();
    }

    /**
     * One object serves the combat hooks of tracks B2 and B3. A hook it leaves out answers {@code
     * HookPoint.none()}, which takes no subscriber, so every one of the interface is tried but the
     * two of later tracks.
     */
    @GameTest(template = "empty", batch = BATCH)
    public static void noCombatHookOfEitherTrackIsLeftSilent(GameTestHelper helper)
            throws ReflectiveOperationException {
        CombatHooks hooks = hooks(helper);
        Set<String> later = Set.of("resurrect", "bodyArrows");
        int tried = 0;
        for (Method method : CombatHooks.class.getMethods()) {
            if (Modifier.isStatic(method.getModifiers()) || later.contains(method.getName())) {
                continue;
            }
            HookPoint<?> hook = (HookPoint<?>) method.invoke(hooks);
            try (Subscription s = hook.subscribe(e -> {})) {
                require(helper, hook.hasSubscribers(), method.getName() + " is left silent");
                boolean on =
                        switch (method.getName()) {
                            case "effect", "cloudApply" -> EffectMixinSupport.handler() != null;
                            default -> switches().contains(true);
                        };
                require(helper, on, method.getName() + " switches no Mixin on");
            }
            tried++;
        }
        require(helper, tried == 6, "hooks tried: " + tried);
        helper.succeed();
    }

    // --- primes ------------------------------------------------------------------------------

    private static final class Primes implements Consumer<ExplosionPrime> {
        private final List<ExplosionPrime> seen = new ArrayList<>();
        private final List<Float> radii = new ArrayList<>();
        private boolean cancel;
        private float radius = -1;

        @Override
        public void accept(ExplosionPrime prime) {
            seen.add(prime);
            radii.add(prime.radius());
            prime.cancelled(cancel);
            if (radius >= 0) {
                prime.radius(radius);
            }
        }
    }

    private static Creeper creeper(GameTestHelper helper, BlockPos at) {
        Creeper creeper = spawn(helper, EntityType.CREEPER, at);
        creeper.setNoAi(true);
        creeper.ignite();
        return creeper;
    }

    private static void tick(Entity entity, int times) {
        for (int i = 0; i < times && !entity.isRemoved(); i++) {
            entity.tick();
        }
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aCreeperIsAskedBeforeItDies(GameTestHelper helper) {
        BlockPos at = room(helper);
        Primes primes = new Primes();
        try (Subscription s = hooks(helper).explosionPrime().subscribe(primes)) {
            Creeper kept = creeper(helper, at);
            primes.cancel = true;
            List<Float> none = explosions(() -> tick(kept, 31));
            require(helper, primes.seen.size() == 1 && none.isEmpty(), "asked " + primes.seen);
            require(helper, kept.isAlive() && !kept.isIgnited(), "a refused creeper stays, calm");
            kept.discard();

            primes.cancel = false;
            primes.radius = 1.5f;
            Creeper edited = creeper(helper, at);
            List<Float> radii = explosions(() -> tick(edited, 31));
            require(helper, radii.equals(List.of(1.5f)), "the edited radius: " + radii);
            require(helper, primes.radii.equals(List.of(3f, 3f)), "the game's: " + primes.radii);
            require(helper, edited.isRemoved(), "it died of its explosion");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void primedTntIsAskedBeforeItIsRemoved(GameTestHelper helper) {
        BlockPos at = room(helper);
        Primes primes = new Primes();
        try (Subscription s = hooks(helper).explosionPrime().subscribe(primes)) {
            PrimedTnt kept = spawn(helper, EntityType.TNT, at);
            kept.setFuse(1);
            primes.cancel = true;
            List<Float> none = explosions(kept::tick);
            require(helper, none.isEmpty() && kept.isRemoved(), "refused: removed, no blast");

            primes.cancel = false;
            primes.radius = 1f;
            PrimedTnt edited = spawn(helper, EntityType.TNT, at);
            edited.setFuse(1);
            List<Float> radii = explosions(edited::tick);
            require(helper, radii.equals(List.of(1f)), "the edited radius: " + radii);
            require(helper, primes.radii.equals(List.of(4f, 4f)), "once each: " + primes.radii);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aRefusedCartStaysUnprimed(GameTestHelper helper) {
        BlockPos at = room(helper);
        Primes primes = new Primes();
        try (Subscription s = hooks(helper).explosionPrime().subscribe(primes)) {
            MinecartTNT cart = spawn(helper, EntityType.TNT_MINECART, at);
            primes.cancel = true;
            List<Float> none =
                    explosions(() ->
                            cart.causeFallDamage(10, 1, helper.getLevel().damageSources().fall()));
            require(helper, primes.seen.size() == 1 && none.isEmpty(), "refused");
            require(helper, !cart.isRemoved() && cart.getFuse() == -1, "stays, not primed");
            primes.cancel = false;
            primes.radius = 0.5f;
            List<Float> radii =
                    explosions(() ->
                            cart.causeFallDamage(10, 1, helper.getLevel().damageSources().fall()));
            require(helper, radii.equals(List.of(0.5f)), "the edited radius: " + radii);
            require(helper, cart.isRemoved(), "exploded");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aRefusedCrystalStaysAndAnExplodedOneAsksNobody(GameTestHelper helper) {
        BlockPos at = room(helper);
        ServerLevel level = helper.getLevel();
        Primes primes = new Primes();
        try (Subscription s = hooks(helper).explosionPrime().subscribe(primes)) {
            EndCrystal crystal = spawn(helper, EntityType.END_CRYSTAL, at);
            primes.cancel = true;
            boolean[] hurt = new boolean[1];
            List<Float> none =
                    explosions(() -> hurt[0] = crystal.hurt(level.damageSources().generic(), 1));
            require(helper, !hurt[0] && !crystal.isRemoved() && none.isEmpty(), "refused");
            require(helper, primes.radii.equals(List.of(6f)), "asked: " + primes.radii);

            crystal.hurt(level.damageSources().explosion(null, null), 1);
            require(helper, crystal.isRemoved() && primes.seen.size() == 1, "no prime");

            primes.cancel = false;
            primes.radius = 1f;
            EndCrystal edited = spawn(helper, EntityType.END_CRYSTAL, at);
            List<Float> radii = explosions(() -> edited.hurt(level.damageSources().generic(), 1));
            require(helper, radii.equals(List.of(1f)) && edited.isRemoved(), "edited " + radii);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void fireballsAndSkullsAreRemovedWhetherOrNotTheyExplode(GameTestHelper helper) {
        BlockPos at = room(helper);
        ServerLevel level = helper.getLevel();
        level.setBlock(at.east(2), Blocks.OBSIDIAN.defaultBlockState(), 2 | 16);
        Primes primes = new Primes();
        try (Subscription s = hooks(helper).explosionPrime().subscribe(primes)) {
            for (boolean cancel : new boolean[] {true, false}) {
                primes.cancel = cancel;
                LargeFireball ball = EntityType.FIREBALL.create(level);
                WitherSkull skull = EntityType.WITHER_SKULL.create(level);
                for (var shot : List.of(ball, skull)) {
                    shot.moveTo(at.getX() + 1.2, at.getY() + 0.2, at.getZ() + 0.5, 0, 0);
                    shot.setDeltaMovement(1, 0, 0);
                    level.addFreshEntity(shot);
                    List<Float> radii = explosions(() -> tick(shot, 3));
                    require(helper, shot.isRemoved(), "removed " + shot);
                    require(helper, radii.isEmpty() == cancel, shot + " radii " + radii);
                }
            }
            require(helper, primes.radii.equals(List.of(1f, 1f, 1f, 1f)), "" + primes.radii);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aChargedWitherIsAskedOnce(GameTestHelper helper) {
        BlockPos at = room(helper);
        Primes primes = new Primes();
        try (Subscription s = hooks(helper).explosionPrime().subscribe(primes)) {
            for (boolean cancel : new boolean[] {true, false}) {
                primes.cancel = cancel;
                WitherBoss wither = spawn(helper, EntityType.WITHER, at);
                wither.setInvulnerableTicks(1);
                List<Float> radii = explosions(wither::aiStep);
                require(helper, radii.isEmpty() == cancel, "radii " + radii);
                require(helper, wither.getInvulnerableTicks() == 0, "the charge finished");
                wither.discard();
            }
            require(helper, primes.radii.equals(List.of(7f, 7f)), "" + primes.radii);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void anExplosionNoEntityStartedRaisesNoPrime(GameTestHelper helper) {
        BlockPos at = room(helper);
        Primes primes = new Primes();
        try (Subscription s = hooks(helper).explosionPrime().subscribe(primes)) {
            List<Float> radii =
                    explosions(() ->
                            helper.getLevel()
                                    .explode(
                                            null,
                                            at.getX(),
                                            at.getY(),
                                            at.getZ(),
                                            2f,
                                            Level.ExplosionInteraction.TNT));
            require(helper, radii.equals(List.of(2f)) && primes.seen.isEmpty(), "" + primes.seen);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aRefusedFireworkFliesOnAndIsAskedAgain(GameTestHelper helper) {
        BlockPos at = room(helper);
        ServerLevel level = helper.getLevel();
        ItemStack stack = new ItemStack(Items.FIREWORK_ROCKET);
        stack.set(DataComponents.FIREWORKS, new Fireworks(0, List.of(FireworkExplosion.DEFAULT)));
        FireworkRocketEntity rocket =
                new FireworkRocketEntity(
                        level, at.getX() + 0.5, at.getY() + 0.5, at.getZ() + 0.5, stack);
        level.addFreshEntity(rocket);
        List<Entity> asked = new ArrayList<>();
        boolean[] refuse = {true};
        try (Subscription s =
                hooks(helper)
                        .fireworkExplode()
                        .subscribe(e -> {
                            asked.add(rocket);
                            e.cancelled(refuse[0]);
                        })) {
            tick(rocket, 60);
            require(helper, !rocket.isRemoved() && asked.size() > 1, "asked " + asked.size());
            refuse[0] = false;
            rocket.tick();
            require(helper, rocket.isRemoved(), "exploded");
        }
        helper.succeed();
    }

    // --- knockback ---------------------------------------------------------------------------

    private static final class Pushes implements Consumer<Knockback> {
        private final List<Knockback> seen = new ArrayList<>();
        private boolean cancel;
        private Vec3d edit;

        @Override
        public void accept(Knockback knockback) {
            seen.add(knockback);
            knockback.cancelled(cancel);
            if (edit != null) {
                knockback.vector(edit);
            }
        }

        private List<Knockback.Cause> causes() {
            return seen.stream().map(Knockback::cause).toList();
        }
    }

    private static Cow cow(GameTestHelper helper, BlockPos at) {
        Cow cow = spawn(helper, EntityType.COW, at);
        cow.setNoAi(true);
        cow.setOnGround(true);
        return cow;
    }

    private static boolean is(
            java.util.Optional<dev.brms.eris.bridge.EntityBridge> got, Entity of) {
        return of == null
                ? got.isEmpty()
                : got.map(e -> e.uuid().equals(of.getUUID())).orElse(false);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void eachCallerOfTheGameGivesItsCause(GameTestHelper helper) {
        BlockPos at = room(helper);
        ServerLevel level = helper.getLevel();
        Pushes pushes = new Pushes();
        Zombie zombie = spawn(helper, EntityType.ZOMBIE, at.west(2));
        zombie.setNoAi(true);
        zombie.getAttribute(Attributes.ATTACK_KNOCKBACK).setBaseValue(1);
        try (Subscription s = hooks(helper).knockback().subscribe(pushes)) {
            Cow cow = cow(helper, at);
            zombie.doHurtTarget(cow);
            require(
                    helper,
                    pushes.causes()
                            .equals(
                                    List.of(
                                            Knockback.Cause.ENTITY_ATTACK,
                                            Knockback.Cause.ENTITY_ATTACK)),
                    "a mob: " + pushes.causes());
            require(helper, is(pushes.seen.get(1).attacker(), zombie), "the mob pushes");
            require(helper, is(pushes.seen.get(1).direct(), zombie), "and is the direct one");

            pushes.seen.clear();
            cow.invulnerableTime = 0;
            cow.hurt(
                    level.damageSources()
                            .source(net.minecraft.world.damagesource.DamageTypes.MOB_ATTACK),
                    1);
            require(helper, pushes.causes().equals(List.of(Knockback.Cause.DAMAGE)), "damage");
            require(helper, pushes.seen.get(0).attacker().isEmpty(), "by nobody");

            pushes.seen.clear();
            cow.knockback(0.4, 1, 0);
            require(helper, pushes.causes().equals(List.of(Knockback.Cause.UNKNOWN)), "a mod");
            require(helper, pushes.seen.get(0).attacker().isEmpty(), "by nobody");
            cow.discard();
        }
        zombie.discard();
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aKnockbackAModRefusedIsNotAskedAboutAndLeavesNoCause(GameTestHelper helper) {
        BlockPos at = room(helper);
        ServerLevel level = helper.getLevel();
        Pushes pushes = new Pushes();
        Cow cow = cow(helper, at);
        Zombie zombie = spawn(helper, EntityType.ZOMBIE, at.west(2));
        zombie.setNoAi(true);
        Consumer<LivingKnockBackEvent> veto = event -> event.setCanceled(event.getEntity() == cow);
        try (Subscription s = hooks(helper).knockback().subscribe(pushes)) {
            NeoForge.EVENT_BUS.addListener(
                    EventPriority.NORMAL, false, LivingKnockBackEvent.class, veto);
            try {
                cow.hurt(level.damageSources().mobAttack(zombie), 1);
            } finally {
                NeoForge.EVENT_BUS.unregister(veto);
            }
            require(helper, pushes.seen.isEmpty(), "asked " + pushes.causes());
            cow.knockback(0.4, 1, 0);
            require(helper, pushes.causes().equals(List.of(Knockback.Cause.UNKNOWN)), "stale");
        }
        cow.discard();
        zombie.discard();
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aKnockbackIsCancelledEditedOrLeftExactly(GameTestHelper helper) {
        BlockPos at = room(helper);
        Pushes pushes = new Pushes();
        Cow cow = cow(helper, at);
        Vec3 before = new Vec3(0.1234567, 0, -0.0765432);
        cow.setDeltaMovement(before);
        cow.knockback(0.4, 1, 0.3);
        Vec3 vanilla = cow.getDeltaMovement();
        try (Subscription s = hooks(helper).knockback().subscribe(pushes)) {
            cow.setDeltaMovement(before);
            cow.setOnGround(true);
            cow.knockback(0.4, 1, 0.3);
            require(helper, cow.getDeltaMovement().equals(vanilla), "untouched is exact");
            Vec3d vector = pushes.seen.get(0).vector();
            require(helper, pushes.seen.get(0).force() == 0.4F, "" + pushes.seen.get(0).force());
            require(
                    helper,
                    Math.abs(before.x + vector.x() - vanilla.x) < 1e-12,
                    "the change of velocity " + vector);

            cow.setDeltaMovement(before);
            pushes.cancel = true;
            cow.knockback(0.4, 1, 0.3);
            require(helper, cow.getDeltaMovement().equals(before), "cancelled");

            pushes.cancel = false;
            pushes.edit = new Vec3d(0, 0.5, 0);
            cow.knockback(0.4, 1, 0.3);
            require(helper, cow.getDeltaMovement().equals(before.add(0, 0.5, 0)), "edited");

            pushes.seen.clear();
            cow.getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(1);
            cow.knockback(0.4, 1, 0.3);
            require(helper, pushes.seen.isEmpty(), "the game pushes nothing, nobody is asked");
        }
        cow.discard();
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void anExplosionPushIsAskedWithBothEntities(GameTestHelper helper) {
        BlockPos at = room(helper);
        ServerLevel level = helper.getLevel();
        Pushes pushes = new Pushes();
        Cow cow = cow(helper, at.east());
        Zombie zombie = spawn(helper, EntityType.ZOMBIE, at.north(3));
        zombie.setNoAi(true);
        PrimedTnt tnt = new PrimedTnt(level, at.getX(), at.getY(), at.getZ(), zombie);
        try (Subscription s = hooks(helper).knockback().subscribe(pushes)) {
            pushes.cancel = true;
            level.explode(
                    tnt, at.getX(), at.getY(), at.getZ(), 1.5f, Level.ExplosionInteraction.NONE);
            Knockback own =
                    pushes.seen.stream()
                            .filter(k -> k.entity().uuid().equals(cow.getUUID()))
                            .findFirst()
                            .orElse(null);
            require(helper, own != null, "asked " + pushes.causes());
            require(helper, own.cause() == Knockback.Cause.EXPLOSION, "" + own.cause());
            require(helper, is(own.direct(), tnt), "the TNT");
            require(helper, is(own.attacker(), zombie), "its owner");
            require(helper, cow.getDeltaMovement().lengthSqr() == 0, "refused: no push");
            pushes.cancel = false;
            cow.invulnerableTime = 0;
            cow.setHealth(cow.getMaxHealth());
            level.explode(
                    tnt, at.getX(), at.getY(), at.getZ(), 1.5f, Level.ExplosionInteraction.NONE);
            require(helper, cow.getDeltaMovement().lengthSqr() > 0, "pushed");
        }
        cow.discard();
        zombie.discard();
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void theBlastOfADepartedPlayerDoesNotBringThemBack(GameTestHelper helper) {
        BlockPos at = room(helper);
        ErisGameBridge bridge = PluginService.bridge();
        Mock mock = mock(helper, at.north(3));
        UUID owner = mock.player().getUUID();
        PrimedTnt tnt =
                new PrimedTnt(helper.getLevel(), at.getX(), at.getY(), at.getZ(), mock.player());
        remove(helper, mock);
        require(helper, !bridge.hasPlayerWrapper(owner), "forgotten on leaving");
        Pushes pushes = new Pushes();
        Cow cow = cow(helper, at.east());
        try (Subscription s = hooks(helper).knockback().subscribe(pushes)) {
            helper.getLevel()
                    .explode(
                            tnt,
                            at.getX(),
                            at.getY(),
                            at.getZ(),
                            1.5f,
                            Level.ExplosionInteraction.NONE);
            require(
                    helper,
                    pushes.seen.stream().anyMatch(k -> is(k.attacker(), mock.player())),
                    "their push: " + pushes.causes());
        }
        require(helper, !bridge.hasPlayerWrapper(owner), "stored again");
        cow.discard();
        helper.succeed();
    }

    // --- players: attacks and velocity -------------------------------------------------------

    private record Mock(ServerPlayer player, EmbeddedChannel channel) {}

    private static Mock mock(GameTestHelper helper, BlockPos at) {
        UUID id = UUID.randomUUID();
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-b-" + id.toString().substring(0, 8)), false);
        ServerPlayer player =
                new ServerPlayer(
                        helper.getLevel().getServer(),
                        helper.getLevel(),
                        cookie.gameProfile(),
                        cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        EmbeddedChannel channel = new EmbeddedChannel(connection);
        helper.getLevel().getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        player.setGameMode(GameType.SURVIVAL);
        player.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0, 0);
        return new Mock(player, channel);
    }

    private static void remove(GameTestHelper helper, Mock mock) {
        helper.getLevel().getServer().getPlayerList().remove(mock.player());
    }

    private static void armed(ServerPlayer player) {
        player.getAttribute(Attributes.ATTACK_KNOCKBACK).setBaseValue(1);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aPlayerAndAHoglinPush(GameTestHelper helper) {
        BlockPos at = room(helper);
        Mock mock = mock(helper, at.west());
        armed(mock.player());
        Pushes pushes = new Pushes();
        Boat boat = spawn(helper, EntityType.BOAT, at.east());
        Cow cow = cow(helper, at);
        Hoglin hoglin = spawn(helper, EntityType.HOGLIN, at.north(2));
        hoglin.setNoAi(true);
        try (Subscription s = hooks(helper).knockback().subscribe(pushes)) {
            mock.player().attack(cow);
            require(
                    helper,
                    pushes.causes().stream().allMatch(c -> c == Knockback.Cause.ENTITY_ATTACK)
                            && pushes.seen.size() == 2,
                    "a hit: " + pushes.causes());
            require(helper, is(pushes.seen.get(1).attacker(), mock.player()), "by the player");

            pushes.seen.clear();
            pushes.cancel = true;
            Vec3 still = boat.getDeltaMovement();
            mock.player().attack(boat);
            require(helper, pushes.causes().equals(List.of(Knockback.Cause.PUSH)), "a push");
            require(helper, is(pushes.seen.get(0).attacker(), mock.player()), "by the player");
            require(helper, boat.getDeltaMovement().equals(still), "refused");

            pushes.seen.clear();
            cow.setDeltaMovement(Vec3.ZERO);
            HoglinBase.throwTarget(hoglin, cow);
            require(helper, pushes.causes().equals(List.of(Knockback.Cause.PUSH)), "a throw");
            require(helper, is(pushes.seen.get(0).attacker(), hoglin), "by the hoglin");
            require(helper, cow.getDeltaMovement().equals(Vec3.ZERO), "refused");
            pushes.cancel = false;
            pushes.edit = new Vec3d(0, 0.7, 0);
            HoglinBase.throwTarget(hoglin, cow);
            require(helper, cow.getDeltaMovement().equals(new Vec3(0, 0.7, 0)), "edited");
        }
        boat.discard();
        cow.discard();
        hoglin.discard();
        remove(helper, mock);
        helper.succeed();
    }

    private static List<Vec3> motions(List<Packet<?>> packets) {
        return packets.stream()
                .filter(ClientboundSetEntityMotionPacket.class::isInstance)
                .map(ClientboundSetEntityMotionPacket.class::cast)
                .map(p -> new Vec3(p.getXa(), p.getYa(), p.getZa()))
                .toList();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aVelocityIsAskedUntilItIsSent(GameTestHelper helper) {
        BlockPos at = room(helper);
        Mock mock = mock(helper, at);
        ServerPlayer player = mock.player();
        List<Packet<?>> sent = new ArrayList<>();
        ServerEntity tracker = new ServerEntity(helper.getLevel(), player, 1, false, sent::add);
        List<PlayerVelocity> seen = new ArrayList<>();
        boolean[] refuse = {true};
        Vec3d[] edit = new Vec3d[1];
        try (Subscription s =
                hooks(helper)
                        .velocity()
                        .subscribe(v -> {
                            seen.add(v);
                            v.cancelled(refuse[0]);
                            if (edit[0] != null) {
                                v.velocity(edit[0]);
                            }
                        })) {
            player.setDeltaMovement(0.25, 0.5, 0);
            player.hurtMarked = true;
            tracker.sendChanges();
            tracker.sendChanges();
            require(helper, seen.size() == 2 && motions(sent).isEmpty(), "asked " + seen.size());
            require(helper, player.hurtMarked, "still marked");
            refuse[0] = false;
            tracker.sendChanges();
            require(helper, motions(sent).size() == 1 && !player.hurtMarked, "sent");
            sent.clear();
            edit[0] = new Vec3d(0, 1, 0);
            player.hurtMarked = true;
            tracker.sendChanges();
            require(helper, motions(sent).equals(List.of(new Vec3(0, 1, 0))), "" + motions(sent));
            require(helper, player.getDeltaMovement().equals(new Vec3(0, 1, 0)), "kept");
        }
        remove(helper, mock);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void anAttackOnAPlayerShowsTheVelocityBeforeTheHit(GameTestHelper helper) {
        BlockPos at = room(helper);
        Mock attacker = mock(helper, at.west());
        Mock victim = mock(helper, at);
        armed(attacker.player());
        // Past the protection of a new player.
        for (int i = 0; i < 61; i++) {
            victim.player().tick();
        }
        victim.player().moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0, 0);
        victim.player().setDeltaMovement(Vec3.ZERO);
        List<Vec3d> shown = new ArrayList<>();
        var server = helper.getLevel().getServer();
        boolean pvp = server.isPvpAllowed();
        server.setPvpAllowed(true);
        try (Subscription s =
                hooks(helper)
                        .velocity()
                        .subscribe(v -> {
                            shown.add(v.velocity());
                            v.cancelled(true);
                        })) {
            attacker.player().attack(victim.player());
            require(helper, shown.equals(List.of(Vec3d.ZERO)), "shown " + shown);
            require(helper, victim.player().hurtMarked, "refused: still marked");
            require(helper, victim.player().getDeltaMovement().lengthSqr() > 0, "knocked");
        } finally {
            server.setPvpAllowed(pvp);
        }
        remove(helper, attacker);
        remove(helper, victim);
        helper.succeed();
    }
}
