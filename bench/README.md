# SwiftDraw Vulkan benchmark

Both modes use the same Loom `runClient` observer and pinned Minecraft 26.3, Fabric Loader 0.19.5 and Fabric API 0.164.0+26.3. The performance runs use the normal client render loop. The observer creates a fresh seed-263 superflat fixture in every client. Keep the window focused and leave its size unchanged until the client exits.

Run the benchmark from the SwiftDraw root on a Linux Vulkan desktop. The SwiftDraw profiles use `build/swiftdraw-0.1.0.jar`.

Set `JAVA_HOME` to a JDK 25 installation and `GRADLE_USER_HOME` to a populated offline Gradle cache if they are outside their usual locations. Set `SWIFTDRAW_MODS` to the folder holding the pinned input mod JARs. Without it, the runner searches `libs/` and the mods folders under the local Prism Launcher data directory. Set `SWIFTDRAW_PRISM_CACHE` for a Prism data directory in a custom location. The commands below use the RTX 2080 X11 setup. Omit `--vulkan-desktop` to keep your desktop settings and pass `--expected-device` for a different GPU.

```bash
python3 tools/run_bench.py --vulkan-desktop --mode visual --scenes signs --profiles baseline,baseline
python3 tools/run_bench.py --vulkan-desktop --mode visual --reps 2 --verify-control
python3 tools/run_bench.py --vulkan-desktop --mode perf --reps 2
python3 tools/run_bench.py --vulkan-desktop --mode visual --profiles shader-control,full-stack --reps 2
python3 tools/run_bench.py --vulkan-desktop --mode perf --profiles shader-control,full-stack --reps 2
```

The runner defaults to 1280×720 and signs, maps, hall and crowd. Use `--scenes` to select a subset, `--resolution 1920x1080` for a larger render target, and `--warmup-sec` and `--score-sec` to change the 10-second warmup and 20-second score. The camera has a 20-second period. Results default to a fresh directory under `bench/build/results`. Visual comparisons require Pillow. Run `python3 tools/run_bench.py --help` for jar and cache path overrides.

The runner alternates which profile launches first on even repetitions. Each run installs exactly one Fabric API distribution in a disposable game directory. The shader profiles also verify that the pinned Lightshade build activates its built-in Daylight pack with default options. The runner copies the input mod JARs into each disposable game directory.

- `result.json` records device, client settings, fixture counts and run measurements. `manifest.json` records the pinned jar hashes and observer source hash.
- `frames.csv` stores intervals between acquired-surface presentation returns and per-frame stage wall and thread CPU times. The stage data includes separate inclusive and exclusive measurements. `gc.jfr` includes the score-window event and GC pauses.
- `comparisons.json`, `paired.csv` and `summary.csv` hold the paired rows and medians. Percent changes use the control as the denominator. A zero denominator or an unavailable metric leaves the percent field blank.
- Visual comparisons hash decoded RGBA pixels, compare both map checkpoints, and report changed pixels, bounding boxes and maximum channel errors. The runner exits with status 2 for pixel differences and status 1 if it produces zero comparisons. It records unpaired profiles in `comparisons.json`.
- `--verify-control` compares baseline repetitions 1 and 2 for each requested scene and records `controlExact` in `comparisons.json`. Use `--profiles baseline,baseline` to run only those controls.
- The runner pins the offline player identity and disables tutorial prompts, subtitles and bobbing. The visual observer hides the first-person hand, disables the tick-smoothed HUD vignette and fixes the camera, interpolation, banner and book animation inputs, crowd poses and particle placement. The HUD and sidebar remain visible.
- In visual shader profiles, the observer pins the Daylight animation clock in Lightshade's frame uniform. The benchmark uses the same Daylight shaders and preset in both profiles.

With `JAVA_HOME` and `GRADLE_USER_HOME` exported as needed, compile the observer offline.

```bash
cd bench
./gradlew --offline --no-daemon compileJava
```

## Bytecode signatures

These selectors were checked with JDK 25 `javap -p -c -s` against the pinned Prism client jar.

| Owner | Method or field |
| --- | --- |
| `RenderTypeFeatureRenderer$Group` | `getOrAddDraw(Lnet/minecraft/client/renderer/rendertype/RenderType;)Lnet/minecraft/client/renderer/StagedVertexBuffer$Draw;` |
| `PreparedRenderType` | `equals(Ljava/lang/Object;)Z` and `hashCode()I` use record components |
| `QuadParticleRenderState` | `add(Lnet/minecraft/client/particle/SingleQuadParticle$Layer;FFFFFFFFFFFFII)V`, `layers()Ljava/util/Set;`, `clear()V` and `particleCount:I` |
| `SubmitNodeCollection` | `submitNameTag(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/world/phys/Vec3;ILnet/minecraft/network/chat/Component;ZILnet/minecraft/client/renderer/state/level/CameraRenderState;)V` |
| `Minecraft` | `renderFrame(Z)V` calls `GpuSurface.present()V` after acquisition and command submission |
| `Camera` | `update(Lnet/minecraft/client/DeltaTracker;)V` calls `alignWithEntity(F)V` before building its frustum. Observer uses `setPosition(DDD)V` and `setRotation(FF)V`. |
| `GameRenderer` | `extract(Lnet/minecraft/client/DeltaTracker;Z)V`, `render()V` and `renderItemInHand(Lnet/minecraft/client/renderer/state/level/CameraRenderState;Lnet/minecraft/client/renderer/state/level/PlayerRenderState;Lcom/mojang/renderpearl/api/textures/GpuTextureView;)V` |
| `LevelRenderer` | `submitFeatures(Lnet/minecraft/client/renderer/state/level/LevelRenderState;Lnet/minecraft/client/renderer/SubmitNodeCollector;Z)V` |
| `GuiRenderer` | `render()V` |
| `ParticleEngine` | `extract(Lnet/minecraft/client/renderer/state/level/ParticlesRenderState;Lnet/minecraft/client/renderer/culling/Frustum;Lnet/minecraft/client/Camera;F)V` |
| `ParticlesRenderState` | `submit(Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V` |
| `BannerRenderer` | `extractRenderState(Lnet/minecraft/world/level/block/entity/BannerBlockEntity;Lnet/minecraft/client/renderer/blockentity/state/BannerRenderState;FLnet/minecraft/world/phys/Vec3;Lnet/minecraft/client/renderer/feature/ModelFeatureRenderer$CrumblingOverlay;)V` calls `Level.getGameTime()J` |
| `LightshadeRenderer` | `uploadFrame()V` writes wall-clock seconds to the first float argument of the first `put(Ljava/nio/ByteBuffer;FFFF)V` call |

The production call sites are `List.indexOf(Ljava/lang/Object;)I`, `Map.computeIfAbsent(Ljava/lang/Object;Ljava/util/function/Function;)Ljava/lang/Object;` and `Font.width(Lnet/minecraft/network/chat/FormattedText;)I`.

`RenderType.prepare` copies the live scissor at bytecode offsets 65–72. `ScissorState` exposes `enabled()`, `x()`, `y()`, `width()` and `height()`. `PreparedRenderType.draw` uses those getters at offsets 32–67, while record equality compares the scissor by identity. `Group.getOrAddDraw` searches only for reorderable groups and consolidatable primitive topologies at offsets 5–24. A hit returns the existing staged draw at 39–52. A miss chooses sorting at 64–86 from `sortOnUpload`, the transparency mode and projection type, then passes it to `appendDraw` at 102. Two render types with equivalent prepared bindings can require different sorting. The material index therefore uses vanilla equality and starts at 16 entries. Lightshade's prepared solid shadow replay filters draws by pipeline and ignores scene scissors. Preserving the staged draw boundaries also preserves that replay.

`QuadParticleRenderState.layers` returns the backing `HashMap.keySet()` at offsets 1–9. `clear` empties stored quads and resets the particle count while keeping the map. A retained view can remove storage during later extraction. The shortcut checks the map size on candidate hits, and a miss refreshes it after `computeIfAbsent`.

## File inventory

- Release code includes `FeatureMaterialIndex.java`, `ParticleLayerCache.java`, `RenderTypeFeatureGroupMixin.java`, `QuadParticleRenderStateMixin.java` and `SubmitNodeCollectionMixin.java`.
- Standalone unit tests are in `FeatureAndParticleTests.java`.
- The orchestrator is `tools/run_bench.py`.
- The benchmark build uses `build.gradle`, `settings.gradle`, `gradle.properties`, `gradlew`, `gradle/wrapper/gradle-wrapper.properties`, `gradle/wrapper/gradle-wrapper.jar` and `.gitignore`.
- The observer uses `BenchClient.java`, `BenchScene.java`, `FrameRecorder.java`, `fabric.mod.json` and `swiftdraw-bench.mixins.json`.
- The observer mixins are `BannerRendererMixin.java`, `CameraMixin.java`, `GameRendererMixin.java`, `GuiRendererMixin.java`, `LevelRendererMixin.java`, `LightshadeRendererMixin.java`, `MinecraftMixin.java`, `ParticleEngineMixin.java`, `ParticlesRenderStateMixin.java` and `QuadCountAccessor.java`.
