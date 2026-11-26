package no.julian.swiftdraw.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.feature.TextFeatureRenderer;
import net.minecraft.util.FormattedCharSequence;
import no.julian.swiftdraw.text.PreparedTextCache;
import no.julian.swiftdraw.text.TextWidthCache;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(TextFeatureRenderer.class)
abstract class TextFeatureRendererMixin {
    private static final String RENDER = "renderText(Lnet/minecraft/client/gui/Font;"
            + "Lnet/minecraft/client/renderer/feature/TextFeatureRenderer$GlyphRenderer;"
            + "Lnet/minecraft/client/renderer/feature/TextFeatureRenderer$Content$Text;)V";

    @WrapOperation(method = RENDER, require = 1, allow = 1, at = @At(value = "INVOKE", ordinal = 0,
            target = "Lnet/minecraft/client/gui/Font;prepareText(Lnet/minecraft/util/FormattedCharSequence;FFIZZI)Lnet/minecraft/client/gui/Font$PreparedText;"))
    private static Font.PreparedText swiftdraw$preparePrimary(Font font, FormattedCharSequence text, float x, float y,
            int color, boolean shadow, boolean includeEmpty, int background, Operation<Font.PreparedText> original) {
        return PreparedTextCache.cached(font, text, x, y, color, shadow, includeEmpty, background, false,
                PreparedTextCache.SITE_WORLD_PRIMARY, original);
    }

    @WrapOperation(method = RENDER, require = 1, allow = 1, at = @At(value = "INVOKE", ordinal = 1,
            target = "Lnet/minecraft/client/gui/Font;prepareText(Lnet/minecraft/util/FormattedCharSequence;FFIZZI)Lnet/minecraft/client/gui/Font$PreparedText;"))
    private static Font.PreparedText swiftdraw$prepareOutlinedForeground(Font font, FormattedCharSequence text, float x, float y,
            int color, boolean shadow, boolean includeEmpty, int background, Operation<Font.PreparedText> original) {
        return PreparedTextCache.cached(font, text, x, y, color, shadow, includeEmpty, background, false,
                PreparedTextCache.SITE_WORLD_OUTLINED_FOREGROUND, original);
    }

    @WrapOperation(method = RENDER, require = 1, allow = 1, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/Font;prepare8xTextOutline(Lnet/minecraft/util/FormattedCharSequence;FFI)Lnet/minecraft/client/gui/Font$PreparedText;"))
    private static Font.PreparedText swiftdraw$outline(Font font, FormattedCharSequence text, float x, float y,
            int outline, Operation<Font.PreparedText> original) {
        return PreparedTextCache.cached(font, text, x, y, outline, false, false, 0, true,
                PreparedTextCache.SITE_WORLD_OUTLINED_FOREGROUND, original);
    }
}

// The font options screen can reload the FontSets independently of resource-pack reloads.
@Mixin(targets = "net.minecraft.client.gui.font.FontManager$CachedFontProvider")
abstract class FontProviderInvalidationMixin {
    @Inject(method = "invalidate()V", at = @At("HEAD"))
    private void swiftdraw$clearLayouts(CallbackInfo ci) {
        PreparedTextCache.clear();
        TextWidthCache.clear();
    }
}
