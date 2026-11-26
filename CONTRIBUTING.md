# Contributing to SwiftDraw

A screenshot pair can show that a glyph disappeared. A frame-time trace can show whether a lower frame rate came from the same scene. Both make good contributions. For bugs or proposals, open the matching GitHub issue form. Include the mod versions, GPU, driver, renderer and steps another player can repeat. [Code of conduct](CODE_OF_CONDUCT.md) · [Private security reports](SECURITY.md)

## Build and test locally

Use Python 3.11 or newer and a full JDK 25. The release build calls `javac` directly and reads its dependencies from disk.

1. Launch Minecraft 26.3 with Fabric Loader 0.19.5 in Prism Launcher once to populate its client, libraries and metadata cache.
2. Put `fabric-api-0.164.0+26.3.jar` in a local `libs/` directory or point `SWIFTDRAW_MODS` at the directory containing it. The build also searches the `mods/` directories of local Prism instances.
3. Set `JAVA_HOME` if JDK 25 is outside the usual locations. Set `SWIFTDRAW_PRISM_CACHE` if Prism’s data directory is outside its usual location. It should contain `libraries/` and `meta/`.

```sh
python3 tools/build.py
python3 tools/test.py
```

The build writes `build/swiftdraw-0.1.0.jar`, compiling with selected lint checks and warnings treated as errors. The test runner compiles and runs the Java test entry points, compares English and Norwegian translation keys and placeholders, and inspects the release archive. To try the result, copy the JAR to a test client’s `mods/` directory alongside Fabric API.

To stage a distribution, run `python3 tools/deliver.py`. It tests a staged copy and writes the JAR and `SWIFTDRAW-SHA256SUMS.txt` together in a versioned, digest-named directory under `dist/`. Use `--to DIRECTORY` to choose the parent.

## Running the Vulkan benchmark

Use a Linux Vulkan desktop, JDK 25 and the Gradle wrapper in `bench/`. The runner launches Loom offline. On a fresh machine, first populate the wrapper, Loom and client caches with an online build. Install Pillow for the visual comparisons.

```sh
export JAVA_HOME=/path/to/jdk-25
export GRADLE_USER_HOME="$HOME/.gradle"
export SWIFTDRAW_MODS=/path/to/mods
(cd bench && ./gradlew build configureClientLaunch)
python3 tools/build.py
```

The following Bash example runs both profiles with the same Fabric API and desktop settings. Set the expected device to the adapter reported by Vulkan. On the RTX 2080 workstation, `--vulkan-desktop` additionally selects NVIDIA’s ICD and the X11 display at `:0`.

```bash
common=(--java-home "$JAVA_HOME" --gradle-home "$GRADLE_USER_HOME"
        --fabric-api-jar "$SWIFTDRAW_MODS/fabric-api-0.164.0+26.3.jar"
        --expected-device "RTX 2080" --reps 2)

python3 tools/run_bench.py "${common[@]}" --mode visual --verify-control
python3 tools/run_bench.py "${common[@]}" --mode perf
```

For a shader comparison, supply the pinned Sodium and Lightshade JARs alongside Fabric API in the selected directory. Both profiles use Lightshade Daylight with default settings. Only the full stack includes SwiftDraw.

```bash
stack=(--profiles shader-control,full-stack
       --sodium-jar "$SWIFTDRAW_MODS/sodium-fabric-0.9.3-beta.1+mc26.3.jar"
       --lightshade-jar "$SWIFTDRAW_MODS/lightshade-shader-loader-0.0.1.jar")

python3 tools/run_bench.py "${common[@]}" "${stack[@]}" --mode visual
python3 tools/run_bench.py "${common[@]}" "${stack[@]}" --mode perf
```

Keep the game window focused and at a fixed size. The runner creates a fresh seed-263 world for each profile and reverses launch order on even repetitions. By default it runs signs, maps, hall and crowd at 1280 × 720 with a 10-second warmup and a 20-second score. For the Round 4 performance settings, add `--settle-ticks 70 --warmup-sec 6 --score-sec 12`. Use `--scenes signs` for a focused run.

Each run writes a new directory under `bench/build/results/`. For visual changes, check `comparisons.json` for the changed-pixel count and bounds, including the map decoration checkpoint. For timings, report the baseline, repetitions, resolution, driver and measurement window alongside `summary.csv`. Keep regressions visible. The per-run manifests record JAR hashes, and `frames.csv` contains individual frame intervals.

## Pull requests

Keep changes focused on the render path they affect. Explain the avoided work and the conditions that send a call through vanilla. For changes to timing or appearance, include the relevant paired benchmark or pixel comparison and the commands you ran. A cache change should account for resource reloads, level changes and inputs that can mutate. [Renderer architecture](docs/ARCHITECTURE.md)

For artwork, install Pillow and the DejaVu Sans font family. Run `python3 tools/icons.py` for the Fabric icon and `python3 tools/render_docs_images.py` for the README banner. The four scene PNGs come directly from verified in-game captures.
