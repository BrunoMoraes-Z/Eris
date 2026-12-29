// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import com.mojang.authlib.GameProfileRepository;
import com.mojang.authlib.ProfileLookupCallback;
import com.mojang.authlib.minecraft.MinecraftSessionService;
import com.mojang.authlib.properties.Property;
import com.mojang.authlib.yggdrasil.ProfileNotFoundException;
import com.mojang.authlib.yggdrasil.ProfileResult;
import com.mojang.authlib.yggdrasil.ServicesKeySet;
import dev.brms.eris.bridge.Phase;
import dev.brms.eris.bridge.ProfileData;
import dev.brms.eris.bridge.ProfileFill;
import dev.brms.eris.bridge.ProfileHooks;
import dev.brms.eris.bridge.ProfileProperty;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.PluginService;
import dev.brms.eris.mc1211.platform.ProfileMixinSupport;
import io.netty.buffer.Unpooled;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.Services;
import net.minecraft.server.players.GameProfileCache;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ResolvableProfile;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.SkullBlockEntity;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * In-game tests of the profile hooks of ADR-070 track N, through the game's own cache and player
 * head paths with a repository and a session service of the test: nothing leaves the machine.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings("try") // a subscription is held open, not called
public final class ProfileGameTests {

    private static final String BATCH = "eris_profiles";
    private static final String SIGNED = "signed-skin";

    private ProfileGameTests() {}

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    private static ProfileHooks hooks(GameTestHelper helper) {
        ErisGameBridge bridge = PluginService.bridge();
        if (bridge == null) {
            helper.fail("The plugin service has no live bridge");
        }
        return bridge.profiles().hooks();
    }

    private static UUID id(String name) {
        return UUID.nameUUIDFromBytes(("profile-test:" + name).getBytes());
    }

    /** Knows every name but those that start with "no". */
    private static final class Repository implements GameProfileRepository {
        final AtomicInteger requests = new AtomicInteger();

        @Override
        public void findProfilesByNames(String[] names, ProfileLookupCallback callback) {
            requests.incrementAndGet();
            for (String name : names) {
                if (name.toLowerCase(java.util.Locale.ROOT).startsWith("no")) {
                    callback.onProfileLookupFailed(
                            name, new ProfileNotFoundException("unknown " + name));
                } else {
                    callback.onProfileLookupSucceeded(new GameProfile(id(name), name));
                }
            }
        }
    }

    /** Answers every id with a signed skin. */
    private static final class Sessions {
        final AtomicInteger requests = new AtomicInteger();
        final List<ProfileResult> answers = new ArrayList<>();

        MinecraftSessionService service() {
            return (MinecraftSessionService)
                    Proxy.newProxyInstance(
                            MinecraftSessionService.class.getClassLoader(),
                            new Class<?>[] {MinecraftSessionService.class},
                            (proxy, method, args) -> {
                                if (!method.getName().equals("fetchProfile")) {
                                    throw new UnsupportedOperationException(method.getName());
                                }
                                requests.incrementAndGet();
                                GameProfile profile = new GameProfile((UUID) args[0], "Mojang");
                                profile.getProperties()
                                        .put(
                                                "textures",
                                                new Property("textures", SIGNED, "signature"));
                                ProfileResult result = new ProfileResult(profile, Set.of());
                                synchronized (answers) {
                                    answers.add(result);
                                }
                                return result;
                            });
        }
    }

    private static GameProfileCache cache(Repository repository) {
        try {
            Path file = Files.createTempFile("eris-usercache", ".json");
            Files.delete(file);
            file.toFile().deleteOnExit();
            GameProfileCache cache = new GameProfileCache(repository, file.toFile());
            cache.setExecutor(Runnable::run);
            return cache;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Runs {@code body} with the player head caches on the test's services. */
    private static void withHeads(Repository repository, Sessions sessions, Runnable body) {
        SkullBlockEntity.setup(
                new Services(
                        sessions.service(), ServicesKeySet.EMPTY, repository, cache(repository)),
                Runnable::run);
        try {
            body.run();
        } finally {
            // The GameTest server has no services, so this is its own state.
            SkullBlockEntity.clear();
        }
    }

    private static Optional<GameProfile> head(
            java.util.concurrent.CompletableFuture<Optional<GameProfile>> future) {
        try {
            return future.get(20, TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static String textures(GameProfile profile) {
        return profile.getProperties().get("textures").stream()
                .map(Property::value)
                .findFirst()
                .orElse("none");
    }

    private static ProfileData withTextures(ProfileData data, String value) {
        return new ProfileData(
                data.uuid(),
                data.name(),
                List.of(new ProfileProperty("textures", value, Optional.empty())));
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void nameLookupEventsAndAnswers(GameTestHelper helper) {
        ProfileHooks hooks = hooks(helper);
        require(helper, ProfileMixinSupport.handler() == null, "handler with no listeners");
        Repository repository = new Repository();
        cache(repository).get("Nobody0");
        cache(repository).get("Quiet0");
        require(helper, repository.requests.get() == 2, "the game's requests changed");

        List<String> seen = new ArrayList<>();
        Thread server = Thread.currentThread();
        try (Subscription subscription =
                hooks.lookup()
                        .subscribe(lookup -> {
                            seen.add(
                                    lookup.phase()
                                            + " "
                                            + lookup.name()
                                            + " "
                                            + (Thread.currentThread() == server));
                            if (lookup.name().equals("Alice")) {
                                lookup.answer(
                                        Optional.of(
                                                withTextures(
                                                        new ProfileData(id("given"), "", List.of()),
                                                        "given")));
                            }
                        })) {
            Repository asked = new Repository();
            GameProfile answered = cache(asked).get("Alice").orElseThrow();
            require(helper, asked.requests.get() == 0, "an answer still sent a request");
            require(helper, answered.getId().equals(id("given")), "wrong id " + answered);
            require(helper, answered.getName().equals("Alice"), "wrong name " + answered);
            require(helper, textures(answered).equals("given"), "answered skin lost");
            require(helper, seen.equals(List.of("BEFORE Alice true")), "events " + seen);

            seen.clear();
            GameProfile found = cache(asked).get("Bob").orElseThrow();
            require(helper, asked.requests.get() == 1, "one request");
            require(helper, found.getId().equals(id("bob")), "wrong id " + found);
            require(
                    helper,
                    seen.equals(List.of("BEFORE Bob true", "AFTER Bob true")),
                    "events " + seen);

            seen.clear();
            cache(asked).get("Nobody1");
            require(helper, asked.requests.get() == 2, "one request");
            require(helper, seen.equals(List.of("BEFORE Nobody1 true")), "events " + seen);

            // From a worker, as GameProfileCache#getAsync does.
            seen.clear();
            require(
                    helper,
                    head(cache(asked).getAsync("Carol")).isPresent(),
                    "async lookup found nothing");
            require(
                    helper,
                    seen.equals(List.of("BEFORE Carol false", "AFTER Carol false")),
                    "events " + seen);
        }
        require(helper, ProfileMixinSupport.handler() == null, "handler left behind");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void bridgeLookupIsAnsweredByAPlugin(GameTestHelper helper) {
        ProfileHooks hooks = hooks(helper);
        Repository repository = new Repository();
        McProfiles profiles =
                new McProfiles(
                        helper.getLevel().getServer(),
                        null,
                        repository,
                        what -> {},
                        (ErisProfileHooks) hooks);
        try (Subscription subscription =
                hooks.lookup()
                        .subscribe(lookup -> {
                            if (lookup.name().equals("Dave")) {
                                lookup.answer(
                                        Optional.of(new ProfileData(id("given"), "", List.of())));
                            }
                        })) {
            ProfileData answered = profiles.lookup("Dave").get(20, TimeUnit.SECONDS).orElseThrow();
            require(helper, answered.uuid().equals(id("given")), "wrong id " + answered);
            require(helper, repository.requests.get() == 0, "an answer still sent a request");
            require(helper, profiles.lookup("Eve").get(20, TimeUnit.SECONDS).isPresent(), "Eve");
            require(helper, repository.requests.get() == 1, "one request");
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aFailingHandlerSendsOneRequest(GameTestHelper helper) {
        ProfileHooks hooks = hooks(helper);
        Repository repository = new Repository();
        Sessions sessions = new Sessions();
        try (Subscription lookup =
                        hooks.lookup()
                                .subscribe(event -> {
                                    throw new IllegalStateException("lookup test");
                                });
                Subscription fill =
                        hooks.fill()
                                .subscribe(event -> {
                                    throw new IllegalStateException("fill test");
                                })) {
            require(helper, cache(repository).get("Frank").isPresent(), "lookup lost");
            require(helper, repository.requests.get() == 1, "one request");
            withHeads(
                    repository,
                    sessions,
                    () -> {
                        GameProfile profile =
                                head(SkullBlockEntity.fetchGameProfile(id("frank"))).orElseThrow();
                        require(helper, textures(profile).equals(SIGNED), "skin lost");
                    });
            require(helper, sessions.requests.get() == 1, "one session request");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void headFillEvents(GameTestHelper helper) {
        ProfileHooks hooks = hooks(helper);
        Repository repository = new Repository();
        Sessions sessions = new Sessions();
        List<String> seen = new ArrayList<>();
        Thread server = Thread.currentThread();
        AtomicInteger mode = new AtomicInteger();
        try (Subscription subscription =
                hooks.fill()
                        .subscribe((ProfileFill fill) -> {
                            synchronized (seen) {
                                seen.add(
                                        fill.phase()
                                                + " '"
                                                + fill.profile().name()
                                                + "' "
                                                + (Thread.currentThread() == server));
                            }
                            if (mode.get() == 1 && fill.phase() == Phase.BEFORE) {
                                fill.profile(withTextures(fill.profile(), "before"));
                            }
                            if (mode.get() == 2 && fill.phase() == Phase.AFTER) {
                                fill.profile(withTextures(fill.profile(), "after"));
                            }
                        })) {
            // Untouched: the session's own signed answer, not a copy.
            withHeads(
                    repository,
                    sessions,
                    () -> {
                        GameProfile profile =
                                head(SkullBlockEntity.fetchGameProfile(id("g"))).orElseThrow();
                        require(
                                helper,
                                profile == sessions.answers.get(0).profile(),
                                "an unchanged answer was copied");
                    });
            require(
                    helper,
                    seen.equals(List.of("BEFORE '' false", "AFTER 'Mojang' false")),
                    "events " + seen);

            // Textures given before: no request, no second event.
            seen.clear();
            mode.set(1);
            withHeads(
                    repository,
                    sessions,
                    () -> {
                        GameProfile profile =
                                head(SkullBlockEntity.fetchGameProfile(id("h"))).orElseThrow();
                        require(helper, textures(profile).equals("before"), textures(profile));
                    });
            require(helper, sessions.requests.get() == 1, "textures given, request sent");
            require(helper, seen.equals(List.of("BEFORE '' false")), "events " + seen);

            // Changed after: a copy, the session's object stays.
            mode.set(2);
            withHeads(
                    repository,
                    sessions,
                    () -> {
                        GameProfile profile =
                                head(SkullBlockEntity.fetchGameProfile(id("i"))).orElseThrow();
                        require(helper, textures(profile).equals("after"), textures(profile));
                    });
            require(
                    helper,
                    textures(sessions.answers.get(1).profile()).equals(SIGNED),
                    "the session's answer was mutated");

            // By name: the fill carries the name the lookup found, as on Paper.
            seen.clear();
            mode.set(0);
            withHeads(
                    repository,
                    sessions,
                    () ->
                            require(
                                    helper,
                                    head(SkullBlockEntity.fetchGameProfile("Heidi")).isPresent(),
                                    "no head"));
            require(
                    helper,
                    seen.equals(List.of("BEFORE 'heidi' false", "AFTER 'Mojang' false")),
                    "events " + seen);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void answeredTexturesReachAHeadWithoutARequest(GameTestHelper helper) {
        ProfileHooks hooks = hooks(helper);
        Repository repository = new Repository();
        Sessions sessions = new Sessions();
        try (Subscription subscription =
                hooks.lookup()
                        .subscribe(lookup ->
                                lookup.answer(
                                        Optional.of(
                                                withTextures(
                                                        new ProfileData(id("given"), "", List.of()),
                                                        "given"))))) {
            withHeads(
                    repository,
                    sessions,
                    () -> {
                        GameProfile profile =
                                head(SkullBlockEntity.fetchGameProfile("Ivan")).orElseThrow();
                        require(helper, textures(profile).equals("given"), textures(profile));
                    });
            require(helper, repository.requests.get() == 0, "name request sent");
            require(helper, sessions.requests.get() == 0, "session request sent");
        }
        helper.succeed();
    }

    /** A head must stay sendable and savable whatever a fill handler gives it. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aFillCannotMakeAHeadThatDoesNotEncode(GameTestHelper helper) {
        ProfileHooks hooks = hooks(helper);
        Repository repository = new Repository();
        Sessions sessions = new Sessions();
        var registries = helper.getLevel().registryAccess();
        try (Subscription subscription =
                hooks.fill()
                        .subscribe(fill -> {
                            List<ProfileProperty> properties = new ArrayList<>();
                            properties.add(
                                    new ProfileProperty("textures", "kept", Optional.empty()));
                            for (int i = 0; i < 20; i++) {
                                properties.add(new ProfileProperty("p" + i, "v", Optional.empty()));
                            }
                            fill.profile(
                                    new ProfileData(
                                            id("given"), "not a valid name \u00e9", properties));
                        })) {
            withHeads(
                    repository,
                    sessions,
                    () -> {
                        GameProfile profile =
                                head(SkullBlockEntity.fetchGameProfile(id("j"))).orElseThrow();
                        require(helper, profile.getId().equals(id("given")), "id " + profile);
                        require(helper, profile.getName().isEmpty(), "name " + profile);
                        require(helper, textures(profile).equals("kept"), textures(profile));

                        ResolvableProfile owner = new ResolvableProfile(profile);
                        SkullBlockEntity skull =
                                new SkullBlockEntity(
                                        BlockPos.ZERO, Blocks.PLAYER_HEAD.defaultBlockState());
                        skull.setOwner(owner);
                        require(
                                helper,
                                skull.getUpdateTag(registries).contains("profile"),
                                "no profile in the update tag");
                        ItemStack stack = new ItemStack(Items.PLAYER_HEAD);
                        stack.set(DataComponents.PROFILE, owner);
                        stack.save(registries);
                        ResolvableProfile.STREAM_CODEC.encode(Unpooled.buffer(), owner);
                    });
        }
        helper.succeed();
    }
}
