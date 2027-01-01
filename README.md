# iliekguns67 Client Optimizations

**Personal Proof of Concept · 2.0.0-poc**

This client mod targets the iliekguns67 modpack on **Minecraft 1.21.1,
NeoForge 21.1.269, and Java 21**. It reduces repeated work in the client’s
rendering, map updates, and caches. The client JAR belongs in a matching client
instance. The server does not need it.

Each integration uses a Mixin, a hook that changes a specific method as the
game loads it. The properties file enables individual hooks. Mod-specific hooks
use version checks, exact JAR fingerprints, or method checks as documented below.
The PoC’s combined defaults have build and fixture coverage. Multiplayer
compatibility, visual parity across gameplay, and performance on other hardware
still need validation.

## Install, configure, and roll back

1. Close an isolated test instance with the target versions above. Back up any
   previous mod JAR and `config/iliekguns67-opt.properties`. Put only
   `iliekguns67-client-opt-2.0.0-poc.jar` in that instance’s `minecraft/mods/`
   directory.
2. Start the client once. On first startup the mod writes
   `config/iliekguns67-opt.properties` relative to the instance’s game directory
   and uses it immediately. Existing files keep their values and missing keys.
   To adopt the new defaults, close the client and move the old config out of
   `config/` after backing it up.
3. While the client is closed, set a feature’s key to `false` and restart to
   disable it. Use `enabled=false` and restart to disable all transformations.
   If a hook fails to bind after an update, disable its key before trying again.
4. To roll back, close the client, remove the PoC JAR, and restore the previous
   JAR and its matching properties file.

A fresh config enables 13 optimization switches: `biomeCorners`,
`quartCacheFastPath`, `fogCubicSampler`, `sbwResolverNoToString`,
`mahouPasses`, `mapLayers`, `waypointView`, `sectionExpiry`,
`asyncMapLight`, `frameVisibility`, `xaeroRegionSkip`, `xaeroFboCache`, and
`framePacing`. It also sets `enabled=true` and carries the legacy template
entries `deferCosmetics=true` and `compiledDraws=true`. `curioKey` is absent by
default. `excludedMods` applies to selected experiments, including the pinned
Kit hooks, `curioKey`, `sodiumExtraCullArgs`, and Flywheel’s `frameGeneration`.
Use the feature switch to disable a hook across its targets.

## Compatibility matrix

Minecraft and NeoForge are required. The mod-specific rows are optional
integrations for the listed builds. “Version” means the loader’s exact version
string. “JAR pin” means the hook checks a SHA-256 fingerprint. A method check
matches the expected bytecode or instruction anchors. “Tested” names the
archived fixture where admission uses a class or method check. Same-version
repackaging or other transformations can change the bytecode a hook receives.

| Mod ID | Pinned or tested version | Switch, default, and admission |
| --- | --- | --- |
| `minecraft` | 1.21.1 | **On**: `biomeCorners` for the biome-corner cache, plus `quartCacheFastPath` for its owner-thread shortcut. `fogCubicSampler` checks the NeoForge fog call site. `asyncMapLight` prepares light-section masks. `frameVisibility` reuses identical frustum queries. **Off**: `cubicSamplerFast` checks the sky sampler method. `spikeProbe` and `tailPhaseProbe` instrument frame work. |
| `neoforge` | 21.1.269 | Loader pin and patched client fixture. `fogCubicSampler` keeps the dimension callback at the pinned fog call. `tailPhaseProbe` (off) can time client render-stage dispatch through a method check. |
| `xaeroworldmap` | 1.47.0 | **On**: `mapLayers` and the height packing part of `asyncMapLight` check the version. `xaeroRegionSkip` checks version and JAR pin and requires `xaeroScan=false`. **Off**: `xaeroScan` and `xaeroLazyHeights` check the same pin. `framePacing` and the legacy `spikeProbe` use the shared pacing gate below. `tailPhaseProbe` uses method checks. |
| `xaerominimap` | 26.6.0 | **On**: `waypointView` checks the version. `xaeroFboCache` checks the minimap version and JAR pin, requires the pinned world map, `xaeroRegionSkip=true`, and `xaeroScan=false`. Also participates in the pacing gate. `tailPhaseProbe` (off) uses method checks. |
| `xaerolib` | 1.7.3 | Nested Xaero support library used by the minimap classpath and tests. No independent hook or switch. |
| `sodium` | 0.8.15+mc1.21.1 | **On**: `sectionExpiry` and the Sodium part of `frameVisibility` check the version. The pacing gate checks version and JAR pin. **Off**: `spriteWalk` checks version, JAR and method. `sodiumExtraCullArgs` checks both mod JARs and the rewritten method. `tailPhaseProbe` uses method checks. |
| `sodium_extra` | 0.9.7+mc1.21.1 | `sodiumExtraCullArgs` (off) replaces the pinned Sodium Extra argument adapter, keeping the mask and neighbor visit. Requires pinned Sodium too. |
| `mahoutsukai` | 1.21.1-v1.36.32 | `mahouPasses` (on) checks the version and bypasses empty entity render passes. |
| `sbwdroneconfig` | 1.0.6 | `sbwResolverNoToString` (on) checks the JAR pin and resolver methods. The older entity scan adapters and `DroneTypes` are generator-verified legacy bindings outside the packaged Mixin list. |
| `superbwarfaredronehud` | 2.2 | `droneHudKey` (off) checks the JAR pin and HUD method before changing target lookup. |
| `superbwarfare` | 0.8.9.2, tested hotfix build `e0c2b27f` | `sbwClientOpt` (off) checks both its JAR and Curios’s JAR plus method anchors. `curioKey` (off) checks this mod’s version and Curios’s JAR before rewriting Curios. |
| `curios` | 9.6.1+1.21.1 | `curiosFastRender` and `curioKey` (both off) use JAR and method checks. The Curios JAR also gates `sbwClientOpt`. |
| `mtr` | 4.1.0-beta.2 | `asyncMapLight` (on) checks the version for map tile decoding. `mtrFastPath` and `mtrConnectionLight` (off) check the JAR and methods. |
| `create` | 6.0.10 | `createFastPath` (off) checks the JAR and method. Create also supplies the nested Flywheel build. Create renderers that use the common Minecraft frustum can benefit from `frameVisibility`. |
| `flywheel` | 1.0.6 | `frameVisibility` (on) checks the version. `frameGeneration` (off) requires `frameVisibility` and Flywheel outside `excludedMods`. |
| `iris` | 1.8.14-beta.1+mc1.21.1 | `irisPhaseLabels` and `irisShadowOpt` (off) check the JAR and methods. The generator also validates its buffered renderer. |
| `emi` | 1.1.24+1.21.1+neoforge build | `emiSearchPool` (off) checks the JAR and method before dispatching the existing search worker through a shared executor. |
| `veil` | 4.6.0 historical fixture | `tailPhaseProbe` (off) can instrument Veil’s stage and shader methods if the method checks pass. `veilShaderCache` is a legacy setting with no packaged shader cache hook. |

The shared pacing gate requires the pinned World Map, Minimap, and Sodium
builds together. `framePacing` budgets their work. `spikeProbe` enables timing
through the same gate when `tailPhaseProbe=false`. A tighter budget can delay
map and terrain updates.

### Legacy bindings and test fixtures

The binding generator and archival tests cover additional mods. These rows
identify the historical control or the fixture’s role. Their names in the
source or test roster do not imply an active optimization in this JAR.

| Mod ID | Tested version | Binding or fixture role |
| --- | --- | --- |
| `mts` | 25.0.0 | Immersive Vehicles OBJ parser, historically `mtsCache`. Compile and generator fixture. |
| `railways` | 1.8.2+neoforge-mc1.21.1 | Phantom sprite upload deferral, historically `compiledDraws` and `excludedMods`. Generator fixture. |
| `tacz` | 1.2.0-hotfix2 | Gunsmith table renderer and model, historically `compiledDraws` and `-Dopt.retained=true` with `-Dopt.table=false` as an override. Compile, generator and benchmark fixture. |
| `mekanism` | 10.7.20 (JAR build 10.7.20.86) | Energy cube renderer, historically `compiledDraws` and `-Dopt.retained=true` with `-Dopt.cube=false` as an override. Compile and generator fixture. |
| `ae2` | 19.2.20 | Drive renderer binding and benchmark scene, historically under `compiledDraws`. Generator and probe compile fixture. |
| `tacz_x_guns_lights_addon` | 2.8.2 | Bullet trail submission, historically `particleBudget`. Generator fixture. |
| `taczaccelerated` | 1.3.6 | Generator verifies the culling backend layout. No optimization switch. |
| `geckolib` | 4.9.6 | Resolves Superb Warfare signatures during bytecode verification. No client JAR hook. |
| `kotlinforforge` | 5.14.0 | Supplies nested Kotlin stdlib 2.5.0 for Superb Warfare signature verification. No client JAR hook. |
| `ponder` | 1.0.82+mc1.21.1 | Nested in Create alongside Flywheel and Registrate 1.3.0+67. Resolves Create signatures during verification. No client JAR hook. |
| `entityculling` | 1.12.3 | Test fixture for reading culling, forced-visible state and fallback through the optional interface. No standalone packaged hook. |
| `quark` | 4.1-491 | Standalone model alias in the separate benchmark probe. No client JAR hook. |
| `modernfix` | 5.29.2+mc1.21.1 | Historical fixture provides startup markers and optional dynamic-resource settings. No client JAR hook. |

MixinExtras 0.5.5 is a NeoForge-bundled library used by the hooks. The build
extracts it for compilation. The hook inventory is maintained in
[Adapters.java](src/main/java/dev/spiral/opt/Adapters.java),
[Settings.java](src/main/java/dev/spiral/opt/Settings.java),
[KitPatch.java](src/main/java/dev/spiral/opt/KitPatch.java), the
[client Mixin list](src/main/resources/iliekguns67.mixins.json), and the
[binding generator](tools/generate_rewires.py).

## Profiling findings

All controlled results below come from one RTX 4060 Laptop GPU / Intel Core
i9-14900HX machine. A headless game run renders in an isolated client without
showing a desktop window. A synthetic replay times a particular operation
with fixed input. The replays establish the cost of those cases. Game traces
and headless comparisons show where work occurred and how the tested bundles
behaved on that workload.

| Inefficiency | Change and measured evidence |
| --- | --- |
| **Xaero region scans and minimap redraws.** World Map revisited unchanged region data, and the minimap could redraw the same chunks into its framebuffer (FBO) every frame. | `xaeroRegionSkip` uses dirty generations to skip unchanged work. `xaeroFboCache` reuses the result when render inputs and generations match. An early build had zero reuse in 32,066 attempts. The later cap-plus-cache experiment saw 93.12–94.47% travel hits, with both travel 1% lows improving and mixed stationary lows. It changed multiple switches together. [Region trial](BENCHMARK-0.10-region-skip-1231.md), [pacing and FBO trial](BENCHMARK-0.10-framepacing-fbo-1231.md) |
| **Fog sampler allocations.** The cubic loop repeatedly created vectors when gathering and weighting biome colors. | `fogCubicSampler` accumulates scalar components at the pinned `FogRenderer` call and retains NeoForge’s dimension callback and scaling. The three-patch headless result below measured the combined impact. |
| **Drone resolver string churn.** SBW Drone Warfare rebuilt `ResourceLocation.toString()` values in entity and item resolvers. | `sbwResolverNoToString` compares namespace and path directly, preserving exact ID equality. It contributed to the measured three-patch bundle below. |
| **Repeated biome corners.** Map scans and biome animation revisited quart-coordinate corner arithmetic. | `biomeCorners` caches primitive corner results. `quartCacheFastPath` uses the existing cache directly from its owner thread, with the original path on other threads. Earlier synthetic replay timed 31.58 → 10.47 ns per MTR corner and 31.58 → 10.06 ns per Xaero corner. Those timings cover the base cache. [Biome replay](BENCHMARK-v17-offline.md) |
| **Mahou entity passes.** Samples showed set growth during collection and copying before the render loops. | `mahouPasses` skips collection and rendering when the level has no Mahou entity or subclass. The original path runs when a match is present. The no-match 128-entity replay took about 3.66 → 0.69 μs per listener snapshot. [Profiling and replay](BENCHMARK-v17-offline.md) |
| **Xaero layer and waypoint overhead.** The map traversed a sparse layer table for a lone surface layer, while each waypoint view event wrote an identity matrix before copying the view. | `mapLayers` takes a singleton path under the existing lock, and `waypointView` copies the incoming matrix directly. Synthetic timings were 26.06 → 15.89 ns per layer call and 8.02 → 4.55 ns per waypoint event. [Replay](BENCHMARK-v18-offline.md) |
| **Sodium section expiry and uneven update work.** Cleanup scanned fresh section entries, and map writers, uploads and Sodium chunk updates could occupy the same frame. | `sectionExpiry` removes the expired prefix in timestamp order and stops at the first fresh entry. A synthetic 512-fresh-entry check took 869.67 → 5.67 ns per cleanup. `framePacing` adjusts the pinned map and chunk work budgets while allowing updates to continue. The combined headless pacing/FBO trial improved travel mean FPS from 245.28 → 261.00 and 248.20 → 274.32 in the two adjacent pairs. Smaller budgets can delay visible map or chunk updates. [Expiry replay](BENCHMARK-v18-offline.md), [pacing and FBO trial](BENCHMARK-0.10-framepacing-fbo-1231.md) |
| **Repeated preparation and visibility tests.** MTR decoded map runs on read, and a camera could repeat identical box queries. | `asyncMapLight` prepares immutable MTR tile, Xaero height, and light-mask inputs in bounded background work. Misses run synchronously. `frameVisibility` reuses exact per-view queries and gives Flywheel a separate sphere test cache. Warm replays took 17.45 → 8.59 μs per MTR tile read and 13.81 → 10.45 ns per box query. The first tile window had 45 synchronous misses in 128 reads. Independent live gains for Xaero height packing, light masks, and Flywheel remain unmeasured. [Structural replay](BENCHMARK-v19-offline.md) |
| **Opt-in HUD and map allocation cuts.** The drone HUD built a lookup string, and the Xaero “being written” path allocated height storage eagerly. | `droneHudKey` avoids the redundant key construction. `xaeroLazyHeights` defers allocation until access. Neither targeted allocation stack appeared in the sampled treatment windows. HUD crops varied in both control and treatment, and active FPV visual parity remains open. Both switches default off. |
| **Curios cache-key assembly.** Even a same-tick cache hit formatted and joined the item’s component values. | `curioKey` retains the component formatters and cache-key equality while reducing intermediate join allocations for the Superb Warfare parachute. The eight-component same-tick fixture fell from 3,568 to 1,288 bytes per call. The live distribution of component counts is unknown. [Key replay](CURIO-KEY.md) |
| **Sodium sprite-list iteration.** The render path created an iterator per nonempty region list. | `spriteWalk` uses the pinned byte-array order and preserves each section lookup and sprite mark. The diagnostic window identified the call path but had 24 major faults. It supplies no frame-time estimate. [Sprite walk](SPRITE-WALK.md) |
| **Sodium Extra culling argument allocation.** The injected argument adapter constructed a wrapper in every queue visit. | `sodiumExtraCullArgs` passes primitive direction and frame values and preserves the vertical mask. Headless treatment arms hit the new path and had lower travel allocation but worse travel 1% lows than their paired controls. Stationary mean FPS drifted 15.16% between controls, above the 10% gate, and travel exceeded the clock-alignment bound (4.72 ms vs 3 ms). The switch remains off. [Wave 6](WAVE-6.md) |

In the post-restart headless comparison of `fogCubicSampler`,
`sbwResolverNoToString`, and `quartCacheFastPath`, both stationary treatments
engaged all three hooks. Mean FPS rose **15.92% and 23.34%** and render
allocation fell **13.76% and 10.93%** in the adjacent pairs. Stationary
control drift was **3.53%** for mean FPS. The 1% lows moved in opposite
directions and had **41.60%** control drift. Travel mean FPS drifted **14.65%**
between controls, so the travel result is inconclusive. The four 25-second
windows per mode used an earlier build, Java 25 with G1, and held other
switches fixed. These figures describe that specific comparison.

Separately, the owner reported roughly **220 FPS without screenshare** and
**180 FPS with screenshare** in live multiplayer, with apparently stable
frame rate. This was an informal observation without a matched control or a
recorded switch-by-switch comparison. Broader hardware performance, audible
playback in the headless setup, and combined-default gameplay parity are
unverified.

## Build the JAR

Use a full **JDK 21** and **Python 3.11+**. The checked-in wrapper selects
Gradle 8.8. The hosted setup uses a writable checkout and network access to
Mojang, NeoForge, Maven Central, Modrinth, and Gradle. It stages NeoForge’s patched client
and Minecraft SRG JAR outside any installed game instance. The mod fixture
lock lists the exact public downloads and their SHA-256 values. The setup
fails if a required download, digest, or generated JAR is missing.

Run from a fresh checkout to reproduce the headless build:

```sh
python3 -IB tools/stage-ci-build.py
export PRISM_HOME="$PWD/build/ci-minecraft"
export MOD_FIXTURE_DIR="$PWD/build/ci-roster/mods"
./gradlew build test jar --no-daemon --max-workers=2
python3 -IB tools/check-jar.py
```

With the existing local Prism library and metadata tree, use
`PRISM_HOME` (default `$HOME/.local/share/PrismLauncher`) and leave
`MOD_FIXTURE_DIR` unset to use `build/inworld-lzvazt2z/mods`. That route
requires the patched client, the Minecraft SRG JAR, NeoForge Universal
with bundled MixinExtras, the pinned mod JARs, and the extracted XaeroLib
fixture. `MTS_JAR` can override the Immersive Vehicles compile input.
Run `./gradlew test jar benchJar --offline --no-daemon --max-workers=2`
with the wrapper distribution already cached. The additional
`python3 -IB tools/generate_rewires.py --check` uses the full reduced
roster and its manifest. The hosted build needs only the staged compile
and Java test inputs. Earlier private benchmark procedures are available in
the previous README in local history (`git show ffa90ff:README.md`).

The installable file is `build/libs/iliekguns67-client-opt-2.0.0-poc.jar`.
The separately built `worldprobe.jar` is used for local measurements.
`tools/check-jar.py` checks the client-only Mixin list, metadata and
package separation.

[GitHub Actions](.github/workflows/build.yml) runs the build and tests on
Ubuntu with Java 21. Download `iliekguns67-client-opt` from the run’s
Artifacts section. A pushed `v*` tag attaches the verified JAR to its
existing GitHub Release, or creates a draft prerelease with the asset if
one does not exist. Publish only from an owner-approved source snapshot.
The current local history is held for publication review.
