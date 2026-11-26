# Renderer architecture

SwiftDraw attaches to the Minecraft 26.3 client at the points where vanilla measures text, extracts render state and chooses an existing draw or particle layer. The owning renderer still selects the pipeline, draws the geometry and presents the frame. The optimization at each call site depends on what the caller can prove about the input.

## Startup and lifetime

`SwiftDrawMixinPlugin` reads the configuration before Fabric applies client mixins. It records the effective module states, including the four overrides for ImmediatelyFast. `SwiftDrawClient` then registers the diagnostics command if enabled. The lifecycle mixin is always active. [Configuration and compatibility](../src/main/java/no/julian/swiftdraw/config) · [Module and key reference](../README.md#configuration)

| Event | Effect on render data |
| --- | --- |
| Resource pack reload starts or completes | Advance the resource/font generation. Listeners discard prepared text, width results, map decorations and uploaded-pixel snapshots. |
| Font provider invalidates independently | Clear prepared text and width caches so a changed font option takes effect. |
| Client changes or detaches a level | Advance the level generation and release world-dependent cache entries. |
| Map texture manager resets or an instance replaces its data | Drop the associated upload history. An atlas upload also invalidates cached decoration sprites. |
| A frame returns without presenting | Clear the frame-time baseline so an interval spanning that gap does not enter the diagnostics window. |

## GUI and text

Each GUI node accumulates a bounding rectangle as elements enter its lists. A disjoint query can skip checking those lists. An intersecting query still uses Minecraft’s ordered scan. An unknown screen-area type expands the bounds conservatively because another mod may move it between calls. GUI glyph vertices can also share an identity matrix when the render thread writes a recognized vanilla glyph directly into a buffer. Nested calls take the ordinary allocation path. [GUI implementation](../src/main/java/no/julian/swiftdraw/gui/GuiRenderAccel.java)

World text and GUI text share a bounded store of prepared layouts. The key captures the font, glyph sequence, style, position, colors and preparation flags. Hits reuse the prepared result. Limits cover both the number of layouts and the number of retained glyphs, effects and empty areas. Eligibility checks let the original font operation handle dynamic text, obfuscated glyphs and unsupported font providers. [Text implementation](../src/main/java/no/julian/swiftdraw/text)

Width measurement has a separate cache for repeated name tags and sign lines. The sign path can skip a submission when it establishes that the line produces no visible marks and has no background. Underlining, strikethrough or a resource pack’s visible whitespace glyph can make an otherwise blank line draw something.

## Framed maps

A map texture and its markers change independently. SwiftDraw handles them at different points in the frame. [Map implementation](../src/main/java/no/julian/swiftdraw/map)

1. **Packet handling.** A color patch takes the ordinary texture-update path. A packet without one can skip marking the texture dirty if the same manager and map data still own the texture and the current pixels match its last upload. A hash check precedes a byte-for-byte comparison.
2. **Marker extraction.** After Minecraft assigns the texture and handles pending uploads, the renderer can restore matching marker state into the destination’s own list. The snapshot checks the renderer, map data and marker revision or source sequence. A changed marker set goes through extraction again.
3. **Framed item selection.** During frame extraction, SwiftDraw defers the held map’s item-model lookup until Minecraft has checked its map data. A resolved map uses the map draw path. If the map data is missing, the original item-model resolver runs.

## Feature groups and particles

In a reorderable feature group, Minecraft searches its prepared-material list for an existing draw. At 16 entries SwiftDraw starts indexing the first occurrence of each material using vanilla equality. Minecraft’s own grouping and sorting decisions still apply, including the draw boundaries used by Lightshade’s shadow replay. [Material index](../src/main/java/no/julian/swiftdraw/feature/FeatureMaterialIndex.java)

Each quad particle render state remembers its most recently used layer and storage. Consecutive additions to the same layer can skip a map lookup. A different layer, a changed map size or a state clear sends the next addition through the map so a removed storage entry cannot be reused. [Particle layer cache](../src/main/java/no/julian/swiftdraw/feature/ParticleLayerCache.java)

## Diagnostics and measurement

The client collects up to 240 intervals between consecutive presentations. The HUD shows their average and 95th percentile and refreshes its label roughly twice per second. The command also exposes per-module counters, which can identify whether a fixture exercised a particular shortcut. [Diagnostics](../src/main/java/no/julian/swiftdraw/diag)

The benchmark observer is a separate client mod. In visual mode it fixes camera and animation inputs and compares decoded RGBA pixels, including a map decoration update. Performance mode uses the normal render loop and records frame intervals, stage timings, allocations and garbage collection. Each comparison pairs profiles that differ by SwiftDraw. [Running the benchmark](../CONTRIBUTING.md#running-the-vulkan-benchmark)
