package no.julian.swiftdraw.text;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.gui.Font;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;
import no.julian.swiftdraw.config.SwiftDrawConfig;
import no.julian.swiftdraw.diag.SwiftDrawStats;
import no.julian.swiftdraw.lifecycle.RenderGeneration;

public final class TextWidthCache {
    private record Metrics(int width, boolean blank) {}

    private static final TextSafety.Cache<Metrics> WIDTHS = new TextSafety.Cache<>();
    private static Language language;
    private static FormattedCharSequence lastBlankLine;
    private static Font lastBlankFont;

    static {
        RenderGeneration.onResourceReload(TextWidthCache::clear);
        RenderGeneration.onLevelChange(TextWidthCache::clear);
    }

    private TextWidthCache() {}

    public static int measureFormattedText(Font font, FormattedText text) {
        return measureFormattedText(font, text, null);
    }

    public static int measureFormattedText(Font font, FormattedText text, Operation<Integer> original) {
        return measure(font, text, original);
    }

    public static int measureSequence(Font font, FormattedCharSequence sequence) {
        return measure(font, sequence, null);
    }

    public static int measureSequence(Font font, FormattedCharSequence sequence, Operation<Integer> original) {
        return measure(font, sequence, original);
    }

    private static int vanilla(Font font, Object source, Operation<Integer> original) {
        if (original != null) return original.call(font, source);
        if (source instanceof FormattedText text) return font.width(text);
        return font.width((FormattedCharSequence) source);
    }

    private static int measure(Font font, Object source, Operation<Integer> original) {
        if (!RenderSystem.isOnRenderThread()) return vanilla(font, source, original);
        if (SwiftDrawConfig.get().textCacheWidth && TextSafety.managed(font)) {
            Metrics result;
            if (source instanceof FormattedText text) {
                Style version = TextSafety.identityStyle(text);
                result = version != null || TextSafety.isVanillaImmutableTree(text)
                        ? lookup(font, text, version, false, original) : null;
            } else {
                var sequence = (FormattedCharSequence) source;
                result = TextSafety.contentCacheable(sequence) ? lookup(font, sequence, sequenceVersion(sequence), false, original) : null;
            }
            if (result != null) return result.width();
        }
        SwiftDrawStats.recordTextWidthMiss();
        return vanilla(font, source, original);
    }

    private static Style sequenceVersion(FormattedCharSequence source) {
        return TextSafety.identityRepeatable(source) ? Style.EMPTY : null;
    }

    private static synchronized Metrics lookup(Font font, Object source, Style version, boolean sign, Operation<Integer> original) {
        var config = SwiftDrawConfig.get();
        int limit = config.textCacheWidth ? config.maxTextWidthEntries : 0;
        WIDTHS.trim(limit, Integer.MAX_VALUE);
        var probe = WIDTHS.probe;
        if (probe.busy || (!sign && limit <= 0)) return null;
        if (language != Language.getInstance()) {
            WIDTHS.clear();
            language = Language.getInstance();
        }
        int generation = WIDTHS.generation;
        probe.begin(font, 0, 0, 0, 0, sign ? TextSafety.SIGN : TextSafety.WIDTH);
        try {
            Metrics hit = version == null ? null : WIDTHS.identity(source, version);
            if (hit == null) {
                if (!capture(source, version, probe) || (!sign && probe.size == 0)) return null;
                hit = WIDTHS.content(source, version);
            }
            if (hit != null) {
                SwiftDrawStats.recordTextWidthHit();
                return hit;
            }
            SwiftDrawStats.recordTextWidthMiss();
            // The nameplate hook wraps Font.width(FormattedText), so keep its overload.
            // Sequence hooks can reuse the captured stream with its original indices.
            Object input = source;
            if (source instanceof FormattedCharSequence) {
                if (original == null) input = probe;
                else if (version == null) input = probe.immutableReplay();
            }
            int width = vanilla(font, input, original);
            boolean blank = sign && generation == WIDTHS.generation && blank(font, probe);
            boolean current = generation == WIDTHS.generation;
            var measured = new Metrics(width, current && blank);
            if (current) WIDTHS.put(source, version, measured, 0, limit, Integer.MAX_VALUE);
            return measured;
        } finally {
            probe.release();
        }
    }

    private static boolean capture(Object source, Style version, TextSafety.LookupKey probe) {
        if (source instanceof MutableComponent component) {
            return version == null ? TextSafety.captureWidthTree(component, probe, FontDescription.DEFAULT, false)
                    : component.getContents().visit(probe, version).isEmpty();
        }
        if (source instanceof FormattedText text) return text.visit(probe, Style.EMPTY).isEmpty();
        return TextSafety.capture((FormattedCharSequence) source, probe, 0);
    }

    private static boolean blank(Font font, TextSafety.LookupKey probe) {
        for (int i = 0; i < probe.size; i++) {
            if (!TextSafety.blankGlyph(font, probe.styles[i], probe.points[i])) return false;
        }
        return true;
    }

    public static synchronized int measureSign(Font font, FormattedCharSequence line, Operation<Integer> original) {
        if (!RenderSystem.isOnRenderThread()) return vanilla(font, line, original);
        Metrics result = null;
        try {
            if (!SwiftDrawConfig.get().signsSkipBlankLines || !TextSafety.managed(font) || !TextSafety.contentCacheable(line)) {
                return measureSequence(font, line, original);
            }
            if (line == FormattedCharSequence.EMPTY) return 0;
            result = lookup(font, line, sequenceVersion(line), true, original);
            if (result != null) return result.width();
            SwiftDrawStats.recordTextWidthMiss();
            return vanilla(font, line, original);
        } finally {
            boolean blank = result != null && result.blank();
            lastBlankLine = blank && TextSafety.identityRepeatable(line) ? line : null;
            lastBlankFont = blank ? font : null;
        }
    }

    public static synchronized boolean blankSign(Font font, FormattedCharSequence line) {
        if (!RenderSystem.isOnRenderThread()) return false;
        if (line == FormattedCharSequence.EMPTY) return TextSafety.managed(font);
        if (lastBlankFont != font) return false;
        if (TextSafety.identityRepeatable(line)) return lastBlankLine == line;
        if (!TextSafety.contentCacheable(line) || !TextSafety.managed(font)) return false;

        // A blank measurement only qualifies a composite for another content check.
        var probe = WIDTHS.probe;
        if (probe.busy) return false;
        int generation = WIDTHS.generation;
        probe.begin(font, 0, 0, 0, 0, TextSafety.SIGN);
        try {
            return TextSafety.capture(line, probe, 0) && blank(font, probe) && generation == WIDTHS.generation;
        } finally {
            probe.release();
        }
    }

    public static synchronized void clear() {
        WIDTHS.clear();
        lastBlankLine = null;
        lastBlankFont = null;
        language = null;
    }
}
