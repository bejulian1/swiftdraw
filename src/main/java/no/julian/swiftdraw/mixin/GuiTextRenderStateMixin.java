package no.julian.swiftdraw.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.state.gui.GuiTextRenderState;
import net.minecraft.util.FormattedCharSequence;
import no.julian.swiftdraw.text.PreparedTextCache;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(GuiTextRenderState.class)
abstract class GuiTextRenderStateMixin {
    @WrapOperation(method = "ensurePrepared()Lnet/minecraft/client/gui/Font$PreparedText;", require = 1, allow = 1,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/Font;prepareText(Lnet/minecraft/util/FormattedCharSequence;FFIZZI)Lnet/minecraft/client/gui/Font$PreparedText;"))
    private Font.PreparedText swiftdraw$prepare(Font font, FormattedCharSequence text, float x, float y, int color,
            boolean shadow, boolean includeEmpty, int background, Operation<Font.PreparedText> original) {
        return PreparedTextCache.cached(font, text, x, y, color, shadow, includeEmpty, background, false, true, original);
    }
}
