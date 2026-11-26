package no.julian.swiftdraw.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.gui.font.TextRenderable;
import net.minecraft.client.renderer.state.gui.GlyphRenderState;
import no.julian.swiftdraw.gui.GuiRenderAccel;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(GlyphRenderState.class)
abstract class GuiTextGlyphMixin {
    @Shadow @Final private TextRenderable renderable;

    @WrapMethod(method = "buildVertices(Lcom/mojang/blaze3d/vertex/VertexConsumer;)V")
    private void swiftdraw$build(VertexConsumer consumer, Operation<Void> original) {
        GuiRenderAccel.buildGlyph(consumer, original);
    }

    @Redirect(method = "buildVertices(Lcom/mojang/blaze3d/vertex/VertexConsumer;)V",
            at = @At(value = "NEW", target = "()Lorg/joml/Matrix4f;"))
    private Matrix4f swiftdraw$matrix(VertexConsumer consumer) {
        return GuiRenderAccel.glyphMatrix(renderable, consumer);
    }
}
