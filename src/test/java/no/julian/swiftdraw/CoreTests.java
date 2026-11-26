package no.julian.swiftdraw;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.ZipFile;
import javax.imageio.ImageIO;
import no.julian.swiftdraw.config.SwiftDrawConfig;
import no.julian.swiftdraw.config.SwiftDrawMixinPlugin;
import no.julian.swiftdraw.diag.SwiftDrawStats;
import no.julian.swiftdraw.lifecycle.RenderGeneration;

public final class CoreTests {
    private static final String MIXIN_PACKAGE = "no.julian.swiftdraw.mixin.";
    private static final Set<String> OPT_IN_MODULES = Set.of("diagnostics.hud", "features.fastMaterialLookup");

    private CoreTests() {
    }

    public static void main(String[] args) throws IOException {
        testConfig();
        testMixinSelection();
        testGeneration();
        testLevelDetach();
        testStats();
        if (args.length == 2) testPackagedIcon(Path.of(args[0]), args[1]);
        System.out.println("SwiftDraw core tests passed.");
    }

    private static void testConfig() throws IOException {
        SwiftDrawConfig.setActive(null);
        check(!SwiftDrawConfig.get().isHudEnabled(), "Bare Java config defaults");
        Path directory = Files.createTempDirectory("swiftdraw-config-tests");
        Path path = directory.resolve("swiftdraw.json");
        try {
            SwiftDrawConfig defaults = SwiftDrawConfig.loadFrom(path);
            check(Files.isRegularFile(path), "Initial file was written");
            check(defaults.maxTextLayoutEntries == 4096 && defaults.maxTextWidthEntries == 4096
                && defaults.maxMapDecorationEntries == 1024 && defaults.maxTextLayoutGlyphBudget == 262144, "Default cache capacities");
            for (String module : SwiftDrawConfig.MODULE_IDS) {
                check(defaults.isModuleEnabled(module) == !OPT_IN_MODULES.contains(module), "Default " + module);
            }
            check(!defaults.isModuleEnabled("unknown.module"), "Unknown module");

            Files.writeString(path, """
                {
                  "guiLayerBoundsAccel": false,
                  "mapsCoalesceUploads": false,
                  "mapsDeferItemModel": false,
                  "guiTextCache": false,
                  "diagnosticsHud": true,
                  "featuresFastMaterialLookup": true,
                  "maxTextLayoutEntries": 32,
                  "maxTextLayoutGlyphBudget": 256,
                  "maxTextWidthEntries": 0,
                  "maxMapDecorationEntries": 8,
                  "futureOption": "ignored"
                }
                """);
            SwiftDrawConfig configured = SwiftDrawConfig.loadFrom(path);
            check(!configured.isModuleEnabled("gui.layerBoundsAccel"), "GUI override");
            check(!configured.isModuleEnabled("maps.coalesceUploads"), "Map override");
            check(!configured.isModuleEnabled("maps.deferItemModel") && !configured.isModuleEnabled("gui.textCache"),
                "Item model and GUI text overrides");
            check(configured.isHudEnabled() && configured.isModuleEnabled("diagnostics.hud"), "HUD override");
            check(configured.isModuleEnabled("features.fastMaterialLookup"), "Material index can be enabled explicitly");
            check(configured.textCacheWidth, "Missing fields keep defaults");
            check(configured.maxTextLayoutEntries == 32 && configured.maxTextWidthEntries == 0
                && configured.maxMapDecorationEntries == 8 && configured.maxTextLayoutGlyphBudget == 256, "Capacity overrides");

            configured.setHudEnabled(false);
            check(!configured.isHudEnabled(), "Disable HUD in memory");
            check(configured.disabledReasons().containsKey("diagnostics.hud"), "Runtime HUD reason");
            configured.setHudEnabled(true);
            check(configured.isHudEnabled(), "Enable HUD in memory");
            check(!configured.disabledReasons().containsKey("diagnostics.hud"), "Clear runtime HUD reason");
            configured.recordDisabledReason("gui.layerBoundsAccel", "Disabled in config");
            check(configured.disabledReasons().get("gui.layerBoundsAccel").equals("Disabled in config"), "Recorded reason");
            try {
                configured.disabledReasons().clear();
                throw new AssertionError("The disabled-reason map is mutable");
            } catch (UnsupportedOperationException expected) {
                check(!configured.disabledReasons().isEmpty(), "Disabled reasons retained");
            }

            for (String malformed : new String[] {"{", "{}", "null", "{\"maxTextWidthEntries\":1.5}",
                    "{\"maxTextWidthEntries\":-1}", "{\"guiLayerBoundsAccel\":\"false\"}",
                    "{\"maxTextWidthEntries\":2147483648}", "{/* comment */}"}) {
                Files.writeString(path, malformed);
                SwiftDrawConfig fallback = SwiftDrawConfig.loadFrom(path);
                check(fallback.guiLayerBoundsAccel && fallback.maxTextWidthEntries == 4096,
                    "Invalid or empty config uses defaults: " + malformed);
                check(Files.readString(path).equals(malformed), "Existing config was preserved");
            }
        } finally {
            Files.deleteIfExists(path);
            Files.delete(directory);
            SwiftDrawConfig.setActive(null);
        }
    }

    private static void testMixinSelection() {
        SwiftDrawConfig config = new SwiftDrawConfig();
        SwiftDrawConfig.setActive(config);
        SwiftDrawMixinPlugin plugin = new SwiftDrawMixinPlugin();
        try {
            plugin.onLoad("no.julian.swiftdraw.mixin");
            check(config.disabledReasons().get("diagnostics.hud").equals("Disabled in config"), "Config HUD reason");
            check(applies(plugin, "GuiHudMixin"), "HUD can be enabled by command");
            check(!applies(plugin, "RenderTypeFeatureGroupMixin"), "Material index installs no mixin by default");
            config.featuresFastMaterialLookup = true;
            check(applies(plugin, "RenderTypeFeatureGroupMixin"), "Material index mixin applies on opt-in");
            config.diagnosticsCommand = false;
            check(!applies(plugin, "GuiHudMixin"), "HUD without command or startup opt-in");
            config.setHudEnabled(true);
            check(applies(plugin, "GuiHudMixin"), "HUD with startup opt-in");

            check(applies(plugin, "ItemFrameRendererMixin") && applies(plugin, "GuiTextRenderStateMixin"),
                "Item model and GUI text optimizations apply by default");
            config.mapsDeferItemModel = false;
            check(!applies(plugin, "ItemFrameRendererMixin"), "Item model optimization disables independently");
            config.mapsCoalesceUploads = false;
            check(applies(plugin, "MapPacketMixin"), "Map decoration invalidation works without upload coalescing");
            check(applies(plugin, "MapDecorationDataMixin") && applies(plugin, "MapDecorationAtlasMixin"),
                "Decoration hooks apply independently");
            check(!applies(plugin, "MapTextureResetMixin") && !applies(plugin, "MapTextureUploadMixin"), "No map-upload reset hook when coalescing is disabled");
            config.mapsCacheDecorations = false;
            check(!applies(plugin, "MapPacketMixin") && !applies(plugin, "MapRendererMixin"), "Both map modules disabled");
            config.mapsCoalesceUploads = true;
            check(applies(plugin, "MapPacketMixin") && applies(plugin, "MapTextureResetMixin"), "Map upload hooks apply together");

            config.textCacheLayout = false;
            check(applies(plugin, "FontProviderInvalidationMixin"), "Font invalidation with only width caching");
            config.signsSkipBlankLines = false;
            check(applies(plugin, "AbstractSignRendererMixin"), "Sign width optimization works without blank skipping");
            check(!applies(plugin, "SignFontGlyphMixin"), "Font glyph invoker only supports blank skipping");
            config.textCacheWidth = false;
            check(applies(plugin, "FontProviderInvalidationMixin"), "GUI text also depends on font invalidation");
            config.guiTextCache = false;
            check(!applies(plugin, "GuiTextRenderStateMixin"), "GUI text can be disabled independently");
            check(!applies(plugin, "FontProviderInvalidationMixin"), "No font invalidation when text caches are disabled");
            config.textCacheLayout = true;
            check(applies(plugin, "FontProviderInvalidationMixin"), "Font invalidation with only layout caching");
            check(!applies(plugin, "AbstractSignRendererMixin")
                && !applies(plugin, "SubmitNodeCollectionMixin"), "Both sign-related modules disabled");
            config.signsSkipBlankLines = true;
            check(applies(plugin, "AbstractSignRendererMixin") && applies(plugin, "SignFontGlyphMixin"), "Blank sign hooks apply together");

            config.guiLayerBoundsAccel = false;
            check(!applies(plugin, "GuiRenderStateMixin") && !applies(plugin, "GuiNodeBoundsMixin"), "GUI bounds hooks disable together");
            config.guiTextPoseReuse = false;
            config.textCacheLayout = false;
            config.featuresFastMaterialLookup = false;
            config.particlesFastLayerLookup = false;
            check(!applies(plugin, "GuiTextGlyphMixin") && !applies(plugin, "TextFeatureRendererMixin")
                && !applies(plugin, "RenderTypeFeatureGroupMixin") && !applies(plugin, "QuadParticleRenderStateMixin"),
                "Standalone modules disable their mixins");
            check(applies(plugin, "MinecraftLifecycleMixin"), "Lifecycle always applies");
            check(!applies(plugin, "UnknownMixin"), "Unknown mixin rejected");
        } finally {
            SwiftDrawConfig.setActive(null);
        }
    }

    private static boolean applies(SwiftDrawMixinPlugin plugin, String name) {
        return plugin.shouldApplyMixin("", MIXIN_PACKAGE + name);
    }

    private static void testGeneration() {
        RenderGeneration.resetForTests();
        AtomicInteger resourceNotices = new AtomicInteger();
        AtomicInteger levelNotices = new AtomicInteger();
        RenderGeneration.onResourceReload(() -> {
            throw new IllegalStateException("Intentional listener failure");
        });
        RenderGeneration.onResourceReload(() -> {
            check(RenderGeneration.resourceGeneration() == 1, "Resource listener sees a new generation");
            check(RenderGeneration.fontGeneration() == 1, "Font listener sees a new generation");
            resourceNotices.incrementAndGet();
        });
        RenderGeneration.onLevelChange(() -> {
            check(RenderGeneration.levelGeneration() == 1, "Level listener sees a new generation");
            levelNotices.incrementAndGet();
        });

        RenderGeneration.advanceResourceGeneration();
        check(resourceNotices.get() == 1 && levelNotices.get() == 0, "Resource notification is isolated");
        RenderGeneration.advanceLevelGeneration();
        check(resourceNotices.get() == 1 && levelNotices.get() == 1, "Level notification is isolated");
        RenderGeneration.resetForTests();
        check(RenderGeneration.resourceGeneration() == 0 && RenderGeneration.levelGeneration() == 0
            && RenderGeneration.fontGeneration() == 0, "Generation reset");
        RenderGeneration.advanceResourceGeneration();
        RenderGeneration.advanceLevelGeneration();
        check(resourceNotices.get() == 1 && levelNotices.get() == 1, "Listeners were cleared");
        RenderGeneration.resetForTests();
    }

    private static void testLevelDetach() {
        RenderGeneration.resetForTests();
        AtomicInteger clears = new AtomicInteger();
        RenderGeneration.onLevelChange(clears::incrementAndGet);
        RenderGeneration.onLevelDetach(true); // The level field still belongs to play before clearClientLevel writes null.
        check(RenderGeneration.levelGeneration() == 1 && clears.get() == 1, "Reconfiguration clears the play level");
        RenderGeneration.onLevelDetach(false); // Disconnect from the configuration screen.
        check(RenderGeneration.levelGeneration() == 1 && clears.get() == 1, "Configuration disconnect has no level to clear");
        RenderGeneration.resetForTests();
    }

    private static void testStats() {
        SwiftDrawStats.reset();
        SwiftDrawStats.recordTextLayoutHit();
        SwiftDrawStats.recordTextLayoutMiss();
        SwiftDrawStats.recordTextLayoutBypass();
        SwiftDrawStats.recordTextWidthHit();
        SwiftDrawStats.recordTextWidthMiss();
        SwiftDrawStats.recordBlankSignLineSkipped();
        SwiftDrawStats.recordMapUploadSkipped();
        SwiftDrawStats.recordMapUploadExecuted();
        SwiftDrawStats.recordMapDecorationHit();
        SwiftDrawStats.recordMapDecorationMiss();
        SwiftDrawStats.recordMapItemModelSkipped();
        SwiftDrawStats.recordMapItemModelResolved();
        SwiftDrawStats.recordFeatureMaterialHit();
        SwiftDrawStats.recordFeatureMaterialMiss();
        SwiftDrawStats.recordGuiLayerShortcut();
        SwiftDrawStats.recordGuiLayerScanSkipped();
        SwiftDrawStats.recordGuiGlyphPoseReused();
        SwiftDrawStats.recordGuiTextCacheHit();
        SwiftDrawStats.recordGuiTextCacheMiss();
        SwiftDrawStats.recordGuiTextCacheBypass();
        SwiftDrawStats.recordParticleLayerFastHit();
        SwiftDrawStats.recordParticleLayerSlowLookup();

        SwiftDrawStats.recordFrameTimeNs(0);
        SwiftDrawStats.recordFrameTimeNs(-1);
        check(SwiftDrawStats.snapshot().frameSamples() == 0, "Invalid frame intervals ignored");
        for (int milliseconds = 1; milliseconds <= 241; milliseconds++) {
            SwiftDrawStats.recordFrameTimeNs(milliseconds * 1_000_000L);
        }
        SwiftDrawStats.Snapshot snapshot = SwiftDrawStats.snapshot();
        check(snapshot.textLayoutHits() == 1 && snapshot.textLayoutMisses() == 1 && snapshot.textLayoutBypasses() == 1,
            "Layout counters");
        check(snapshot.textWidthHits() == 1 && snapshot.textWidthMisses() == 1 && snapshot.blankSignLinesSkipped() == 1,
            "Width and sign counters");
        check(snapshot.mapUploadsSkipped() == 1 && snapshot.mapUploadsExecuted() == 1
            && snapshot.mapDecorationHits() == 1 && snapshot.mapDecorationMisses() == 1, "Map counters");
        check(snapshot.mapItemModelsSkipped() == 1 && snapshot.mapItemModelsResolved() == 1, "Item model counters");
        check(snapshot.featureMaterialHits() == 1 && snapshot.featureMaterialMisses() == 1
            && snapshot.particleLayerFastHits() == 1 && snapshot.particleLayerSlowLookups() == 1, "Feature and particle counters");
        check(snapshot.guiLayerShortcuts() == 1 && snapshot.guiLayerScansSkipped() == 1 && snapshot.guiGlyphPosesReused() == 1,
            "GUI counters");
        check(snapshot.guiTextCacheHits() == 1 && snapshot.guiTextCacheMisses() == 1
            && snapshot.guiTextCacheBypasses() == 1, "GUI text counters");
        check(snapshot.frameSamples() == 240 && snapshot.avgFrameMs() == 121.5
            && snapshot.p95FrameMs() == 229, "Rolling mean and nearest-rank p95");

        SwiftDrawStats.reset();
        check(SwiftDrawStats.snapshot().frameSamples() == 0 && SwiftDrawStats.snapshot().textLayoutHits() == 0,
            "Statistics reset");
        check(SwiftDrawStats.snapshot().mapItemModelsSkipped() == 0 && SwiftDrawStats.snapshot().guiTextCacheBypasses() == 0,
            "New counters reset");
        check(snapshot.frameSamples() == 240 && snapshot.textLayoutHits() == 1, "Old snapshot remains immutable");

        SwiftDrawStats.recordPresentation(0);
        SwiftDrawStats.recordPresentation(5_000_000);
        SwiftDrawStats.clearPresentationBaseline();
        SwiftDrawStats.recordPresentation(500_000_000);
        check(SwiftDrawStats.snapshot().frameSamples() == 1 && SwiftDrawStats.snapshot().avgFrameMs() == 5,
            "Frame intervals do not span a skipped presentation");
        SwiftDrawStats.reset();
    }

    private static void testPackagedIcon(Path jarPath, String name) throws IOException {
        try (var jar = new ZipFile(jarPath.toFile()); var input = jar.getInputStream(jar.getEntry(name))) {
            var icon = ImageIO.read(input);
            check(icon != null && icon.getWidth() > 0 && icon.getHeight() > 0, "The packaged icon must decode as a PNG");
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
