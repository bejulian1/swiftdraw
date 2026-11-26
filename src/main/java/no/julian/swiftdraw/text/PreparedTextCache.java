package no.julian.swiftdraw.text;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.systems.RenderSystem;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.font.EmptyArea;
import net.minecraft.client.gui.font.TextRenderable;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.network.chat.Style;
import net.minecraft.util.ARGB;
import net.minecraft.util.FormattedCharSequence;
import no.julian.swiftdraw.config.SwiftDrawConfig;
import no.julian.swiftdraw.diag.SwiftDrawStats;
import no.julian.swiftdraw.lifecycle.RenderGeneration;

public final class PreparedTextCache {
    public static final int SITE_WORLD_PRIMARY = 0;
    public static final int SITE_WORLD_OUTLINED_FOREGROUND = 1;
    public static final int SITE_GUI = 2;

    private static final int MAX_ENTRY_WEIGHT = 2048;
    private static final TextSafety.Cache<Font.PreparedText> LAYOUTS = new TextSafety.Cache<>();

    static {
        RenderGeneration.onResourceReload(PreparedTextCache::clear);
        RenderGeneration.onLevelChange(PreparedTextCache::clear);
    }

    private PreparedTextCache() {}

    // Inspect and snapshot PreparedTextBuilder fields once on insertion so retained builder
    // references in downstream wrappers can never mutate cached glyphs, effects, or bounds.
    private record RetainedLists(Class<?> builder, VarHandle glyphs, VarHandle effects, VarHandle emptyAreas,
            VarHandle backgroundColor, VarHandle bgLeft, VarHandle bgTop, VarHandle bgRight, VarHandle bgBottom,
            VarHandle fontProvider) {
        static RetainedLists find() {
            try {
                var builder = Class.forName("net.minecraft.client.gui.Font$PreparedTextBuilder", false, Font.class.getClassLoader());
                var bLookup = MethodHandles.privateLookupIn(builder, MethodHandles.lookup());
                var fLookup = MethodHandles.privateLookupIn(Font.class, MethodHandles.lookup());
                return new RetainedLists(
                        builder,
                        bLookup.findVarHandle(builder, "glyphs", List.class),
                        bLookup.findVarHandle(builder, "effects", List.class),
                        bLookup.findVarHandle(builder, "emptyAreas", List.class),
                        bLookup.findVarHandle(builder, "backgroundColor", int.class),
                        bLookup.findVarHandle(builder, "backgroundLeft", float.class),
                        bLookup.findVarHandle(builder, "backgroundTop", float.class),
                        bLookup.findVarHandle(builder, "backgroundRight", float.class),
                        bLookup.findVarHandle(builder, "backgroundBottom", float.class),
                        fLookup.findVarHandle(Font.class, "provider", Font.Provider.class));
            } catch (ReflectiveOperationException ex) {
                return null;
            }
        }

        int count(Font.PreparedText prepared) {
            List<?> retainedEffects = (List<?>) effects.get(prepared);
            List<?> retainedAreas = (List<?>) emptyAreas.get(prepared);
            return ((List<?>) glyphs.get(prepared)).size() + (retainedEffects == null ? 0 : retainedEffects.size())
                    + (retainedAreas == null ? 0 : retainedAreas.size());
        }

        @SuppressWarnings("unchecked")
        Font.PreparedText snapshot(Font font, Font.PreparedText prepared) {
            List<TextRenderable.Styled> gList = (List<TextRenderable.Styled>) glyphs.get(prepared);
            List<TextRenderable> eList = (List<TextRenderable>) effects.get(prepared);
            List<EmptyArea> aList = (List<EmptyArea>) emptyAreas.get(prepared);
            TextRenderable.Styled[] gArr = gList.toArray(TextRenderable.Styled[]::new);
            TextRenderable[] eArr = (eList == null || eList.isEmpty()) ? null : eList.toArray(TextRenderable[]::new);
            EmptyArea[] aArr = (aList == null || aList.isEmpty()) ? null : aList.toArray(EmptyArea[]::new);
            int bg = (int) backgroundColor.get(prepared);
            float bl = (float) bgLeft.get(prepared);
            float bt = (float) bgTop.get(prepared);
            float br = (float) bgRight.get(prepared);
            float bb = (float) bgBottom.get(prepared);
            ScreenRectangle bounds = prepared.bounds();
            Font.Provider provider = (Font.Provider) fontProvider.get(font);
            return new ImmutablePreparedText(provider, bg, bl, bt, br, bb, gArr, eArr, aArr, bounds);
        }
    }

    private static final RetainedLists RETAINED = RetainedLists.find();

    private static final class ImmutablePreparedText implements Font.PreparedText {
        private final Font.Provider provider;
        private final int backgroundColor;
        private final float bgLeft, bgTop, bgRight, bgBottom;
        private final TextRenderable.Styled[] glyphs;
        private final TextRenderable[] effects;
        private final EmptyArea[] emptyAreas;
        private final ScreenRectangle cachedBounds;

        ImmutablePreparedText(Font.Provider provider, int backgroundColor, float bgLeft, float bgTop,
                float bgRight, float bgBottom, TextRenderable.Styled[] glyphs, TextRenderable[] effects,
                EmptyArea[] emptyAreas, ScreenRectangle cachedBounds) {
            this.provider = provider;
            this.backgroundColor = backgroundColor;
            this.bgLeft = bgLeft;
            this.bgTop = bgTop;
            this.bgRight = bgRight;
            this.bgBottom = bgBottom;
            this.glyphs = glyphs;
            this.effects = effects;
            this.emptyAreas = emptyAreas;
            this.cachedBounds = cachedBounds;
        }

        @Override
        public void visit(Font.GlyphVisitor visitor) {
            if (ARGB.alpha(backgroundColor) != 0) {
                visitor.acceptEffect(provider.effect().createEffect(
                        bgLeft, bgTop, bgRight, bgBottom, -0.01f, backgroundColor, 0, 0.0f));
            }
            for (TextRenderable.Styled glyph : glyphs) {
                visitor.acceptGlyph(glyph);
            }
            if (effects != null) {
                for (TextRenderable effect : effects) {
                    visitor.acceptEffect(effect);
                }
            }
            if (emptyAreas != null) {
                for (EmptyArea area : emptyAreas) {
                    visitor.acceptEmptyArea(area);
                }
            }
        }

        @Override
        public ScreenRectangle bounds() {
            return cachedBounds;
        }
    }

    public static Font.PreparedText prepare(Font font, FormattedCharSequence text, float x, float y,
            int color, boolean shadow, boolean includeEmpty, int background, int outlineColor, boolean outline) {
        return cached(font, text, x, y, outline ? outlineColor : color, shadow, includeEmpty, background, outline, SITE_WORLD_PRIMARY, null);
    }

    public static Font.PreparedText cached(Font font, FormattedCharSequence text, float x, float y,
            int color, boolean shadow, boolean includeEmpty, int background, boolean outline, boolean gui,
            Operation<Font.PreparedText> original) {
        return cached(font, text, x, y, color, shadow, includeEmpty, background, outline, gui ? SITE_GUI : SITE_WORLD_PRIMARY, original);
    }

    public static Font.PreparedText cached(Font font, FormattedCharSequence text, float x, float y,
            int color, boolean shadow, boolean includeEmpty, int background, boolean outline, int site,
            Operation<Font.PreparedText> original) {
        boolean gui = site == SITE_GUI;
        var config = SwiftDrawConfig.get();
        boolean renderThread = RenderSystem.isOnRenderThread();
        if (renderThread && (gui ? config.guiTextCache : config.textCacheLayout) && RETAINED != null
                && TextSafety.managed(font) && TextSafety.contentCacheable(text)) {
            Font.PreparedText result = lookup(font, text, x, y, color, shadow, includeEmpty, background, outline, site, original);
            if (result != null) return result;
        }
        if (renderThread) {
            if (gui) SwiftDrawStats.recordGuiTextCacheBypass();
            else SwiftDrawStats.recordTextLayoutBypass();
        }
        return vanilla(font, text, x, y, color, shadow, includeEmpty, background, outline, original);
    }

    private static synchronized Font.PreparedText lookup(Font font, FormattedCharSequence text, float x, float y,
            int color, boolean shadow, boolean includeEmpty, int background, boolean outline, int site,
            Operation<Font.PreparedText> original) {
        boolean gui = site == SITE_GUI;
        var config = SwiftDrawConfig.get();
        int limit = config.maxTextLayoutEntries;
        int budget = config.maxTextLayoutGlyphBudget;
        LAYOUTS.trim(limit, budget);
        var probe = LAYOUTS.probe;
        if (probe.busy || limit <= 0 || budget <= 0) return null;
        int flags = outline ? TextSafety.OUTLINE : ((shadow ? TextSafety.SHADOW : 0) | (includeEmpty ? TextSafety.INCLUDE_EMPTY : 0));
        if (site == SITE_GUI) flags |= TextSafety.GUI_SITE;
        else if (site == SITE_WORLD_OUTLINED_FOREGROUND) flags |= TextSafety.WORLD_SITE_2;
        int generation = LAYOUTS.generation;
        Style version = TextSafety.identityRepeatable(text) ? Style.EMPTY : null;
        probe.begin(font, x, y, color, outline ? 0 : background, flags);
        try {
            Font.PreparedText result = version == null ? null : LAYOUTS.identity(text, version);
            if (result == null) {
                if (!TextSafety.capture(text, probe, 0) || probe.size == 0) return null;
                result = LAYOUTS.content(text, version);
            }
            if (result != null) {
                if (gui) SwiftDrawStats.recordGuiTextCacheHit();
                else SwiftDrawStats.recordTextLayoutHit();
                return result;
            }
            if (gui) SwiftDrawStats.recordGuiTextCacheMiss();
            else SwiftDrawStats.recordTextLayoutMiss();
            FormattedCharSequence input = original == null ? probe : version != null ? text : probe.immutableReplay();
            result = vanilla(font, input, x, y, color, shadow, includeEmpty, background, outline, original);
            if (generation == LAYOUTS.generation && result.getClass() == RETAINED.builder()) {
                int weight = RETAINED.count(result);
                if (weight <= MAX_ENTRY_WEIGHT && weight <= budget) {
                    Font.PreparedText immutable = RETAINED.snapshot(font, result);
                    LAYOUTS.put(text, version, immutable, weight, limit, budget);
                    return immutable;
                }
            }
            return result;
        } finally {
            probe.release();
        }
    }

    private static Font.PreparedText vanilla(Font font, FormattedCharSequence text, float x, float y, int color,
            boolean shadow, boolean includeEmpty, int background, boolean outline, Operation<Font.PreparedText> original) {
        if (outline) return original == null ? font.prepare8xTextOutline(text, x, y, color) : original.call(font, text, x, y, color);
        return original == null ? font.prepareText(text, x, y, color, shadow, includeEmpty, background)
                : original.call(font, text, x, y, color, shadow, includeEmpty, background);
    }

    public static synchronized void clear() { LAYOUTS.clear(); }
}
