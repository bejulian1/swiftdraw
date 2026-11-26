package no.julian.swiftdraw.config;

import java.util.List;
import java.util.Set;
import net.fabricmc.loader.api.FabricLoader;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

public final class SwiftDrawMixinPlugin implements IMixinConfigPlugin {
    private static final String MIXIN_PACKAGE = "no.julian.swiftdraw.mixin.";
    private static final String IMMEDIATELY_FAST_REASON = "Disabled automatically: ImmediatelyFast is installed";

    @Override
    public void onLoad(String mixinPackage) {
        SwiftDrawConfig config = SwiftDrawConfig.get();
        for (String moduleId : SwiftDrawConfig.MODULE_IDS) {
            if (!config.isModuleEnabled(moduleId)) {
                config.recordDisabledReason(moduleId, "Disabled in config");
            }
        }

        FabricLoader loader = FabricLoader.getInstance();
        if (loader.isModLoaded("immediatelyfast")) {
            config.textCacheLayout = false;
            config.guiTextPoseReuse = false;
            config.guiTextCache = false;
            config.mapsCoalesceUploads = false;
            config.recordDisabledReason("text.cacheLayout", IMMEDIATELY_FAST_REASON);
            config.recordDisabledReason("gui.textPoseReuse", IMMEDIATELY_FAST_REASON);
            config.recordDisabledReason("gui.textCache", IMMEDIATELY_FAST_REASON);
            config.recordDisabledReason("maps.coalesceUploads", IMMEDIATELY_FAST_REASON);
        }

        System.getLogger("SwiftDraw").log(System.Logger.Level.INFO,
            "SwiftDraw compatibility status: Sodium {0}, Lightshade {1}",
            modStatus(loader, "sodium"), modStatus(loader, "lightshade"));
    }

    private static String modStatus(FabricLoader loader, String modId) {
        if (!loader.isModLoaded(modId)) {
            return "absent";
        }
        return loader.getModContainer(modId)
            .map(mod -> mod.getMetadata().getVersion().getFriendlyString())
            .orElse("present");
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        SwiftDrawConfig config = SwiftDrawConfig.get();
        return switch (mixinClassName) {
            case MIXIN_PACKAGE + "MinecraftLifecycleMixin" -> true;
            case MIXIN_PACKAGE + "GuiHudMixin" -> config.diagnosticsCommand || config.diagnosticsHud;
            case MIXIN_PACKAGE + "GuiRenderStateMixin", MIXIN_PACKAGE + "GuiNodeBoundsMixin" -> config.guiLayerBoundsAccel;
            case MIXIN_PACKAGE + "GuiTextGlyphMixin" -> config.guiTextPoseReuse;
            case MIXIN_PACKAGE + "GuiTextRenderStateMixin" -> config.guiTextCache;
            case MIXIN_PACKAGE + "TextFeatureRendererMixin" -> config.textCacheLayout;
            case MIXIN_PACKAGE + "FontProviderInvalidationMixin" -> config.textCacheWidth || config.textCacheLayout || config.guiTextCache;
            case MIXIN_PACKAGE + "AbstractSignRendererMixin" -> config.signsSkipBlankLines || config.textCacheWidth;
            case MIXIN_PACKAGE + "SignFontGlyphMixin" -> config.signsSkipBlankLines;
            case MIXIN_PACKAGE + "SubmitNodeCollectionMixin" -> config.textCacheWidth;
            case MIXIN_PACKAGE + "MapPacketMixin" -> config.mapsCoalesceUploads || config.mapsCacheDecorations;
            case MIXIN_PACKAGE + "MapTextureResetMixin", MIXIN_PACKAGE + "MapTextureUploadMixin" -> config.mapsCoalesceUploads;
            case MIXIN_PACKAGE + "MapRendererMixin", MIXIN_PACKAGE + "MapDecorationDataMixin",
                MIXIN_PACKAGE + "MapDecorationAtlasMixin" -> config.mapsCacheDecorations;
            case MIXIN_PACKAGE + "ItemFrameRendererMixin" -> config.mapsDeferItemModel;
            case MIXIN_PACKAGE + "RenderTypeFeatureGroupMixin" -> config.featuresFastMaterialLookup;
            case MIXIN_PACKAGE + "QuadParticleRenderStateMixin" -> config.particlesFastLayerLookup;
            default -> false;
        };
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
    }

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }
}
