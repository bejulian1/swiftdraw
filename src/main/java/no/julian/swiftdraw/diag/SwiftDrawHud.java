package no.julian.swiftdraw.diag;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import no.julian.swiftdraw.lifecycle.RenderGeneration;

public final class SwiftDrawHud {
    private static final long REFRESH_NS = 500_000_000L;
    private static final int MARGIN = 4;
    private static final int PADDING = 3;

    private static Component label;
    private static int labelWidth;
    private static long lastRefreshNs;
    private static int lastFontGeneration;

    private SwiftDrawHud() {
    }

    public static void extract(GuiGraphicsExtractor graphics, Font font) {
        long nowNs = System.nanoTime();
        int fontGeneration = RenderGeneration.fontGeneration();
        if (label == null || nowNs - lastRefreshNs >= REFRESH_NS || lastFontGeneration != fontGeneration) {
            SwiftDrawStats.Snapshot stats = SwiftDrawStats.snapshot();
            label = Component.translatable("swiftdraw.hud.frame_time",
                SwiftDrawCommand.formatMs(stats.avgFrameMs()), SwiftDrawCommand.formatMs(stats.p95FrameMs()));
            labelWidth = font.width(label);
            lastRefreshNs = nowNs;
            lastFontGeneration = fontGeneration;
        }

        int right = graphics.guiWidth() - MARGIN;
        int left = right - labelWidth - 2 * PADDING;
        int bottom = MARGIN + font.lineHeight + 2 * PADDING;
        if (left < MARGIN || bottom > graphics.guiHeight()) {
            return;
        }

        graphics.nextStratum();
        graphics.fill(left, MARGIN, right, bottom, 0xA0000000);
        graphics.text(font, label, left + PADDING, MARGIN + PADDING, 0xFFFFFFFF, false);
    }
}
