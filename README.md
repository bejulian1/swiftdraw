<p align="center">
  <img src="docs/images/banner.png" alt="SwiftDraw 0.1.0 — Immediate-Mode &amp; CPU Render Optimizer for Minecraft 26.3 · Fabric + Vulkan" width="100%">
</p>

**SwiftDraw** reduces the CPU work Minecraft repeats when it draws text, maps, GUI layers and particles. A wall of signs can reuse glyph layouts and line widths across frames. A framed map can keep its uploaded pixels when only a marker moves. Each optimization has its own switch, and the client can show which ones are doing work in your world.

## Installation and compatibility

1. Create a Minecraft **26.3** client instance with **Java 25+**, **Fabric Loader 0.19.5+** and **Fabric API** (tested with **0.164.0+26.3**).
2. Put `swiftdraw-0.1.0.jar` in the instance’s `mods/` folder and launch the game.
3. Enter `/swiftdraw status` in chat to see the loaded version and active module count.

SwiftDraw runs with the vanilla Vulkan renderer or alongside **Sodium `0.9.3-beta.1+mc26.3`** and **Lightshade `0.0.1`**. Both are optional. When Fabric detects **ImmediatelyFast**, SwiftDraw automatically turns off GUI glyph pose reuse, GUI text caching, world text layout caching and map upload coalescing for that session. Use `/swiftdraw modules` to see the reason beside each affected module.

## In-game captures

These are real Minecraft 26.3 Vulkan screenshots from an NVIDIA GeForce RTX 2080 at 1280 × 720. Each SwiftDraw capture was **bit-exact to the vanilla renderer with the same Fabric benchmark observer** in Round 4. Each comparison found **0 changed pixels** across all four RGBA channels. Round 6 repeated the comparison and matched all five captures, including both map checkpoints. Select a scene to open the original PNG.

| Signs · 240 signs and a 15-row sidebar | Maps · 120 distinct framed maps |
| --- | --- |
| [![Sign fixture with the scoreboard visible](docs/images/scene-signs.png)](docs/images/scene-signs.png) | [![Framed maps in the map fixture](docs/images/scene-maps.png)](docs/images/scene-maps.png) |
| **Hall · 160 chests, 32 banners and 16 enchanting tables** | **Crowd · 180 mobs and 12 particle emitters** |
| [![Block-entity hall fixture](docs/images/scene-hall.png)](docs/images/scene-hall.png) | [![Mob and particle crowd fixture](docs/images/scene-crowd.png)](docs/images/scene-crowd.png) |

## Benchmarks (RTX 2080 · Vulkan)

Round 6 used 1280 × 720, VSync off, NVIDIA driver 610.43.02 and a 6-second warmup followed by a 12-second scoring window. Each percentage is the median of two paired changes when adding SwiftDraw 0.1.0 to the same control.

### Vanilla renderer

| Scene | Average FPS | 1% low FPS | Allocation rate | Total GC pause time |
| --- | ---: | ---: | ---: | ---: |
| Signs | +76.3% | +70.1% | −52.3% | −32.1% |
| Maps | +7.8% | +45.9% | +5.8% | −35.6% |
| Hall | −4.2% | −2.9% | +2.7% | −6.7% |
| Crowd | −2.0% | −6.8% | +3.8% | +17.2% |

The material index was enabled in these runs. `featuresFastMaterialLookup` now defaults to `false` because vanilla copies each scissor state and compares it by identity, leaving the index without hits in stock groups.

### Sodium and Lightshade Daylight

Both profiles ran Sodium 0.9.3-beta.1+mc26.3 and Lightshade 0.0.1 with its built-in Daylight pack at default settings.

| Scene | Average FPS, control → SwiftDraw | Average FPS change | 1% low FPS | Median frame time (p50) |
| --- | ---: | ---: | ---: | ---: |
| Signs | 35 → 77 | +118.8% | +75.6% | −55.3% |
| Maps | 287 → 293 | +2.3% | +31.4% | −0.5% |

## Configuration

SwiftDraw creates `config/swiftdraw.json` inside the game instance on first launch. Edit the flat JSON object and restart the client to apply it. Module names in chat use dots. The file uses the corresponding camel-case keys below.

| Module in chat | JSON key | Default | What it does |
| --- | --- | --- | --- |
| `gui.layerBoundsAccel` | `guiLayerBoundsAccel` | `true` | Skip GUI overlap scans when a layer’s bounds rule out an intersection. |
| `gui.textPoseReuse` | `guiTextPoseReuse` | `true` | Reuse an identity matrix while writing eligible GUI glyph vertices. |
| `gui.textCache` | `guiTextCache` | `true` | Reuse prepared GUI text when the text and drawing parameters match. |
| `text.cacheLayout` | `textCacheLayout` | `true` | Reuse eligible world text layouts, including outlines. |
| `text.cacheWidth` | `textCacheWidth` | `true` | Reuse width measurements for eligible sign lines and name tags. |
| `signs.skipBlankLines` | `signsSkipBlankLines` | `true` | Skip submitting sign lines with no visible glyph, decoration or background. |
| `maps.coalesceUploads` | `mapsCoalesceUploads` | `true` | Skip a redundant map texture update when a packet leaves the uploaded colors intact. |
| `maps.cacheDecorations` | `mapsCacheDecorations` | `true` | Reuse extracted map marker values while their sources are current. |
| `maps.deferItemModel` | `mapsDeferItemModel` | `true` | Skip resolving the default item model when an ordinary or glow frame displays a resolved vanilla filled map. |
| `features.fastMaterialLookup` | `featuresFastMaterialLookup` | `false` | Opt in to indexing prepared materials in larger feature groups when they can reuse equivalent bindings. |
| `particles.fastLayerLookup` | `particlesFastLayerLookup` | `true` | Reuse layer storage for consecutive quads in the same particle layer. |
| `diagnostics.command` | `diagnosticsCommand` | `true` | Register the client chat commands below. |
| `diagnostics.hud` | `diagnosticsHud` | `false` | Show average and 95th percentile frame time in the upper-right corner. |

| Cache limit | Default | Unit |
| --- | ---: | --- |
| `maxTextLayoutEntries` | 4096 | Prepared layouts shared by GUI and world text |
| `maxTextLayoutGlyphBudget` | 262144 | Retained glyphs, effects and empty hit-test areas across those layouts |
| `maxTextWidthEntries` | 4096 | Cached text width measurements for sign lines and name tags |
| `maxMapDecorationEntries` | 1024 | Map decoration snapshots |

Cache limits accept nonnegative integers. Zero disables the corresponding cache. Missing keys use their defaults. If a known value has the wrong type or a limit is invalid, SwiftDraw logs a warning and uses defaults for that launch.

## Client commands

| Command | Result |
| --- | --- |
| `/swiftdraw` or `/swiftdraw status` | Show the version, active module count and detected Sodium and Lightshade versions. |
| `/swiftdraw modules` | List each module’s effective state and the recorded reason for disabling it. |
| `/swiftdraw stats` | Show recent frame times, cache hits, misses, bypasses and work skipped by module. |
| `/swiftdraw reset` | Clear diagnostics counters and frame samples. |
| `/swiftdraw hud on` or `/swiftdraw hud off` | Toggle the frame-time display for this session. Set `diagnosticsHud` for a persistent preference. |

## Build, test and benchmark

With Python 3.11+, JDK 25, a populated Minecraft 26.3 Prism Launcher cache and Fabric API in place, run these commands from the repository root.

```sh
python3 tools/build.py     # build/swiftdraw-0.1.0.jar
python3 tools/test.py      # Java tests, translations and packaged JAR checks
```

The separate Vulkan benchmark compares the same scene with and without SwiftDraw. It requires a desktop session and a populated Fabric Loom cache. The contributor guide lists the cache paths, GPU options and commands for both profile pairs. [Run the benchmark](CONTRIBUTING.md#running-the-vulkan-benchmark) · [Renderer architecture](docs/ARCHITECTURE.md)

## Community and license

Bug reports, visual comparisons and measurements from other hardware are welcome. [Contributing](CONTRIBUTING.md) · [Code of conduct](CODE_OF_CONDUCT.md) · [Private security reports](SECURITY.md) · [Changelog](CHANGELOG.md)

SwiftDraw is MIT licensed, © 2026 Julian. Minecraft and third-party mods remain the works of their respective authors. [License](LICENSE)
