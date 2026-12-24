# Porting Eris to a new Minecraft version

Everything version-specific lives in `versions/mc-<version>/` (`boot`, `platform`, `paper`). Porting means creating a new folder, not editing the existing one. See ARCHITECTURE.md §6.3 and ADR-005.

## Checklist

1. **Investigate first** (`mc-internals-investigator`):
   - Required Java version.
   - NeoForge version line, FML version, installer flags and the new `unix_args.txt`.
   - Whether the NeoForge boot mechanism changed (BootstrapLauncher, securejarhandler, ModLauncher). Redo ADR-002's evidence.
   - Paper API coordinates and breaking changes.
   - NeoForge events used by `platform` that were renamed or removed.
2. Copy `versions/mc-<previous>` to `versions/mc-<new>` and register the projects in `settings.gradle`.
3. Update the pinned components (Minecraft, NeoForge, Paper API) and the toolchain.
4. `boot`: recapture the launch arguments; re-run the boot-layer graft canary.
5. `platform`: fix compilation; re-verify every Mixin target; run the Mixin audit. The hopper hooks (ADR-039) are pinned to `lambda$extractHook$0`, the first `isEmpty` of `VanillaInventoryCodeHooks#insertStack` and the locals of that lambda. The fire hooks (ADR-039) are pinned to call ordinals and local ordinals of 21.1.268: the second `setBlock` of `FireBlock#tick`, the first `nextInt` and the third `int` local of `FireBlock#checkBurnOut`, both `canSurvive` of `LightningBolt#spawnFire`; the weather and lightning hooks (ADR-050): the `setRaining` and `setThundering` calls of `ServerLevel#advanceWeatherCycle`, `#setWeatherParameters` and `#resetWeatherCycle`, the `addFreshEntity` calls of `ServerLevel#tickChunk` and of the lambda `lambda$tick$0` of `SkeletonTrapGoal#tick` (check the name in the development and the installed server jar), `tryAddFreshEntityWithPassengers` of `SummonCommand#createEntity` and `EntityType#spawn` of `SummonEntityEffect#apply`; also the fluid hooks (the two `spreadTo` calls and `sourceNeighborCount` of `FlowingFluid`, `mayUseItemAt` in `BucketItem#use` and its `canBlockContainFluid`, the `getClickedFace` call of `CommonHooks#onPlaceItemIntoWorld` (it must follow the item use and the restore of the stack and precede the place event) with its snapshot list local, and `SolidBucketItem#useOn` exchanging the bucket before that event), `EventHooks#fireFluidPlaceBlockEvent`, `SmallFireball#onHitBlock`, `Explosion#finalizeExplosion` and `useOn` of flint and steel and fire charge. The typed-command hook (ADR-039 section 6) is pinned to the `performCommand` call in `performUnsignedChatCommand` and `performSignedChatCommand` and shadows `chatMessageChain` of `ServerGamePacketListenerImpl`. The hanging hooks (ADR-039) are pinned to the only `isClientSide` read of `ItemFrame#hurt`, the `isRemoved`, `survives` and `lengthSqr` calls of `BlockAttachedEntity`, the `survives` call of `HangingEntityItem#useOn` and the `isInvulnerableTo` call of `EndCrystal#hurt` and `ArmorStand#hurt`; `ArmorStandMixin` repeats the damage tests that follow that call, so re-read `ArmorStand#hurt` on every port. The game mode, food and health hooks (ADR-043) are pinned to the only `Math.max(int, int)` of `FoodData#tick`, both `heal` calls of that method and both of `WitherBoss#customServerAiStep` (by ordinal), the `FoodData#eat` calls of `Player#eat`, `CakeBlock#eat` and `SaturationMobEffect#applyEffectTick`, the `setGameMode` calls of `GameModeCommand#setMode`, `DefaultGameModeCommands#setMode` and `ServerGamePacketListenerImpl#handleClientCommand`, and the construction of `PlayerChangeGameModeEvent` in `CommonHooks#onChangeGameType` and its two returns by ordinal (the event one first), and the construction of `LivingHealEvent` in `EventHooks#onLivingHeal`, whose local the return hook reads.
6. `paper`: fix compilation against the new Paper API. Re-derive `MavenLibraryResolver` (`src/shadow/java`, ADR-026) from the new paper-api class, and check the resolver chain versions against the target Paper's `libraries.list`. Later Paper versions add `MavenLibraryResolver.MAVEN_CENTRAL_DEFAULT_MIRROR`; when the target has it, the `mirror` key of `config/eris/libraries.toml` becomes its default.
7. Run the full suite: unit, contract, parity, stress, fixture plugins, benchmarks.
8. Promote code that turned out identical in both versions into `bridge-api` or `plugin-runtime` (only when stable).
9. Record below what broke and how it was fixed.

## Port log

_No ports yet. First expected: 1.21.1 → 26.1 (Stage 3)._
