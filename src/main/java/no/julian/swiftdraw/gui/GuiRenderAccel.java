package no.julian.swiftdraw.gui;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.List;
import net.minecraft.client.gui.font.TextRenderable;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.renderer.state.gui.BlitRenderState;
import net.minecraft.client.renderer.state.gui.ColoredRectangleRenderState;
import net.minecraft.client.renderer.state.gui.GuiItemRenderState;
import net.minecraft.client.renderer.state.gui.GuiTextRenderState;
import net.minecraft.client.renderer.state.gui.ScreenArea;
import net.minecraft.client.renderer.state.gui.TiledBlitRenderState;
import net.minecraft.client.renderer.state.gui.pip.GuiBannerResultRenderState;
import net.minecraft.client.renderer.state.gui.pip.GuiBookModelRenderState;
import net.minecraft.client.renderer.state.gui.pip.GuiEntityRenderState;
import net.minecraft.client.renderer.state.gui.pip.GuiProfilerChartRenderState;
import net.minecraft.client.renderer.state.gui.pip.GuiSkinRenderState;
import net.minecraft.client.renderer.state.gui.pip.OversizedItemRenderState;
import no.julian.swiftdraw.config.SwiftDrawConfig;
import no.julian.swiftdraw.diag.SwiftDrawStats;
import org.joml.Matrix4f;

public final class GuiRenderAccel {
    // Only accessed by the one thread registered with RenderSystem.
    private static final Matrix4f GLYPH_POSE = new Matrix4f();

    private static int glyphDepth;

    private GuiRenderAccel() {}

    public static void buildGlyph(VertexConsumer consumer, Operation<Void> original) {
        if (!RenderSystem.isOnRenderThread()) {
            original.call(consumer);
            return;
        }
        glyphDepth++;
        try {
            original.call(consumer);
        } finally {
            glyphDepth--;
        }
    }

    public static Matrix4f glyphMatrix(TextRenderable glyph, VertexConsumer consumer) {
        if (SwiftDrawConfig.get().guiTextPoseReuse && RenderSystem.isOnRenderThread()
                && glyphDepth == 1 && consumer.getClass() == BufferBuilder.class && immediateGlyph(glyph)) {
            SwiftDrawStats.recordGuiGlyphPoseReused();
            return GLYPH_POSE.identity();
        }
        return new Matrix4f();
    }

    private static boolean immediateGlyph(TextRenderable glyph) {
        // The vanilla implementations are package-private records.
        return switch (glyph.getClass().getName()) {
            case "net.minecraft.client.gui.font.glyphs.BakedSheetGlyph$GlyphInstance",
                 "net.minecraft.client.gui.font.glyphs.BakedSheetGlyph$EffectInstance",
                 "net.minecraft.client.gui.font.AtlasGlyphProvider$Instance" -> true;
            default -> false;
        };
    }

    public enum Kind { ELEMENT, ITEM, TEXT, PICTURE }

    public interface NodeLists {
        List<?> swiftdraw$scanList(Kind kind, ScreenRectangle query);
    }

    public static final class Bounds {
        private int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE;
        private int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE;

        public void include(ScreenRectangle r) {
            if (r == null) return;
            minX = Math.min(minX, r.left());
            minY = Math.min(minY, r.top());
            maxX = Math.max(maxX, r.right());
            maxY = Math.max(maxY, r.bottom());
        }

        public void includeArea(ScreenArea area) {
            if (area instanceof BlitRenderState || area instanceof TiledBlitRenderState
                    || area instanceof ColoredRectangleRenderState || area instanceof GuiTextRenderState
                    || area instanceof GuiItemRenderState || area instanceof GuiBannerResultRenderState
                    || area instanceof GuiBookModelRenderState || area instanceof GuiEntityRenderState
                    || area instanceof GuiProfilerChartRenderState || area instanceof GuiSkinRenderState
                    || area instanceof OversizedItemRenderState) {
                include(area.bounds());
            } else {
                // A third-party ScreenArea can change bounds between calls.
                minX = minY = Integer.MIN_VALUE;
                maxX = maxY = Integer.MAX_VALUE;
            }
        }

        public boolean intersects(ScreenRectangle r) {
            // ScreenRectangle.intersects uses these four strict comparisons, even for zero-width areas.
            return minX < r.right() && maxX > r.left() && minY < r.bottom() && maxY > r.top();
        }
    }
}
