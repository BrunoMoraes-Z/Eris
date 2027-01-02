// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.AnimalHooks;
import dev.brms.eris.bridge.EnterBlock;
import dev.brms.eris.bridge.EnterLove;
import dev.brms.eris.bridge.EntityBreed;
import dev.brms.eris.bridge.EntityDye;
import dev.brms.eris.bridge.EntitySit;
import dev.brms.eris.bridge.FertilizeEgg;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.PetDeathMessage;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.bridge.SheepRegrow;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.mc1211.platform.AnimalMixinSupport;
import dev.brms.eris.mc1211.platform.BreedingAnimal;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.Bee;
import net.minecraft.world.entity.animal.Sheep;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.common.util.FakePlayer;

/**
 * The animal hooks (ADR-071 track E1), fired by the animal Mixins. All on the server thread. A
 * machine player feeds and dyes without a question, and is nobody's breeder (ADR-016).
 */
final class ErisAnimalHooks implements AnimalHooks, AnimalMixinSupport.Handler {

    /** As Paper, how long a bee refused by a hive stays out. */
    private static final int STAY_OUT_TICKS = 400;

    private final ErisGameBridge bridge;
    private final System.Logger logger;
    private final SimpleHookPoint<EntityBreed> breed;
    private final SimpleHookPoint<EnterLove> love;
    private final SimpleHookPoint<FertilizeEgg> fertilize;
    private final SimpleHookPoint<EntityDye> dye;
    private final SimpleHookPoint<SheepRegrow> regrow;
    private final SimpleHookPoint<EntitySit> sit;
    private final SimpleHookPoint<PetDeathMessage> petDeath;
    private final SimpleHookPoint<EnterBlock> enterBlock;
    private final ActivatingHookPoint<EntityBreed> breedActive;
    private final ActivatingHookPoint<EnterLove> loveActive;
    private final ActivatingHookPoint<FertilizeEgg> fertilizeActive;
    private final ActivatingHookPoint<EntityDye> dyeActive;
    private final ActivatingHookPoint<SheepRegrow> regrowActive;
    private final ActivatingHookPoint<EntitySit> sitActive;
    private final ActivatingHookPoint<PetDeathMessage> petDeathActive;
    private final ActivatingHookPoint<EnterBlock> enterBlockActive;
    private boolean failed;
    // Guarded by this.
    private boolean closed;

    ErisAnimalHooks(ErisGameBridge bridge, System.Logger logger) {
        this.bridge = bridge;
        this.logger = logger;
        this.breed = new SimpleHookPoint<>("animal.breed", logger);
        this.love = new SimpleHookPoint<>("animal.love", logger);
        this.fertilize = new SimpleHookPoint<>("animal.fertilize", logger);
        this.dye = new SimpleHookPoint<>("animal.dye", logger);
        this.regrow = new SimpleHookPoint<>("animal.regrow", logger);
        this.sit = new SimpleHookPoint<>("animal.sit", logger);
        this.petDeath = new SimpleHookPoint<>("animal.petDeath", logger);
        this.enterBlock = new SimpleHookPoint<>("animal.enterBlock", logger);
        this.breedActive = new ActivatingHookPoint<>(breed, this::sync);
        this.loveActive = new ActivatingHookPoint<>(love, this::sync);
        this.fertilizeActive = new ActivatingHookPoint<>(fertilize, this::sync);
        this.dyeActive = new ActivatingHookPoint<>(dye, this::sync);
        this.regrowActive = new ActivatingHookPoint<>(regrow, this::sync);
        this.sitActive = new ActivatingHookPoint<>(sit, this::sync);
        this.petDeathActive = new ActivatingHookPoint<>(petDeath, this::sync);
        this.enterBlockActive = new ActivatingHookPoint<>(enterBlock, this::sync);
    }

    @Override
    public HookPoint<EntityBreed> breed() {
        return breedActive;
    }

    @Override
    public HookPoint<EnterLove> love() {
        return loveActive;
    }

    @Override
    public HookPoint<FertilizeEgg> fertilize() {
        return fertilizeActive;
    }

    @Override
    public HookPoint<EntityDye> dye() {
        return dyeActive;
    }

    @Override
    public HookPoint<SheepRegrow> regrow() {
        return regrowActive;
    }

    @Override
    public HookPoint<EntitySit> sit() {
        return sitActive;
    }

    @Override
    public HookPoint<PetDeathMessage> petDeath() {
        return petDeathActive;
    }

    @Override
    public HookPoint<EnterBlock> enterBlock() {
        return enterBlockActive;
    }

    private synchronized void sync() {
        if (closed) {
            return;
        }
        AnimalMixinSupport.set(
                love.hasSubscribers() ? this : null,
                breed.hasSubscribers() ? this : null,
                fertilize.hasSubscribers() ? this : null,
                dye.hasSubscribers() ? this : null,
                regrow.hasSubscribers() ? this : null,
                sit.hasSubscribers() ? this : null,
                petDeath.hasSubscribers() ? this : null,
                enterBlock.hasSubscribers() ? this : null);
    }

    synchronized void close() {
        closed = true;
        AnimalMixinSupport.clear(this);
    }

    /** Whether a question about this entity may be asked now. */
    private boolean asks(Entity entity) {
        return entity.level() instanceof ServerLevel level
                && level.getServer().isSameThread()
                && !PromotionGuard.active();
    }

    private static boolean gone(Entity entity) {
        return entity.isRemoved() || !entity.isAlive();
    }

    private static boolean left(ServerPlayer player) {
        return gone(player) || player.hasDisconnected();
    }

    private static boolean holds(Player player, ItemStack stack) {
        return player.getMainHandItem() == stack || player.getOffhandItem() == stack;
    }

    private void failed(String what, Throwable t) {
        if (!failed) {
            failed = true;
            logger.log(System.Logger.Level.WARNING, "Eris animal hook failed: " + what, t);
        }
    }

    @Override
    public int love(Animal animal, Player by, ItemStack food) {
        try {
            if (!love.hasSubscribers() || by instanceof FakePlayer || !asks(animal)) {
                return AnimalMixinSupport.LOVE_TICKS;
            }
            ServerPlayer player = by instanceof ServerPlayer server ? server : null;
            boolean held = player != null && food != null && holds(player, food);
            Item item = held ? food.getItem() : null;
            EnterLove payload =
                    new EnterLove(
                            bridge.living(animal),
                            Optional.ofNullable(player).map(bridge::wrap),
                            AnimalMixinSupport.LOVE_TICKS);
            love.fire(payload);
            if (payload.cancelled()
                    || gone(animal)
                    || player != null && left(player)
                    // The food that was asked about is not there to be used any more.
                    || held && (food.isEmpty() || food.getItem() != item || !holds(player, food))) {
                return AnimalMixinSupport.REFUSED;
            }
            return payload.ticks();
        } catch (Throwable t) {
            failed("love", t);
            return AnimalMixinSupport.LOVE_TICKS;
        }
    }

    /** The experience the game would roll for a birth. */
    private static int experience(Animal mother) {
        return mother.getRandom().nextInt(7) + 1;
    }

    private Optional<ItemSnapshot> food(Animal animal) {
        ItemStack stack = ((BreedingAnimal) animal).eris$breedItem();
        return stack == null || stack.isEmpty()
                ? Optional.empty()
                : Optional.of(bridge.itemCodec().snapshot(stack.copy()));
    }

    private static ServerPlayer real(ServerPlayer player) {
        return player instanceof FakePlayer ? null : player;
    }

    @Override
    public int breed(AgeableMob child, Animal mother, Animal father, ServerPlayer breeder) {
        int experience = experience(mother);
        try {
            if (!breed.hasSubscribers() || !asks(mother)) {
                return experience;
            }
            EntityBreed payload =
                    new EntityBreed(
                            bridge.living(child),
                            bridge.living(mother),
                            bridge.living(father),
                            Optional.ofNullable(real(breeder)).map(bridge::wrap),
                            food(mother),
                            experience);
            breed.fire(payload);
            return payload.cancelled() || child.isRemoved()
                    ? AnimalMixinSupport.REFUSED
                    : payload.experience();
        } catch (Throwable t) {
            failed("breed", t);
            return experience;
        }
    }

    @Override
    public boolean villagerBreed(Villager child, Villager mother, Villager father) {
        try {
            if (!breed.hasSubscribers() || !asks(mother)) {
                return true;
            }
            EntityBreed payload =
                    new EntityBreed(
                            bridge.living(child),
                            bridge.living(mother),
                            bridge.living(father),
                            Optional.empty(),
                            Optional.empty(),
                            0);
            breed.fire(payload);
            // A handler that removed the child refused it.
            return !payload.cancelled() && !child.isRemoved();
        } catch (Throwable t) {
            failed("breed", t);
            return true;
        }
    }

    @Override
    public int fertilize(Animal mother, Animal father) {
        int experience = experience(mother);
        try {
            if (!fertilize.hasSubscribers() || !asks(mother)) {
                return experience;
            }
            ServerPlayer breeder = mother.getLoveCause();
            if (breeder == null) {
                breeder = father.getLoveCause();
            }
            FertilizeEgg payload =
                    new FertilizeEgg(
                            bridge.living(mother),
                            bridge.living(father),
                            Optional.ofNullable(real(breeder)).map(bridge::wrap),
                            food(mother),
                            experience);
            fertilize.fire(payload);
            if (payload.cancelled()) {
                // As Paper, a refused clutch ends the love of both.
                mother.resetLove();
                father.resetLove();
                return AnimalMixinSupport.REFUSED;
            }
            return payload.experience();
        } catch (Throwable t) {
            failed("fertilize", t);
            return experience;
        }
    }

    @Override
    public DyeColor dye(Entity entity, DyeColor color, Player by, ItemStack stack) {
        try {
            if (!dye.hasSubscribers()
                    || !(by instanceof ServerPlayer player)
                    || player instanceof FakePlayer
                    || !asks(entity)) {
                return color;
            }
            boolean held = holds(player, stack);
            Item item = stack.getItem();
            PlayerBridge wrapped = bridge.wrap(player);
            EntityDye payload =
                    new EntityDye(bridge.entity(entity), color.getName(), Optional.of(wrapped));
            dye.fire(payload);
            if (payload.cancelled()
                    || gone(entity)
                    || entity instanceof Sheep sheep && sheep.isSheared()
                    || left(player)
                    || held
                            && (stack.isEmpty()
                                    || stack.getItem() != item
                                    || !holds(player, stack))) {
                return null;
            }
            return DyeColor.byName(payload.color(), color);
        } catch (Throwable t) {
            failed("dye", t);
            return color;
        }
    }

    @Override
    public boolean regrow(Sheep sheep) {
        try {
            if (!regrow.hasSubscribers() || !asks(sheep)) {
                return true;
            }
            SheepRegrow payload = new SheepRegrow(bridge.entity(sheep));
            regrow.fire(payload);
            return !payload.cancelled();
        } catch (Throwable t) {
            failed("regrow", t);
            return true;
        }
    }

    @Override
    public boolean sit(Entity entity, boolean sitting) {
        try {
            if (!sit.hasSubscribers() || !asks(entity)) {
                return true;
            }
            EntitySit payload = new EntitySit(bridge.entity(entity), sitting);
            sit.fire(payload);
            return !payload.cancelled();
        } catch (Throwable t) {
            failed("sit", t);
            return true;
        }
    }

    @Override
    public Component petDeath(TamableAnimal pet, Component message) {
        try {
            if (!petDeath.hasSubscribers() || !asks(pet)) {
                return message;
            }
            String json = Component.Serializer.toJson(message, pet.level().registryAccess());
            PetDeathMessage payload = new PetDeathMessage(bridge.entity(pet), json);
            petDeath.fire(payload);
            if (payload.cancelled()) {
                return null;
            }
            return json.equals(payload.messageJson())
                    ? message
                    : Texts.json(payload.messageJson(), pet.level().registryAccess());
        } catch (Throwable t) {
            failed("petDeath", t);
            return message;
        }
    }

    @Override
    public boolean enterBlock(Entity entity, BlockEntity block, BlockPos pos) {
        try {
            if (!enterBlock.hasSubscribers()
                    || !asks(entity)
                    || !(block.getLevel() instanceof ServerLevel level)) {
                return true;
            }
            EnterBlock payload =
                    new EnterBlock(bridge.entity(entity), ErisEntityLifeHooks.ref(level, pos));
            enterBlock.fire(payload);
            if (payload.cancelled()) {
                if (entity instanceof Bee bee) {
                    bee.setStayOutOfHiveCountdown(STAY_OUT_TICKS);
                }
                return false;
            }
            // A handler that removed the entity or broke the hive: it must not be in both places.
            return !gone(entity) && entity.level() == level && !block.isRemoved();
        } catch (Throwable t) {
            failed("enterBlock", t);
            return true;
        }
    }
}
