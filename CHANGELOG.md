# Changelog

## 0.1.0

First release for the Minecraft 26.3 Fabric client.

- **Text and signs.** Reuse eligible world and GUI text layouts, cache repeated line widths and skip sign lines that produce no visible marks. Entry and glyph budgets bound retained text.
- **Maps.** Reuse marker state, avoid dirtying an unchanged map texture after marker-only updates and skip the default item-model resolution when a vanilla frame draws a resolved filled map.
- **GUI, features and particles.** Skip disjoint GUI layer scans, reuse eligible glyph matrices and reuse the last particle layer lookup. Material indexing for larger draw groups is opt-in.
- **Compatibility.** Support Sodium 0.9.3-beta.1+mc26.3 and Lightshade 0.0.1. Detect ImmediatelyFast at startup and disable overlapping modules.
- **Diagnostics.** Inspect effective module states, cache counters and frame-time samples in chat or enable an in-game frame-time HUD. Includes English and Norwegian Bokmål translations.
- **Verification.** A standalone Vulkan benchmark exercises signs, framed maps, a block-entity hall and a mob crowd. The README includes four RTX 2080 captures and paired Round 6 measurements for vanilla and Sodium with Lightshade Daylight. [Captures and results](README.md#in-game-captures)
