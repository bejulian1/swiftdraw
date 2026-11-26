package no.julian.swiftdraw.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.font.glyphs.BakedGlyph;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.AbstractSignRenderer;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;
import no.julian.swiftdraw.config.SwiftDrawConfig;
import no.julian.swiftdraw.diag.SwiftDrawStats;
import no.julian.swiftdraw.text.TextSafety;
import no.julian.swiftdraw.text.TextWidthCache;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.gen.Invoker;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(AbstractSignRenderer.class)
abstract class AbstractSignRendererMixin {
    private static final String SUBMIT = "submitSignText(Lnet/minecraft/client/renderer/blockentity/state/SignRenderState;"
            + "Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;"
            + "Lnet/minecraft/world/level/block/entity/SignText;)V";

    @Shadow @Final private Font font;

    @WrapOperation(method = SUBMIT, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/Font;width(Lnet/minecraft/util/FormattedCharSequence;)I"))
    private int swiftdraw$width(Font activeFont, FormattedCharSequence line, Operation<Integer> original) {
        return TextWidthCache.measureSign(activeFont, line, original);
    }

    @WrapWithCondition(method = SUBMIT, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/SubmitNodeCollector;submitText(Lcom/mojang/blaze3d/vertex/PoseStack;FFLnet/minecraft/util/FormattedCharSequence;ZLnet/minecraft/client/gui/Font$DisplayMode;IIII)V"))
    private boolean swiftdraw$submit(SubmitNodeCollector collector, PoseStack pose, float x, float y,
            FormattedCharSequence line, boolean shadow, Font.DisplayMode mode, int light,
            int color, int background, int outline) {
        if (SwiftDrawConfig.get().signsSkipBlankLines && background == 0 && TextWidthCache.blankSign(font, line)) {
            SwiftDrawStats.recordBlankSignLineSkipped();
            return false;
        }
        return true;
    }
}

@Mixin(Font.class)
abstract class SignFontGlyphMixin implements TextSafety.GlyphLookup {
    @Override
    @Invoker("getGlyph")
    public abstract BakedGlyph swiftdraw$getGlyph(int codePoint, Style style);
}
