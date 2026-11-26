package no.julian.swiftdraw;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.SharedConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GlyphSource;
import net.minecraft.client.gui.font.EmptyArea;
import net.minecraft.client.gui.font.TextRenderable;
import net.minecraft.client.gui.font.glyphs.BakedGlyph;
import net.minecraft.client.gui.font.glyphs.BakedSheetGlyph;
import net.minecraft.client.gui.font.glyphs.EffectGlyph;
import net.minecraft.client.gui.font.glyphs.EmptyGlyph;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.renderer.state.gui.GuiTextRenderState;
import net.minecraft.client.resources.language.ClientLanguage;
import net.minecraft.client.resources.language.FormattedBidiReorder;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.server.Bootstrap;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.FormattedCharSink;
import net.minecraft.util.RandomSource;
import no.julian.swiftdraw.config.SwiftDrawConfig;
import no.julian.swiftdraw.diag.SwiftDrawStats;
import no.julian.swiftdraw.gui.GuiRenderAccel;
import no.julian.swiftdraw.lifecycle.RenderGeneration;
import no.julian.swiftdraw.text.PreparedTextCache;
import no.julian.swiftdraw.text.TextSafety;
import no.julian.swiftdraw.text.TextWidthCache;
import org.joml.Matrix3x2f;
import org.joml.Matrix4f;

public final class TextAndMapTests {
    private static final Operation<Integer> SEQUENCE_WIDTH = args -> ((Font) args[0]).width((FormattedCharSequence) args[1]);
    private static final Operation<Integer> FORMATTED_WIDTH = args -> ((Font) args[0]).width((FormattedText) args[1]);
    private static final Operation<Font.PreparedText> PREPARE = args -> ((Font) args[0]).prepareText(
            (FormattedCharSequence) args[1], (float) args[2], (float) args[3], (int) args[4],
            (boolean) args[5], (boolean) args[6], (int) args[7]);
    private static final Operation<Font.PreparedText> OUTLINE = args -> ((Font) args[0]).prepare8xTextOutline(
            (FormattedCharSequence) args[1], (float) args[2], (float) args[3], (int) args[4]);

    private TextAndMapTests() {}

    public static void main(String[] args) throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        if (!RenderSystem.isOnRenderThread()) RenderSystem.initRenderThread();
        var config = new SwiftDrawConfig();
        config.maxTextWidthEntries = config.maxTextLayoutEntries = 2;
        SwiftDrawConfig.setActive(config);
        // Install a GPU-free client shell so the production identity guard uses the
        // same public font fields as a running client. Uninstalled fonts stay custom.
        var provider = new TestProvider();
        Font managed = new Font(provider);
        var client = shell(Minecraft.class);
        var instance = Minecraft.class.getDeclaredField("instance");
        instance.setAccessible(true);
        instance.set(null, client);
        var fontField = Minecraft.class.getDeclaredField("font");
        fontField.setAccessible(true);
        fontField.set(client, managed);
        width(managed, provider);
        translations(managed);
        layouts(managed);
        budgetAndGui(managed);
        probes(managed);
        factorySequences(managed);
        mutableSequences(managed);
        retainedTextReplays(managed);
        layoutSites(managed);
        evictedWidthHints(managed);
        nameplates(managed);
        factoryAllocations(managed);
        signs(managed);
        glyphLease(managed);
        bounds();
        System.out.println("TextAndMapTests passed");
    }

    private static void check(boolean condition, String description) {
        if (!condition) throw new AssertionError(description);
    }

    private static FormattedCharSequence text(String value) {
        return FormattedCharSequence.forward(value, Style.EMPTY);
    }

    private static <T> T shell(Class<T> type) throws ReflectiveOperationException {
        Class<?> unsafe = Class.forName("sun.misc.Unsafe");
        var field = unsafe.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        return type.cast(unsafe.getMethod("allocateInstance", Class.class).invoke(field.get(null), type));
    }

    private static final class TestProvider implements Font.Provider, GlyphSource {
        int advance = 3;
        private final BakedSheetGlyph glyph = new BakedSheetGlyph(() -> advance, null, null, 0, 1, 0, 1, 0, 3, 0, 6);
        private final BakedGlyph space = new EmptyGlyph(3).bake(null);
        int lookups;
        @Override public GlyphSource glyphs(FontDescription description) { return this; }
        @Override public BakedGlyph getGlyph(int cp) { lookups++; return cp == ' ' ? space : glyph; }
        @Override public BakedGlyph getRandomGlyph(RandomSource random, int advance) { return glyph; }
        @Override public EffectGlyph effect() { return glyph; }
    }

    private static final class SpaceFont extends Font implements TextSafety.GlyphLookup {
        private final BakedGlyph empty = new EmptyGlyph(3).bake(null);
        private final BakedGlyph custom = new BakedGlyph() {
            @Override public com.mojang.blaze3d.font.GlyphInfo info() { return empty.info(); }
            @Override public net.minecraft.client.gui.font.TextRenderable.Styled createGlyph(float x, float y,
                    int color, int shadow, Style style, float boldOffset, float shadowOffset) {
                throw new AssertionError("Blank test must not draw custom glyph");
            }
        };
        SpaceFont() { super(new TestProvider()); }
        @Override public BakedGlyph swiftdraw$getGlyph(int cp, Style style) { return cp == ' ' ? empty : custom; }
    }

    private static void width(Font font, TestProvider provider) throws InterruptedException {
        check(TextWidthCache.measureFormattedText(font, FormattedText.of("ab")) == 6, "formatted width");
        check(TextWidthCache.measureSequence(font, text("ab")) == 6 && provider.lookups == 2, "cross-overload hit");
        FormattedCharSequence segmented = sink -> sink.accept(0, Style.EMPTY, 'a') && sink.accept(0, Style.EMPTY, 'b');
        check(TextWidthCache.measureSequence(font, segmented) == 6 && provider.lookups == 4, "unknown segmented producer delegates once");
        TextWidthCache.measureSequence(font, text("other"));
        TextWidthCache.measureSequence(font, text("ab")); // keep ab most recently used
        TextWidthCache.measureSequence(font, text("third"));
        int count = provider.lookups;
        TextWidthCache.measureSequence(font, text("ab"));
        check(provider.lookups == count, "width LRU retains most recent key");
        TextWidthCache.measureSequence(font, text("other"));
        check(provider.lookups == count + 5, "width eviction");
        Font second = new Font(provider);
        TextWidthCache.measureSequence(second, text("other"));
        check(provider.lookups == count + 10, "font identity");
        provider.advance = 9;
        check(TextWidthCache.measureSequence(second, text("a")) == 9, "custom provider sees new advance");
        provider.advance = 3;
        var stable = text("a");
        check(TextWidthCache.measureSequence(second, stable) == 3, "custom provider old metric");
        provider.advance = 9;
        check(TextWidthCache.measureSequence(second, stable) == 9, "same provider and sequence see changed metric");
        check(layout(second, "a") != layout(second, "a"), "custom prepared font bypass");
        int[] calls = {0};
        FormattedCharSequence changing = sink -> sink.accept(0, ++calls[0] == 1 ? Style.EMPTY.withObfuscated(true)
                : Style.EMPTY, 'a') && (calls[0] == 1 || sink.accept(1, Style.EMPTY, 'b'));
        check(TextWidthCache.measureSequence(font, changing) == 9 && calls[0] == 1, "stateful width is 9, visited once");
        calls[0] = 0;
        PreparedTextCache.prepare(font, changing, 0, 0, -1, false, false, 0, 0, false);
        check(calls[0] == 1, "stateful foreground visits once");
        calls[0] = 0;
        PreparedTextCache.prepare(font, FormattedCharSequence.composite(changing, stable), 0, 0, -1, false, false, 0, -1, true);
        check(calls[0] == 8, "stateful composite preserves eight distinct outline visits");
        provider.advance = 3;
        var leaf = Component.literal("ab");
        check(TextWidthCache.measureFormattedText(font, leaf) == 6, "plain component width");
        leaf.setStyle(Style.EMPTY.withBold(true));
        check(TextWidthCache.measureFormattedText(font, leaf) == font.width(leaf), "mutating component style invalidates identity");
        leaf.append("!");
        check(TextWidthCache.measureFormattedText(font, leaf) == font.width(leaf), "appended sibling invalidates identity");
        int[] fallbacks = {0};
        var unknownNameplate = Component.translatable("test.dynamic.nameplate", leaf);
        check(TextWidthCache.measureFormattedText(font, unknownNameplate, arguments -> ++fallbacks[0] + 61) == 62
                && fallbacks[0] == 1, "unknown nameplate delegates to wrapped operation once");
        StringBuilder edited = new StringBuilder("x");
        FormattedCharSequence dynamic = sink -> text(edited.toString()).accept(sink);
        check(TextWidthCache.measureSequence(font, dynamic) == 3, "original dynamic width");
        edited.append("y");
        check(TextWidthCache.measureSequence(font, dynamic) == 6, "edited dynamic width");
        count = provider.lookups;
        RenderGeneration.advanceResourceGeneration();
        TextWidthCache.measureSequence(font, dynamic);
        RenderGeneration.advanceLevelGeneration();
        TextWidthCache.measureSequence(font, dynamic);
        check(provider.lookups == count + 4, "both width invalidations");

        count = provider.lookups;
        Thread.ofPlatform().start(() -> TextWidthCache.measureSequence(font, dynamic)).join();
        check(provider.lookups == count + 2, "off-thread width bypass");
    }

    private static void translations(Font font) throws ReflectiveOperationException {
        var ctor = ClientLanguage.class.getDeclaredConstructor(Map.class, boolean.class);
        ctor.setAccessible(true);
        var original = Language.getInstance();
        var leaf = Component.translatable("test.mutable.language");
        try {
            Language.inject(ctor.newInstance(Map.of("test.mutable.language", "x"), false));
            check(TextWidthCache.measureFormattedText(font, leaf) == 3, "translation width");
            long hits = SwiftDrawStats.snapshot().textWidthHits();
            check(TextWidthCache.measureFormattedText(font, leaf) == 3 && SwiftDrawStats.snapshot().textWidthHits() == hits + 1,
                    "argument-free translation identity hit");
            Language.inject(ctor.newInstance(Map.of("test.mutable.language", "xyz"), false));
            check(TextWidthCache.measureFormattedText(font, leaf) == 9, "language identity invalidates translation");
        } finally {
            Language.inject(original);
        }
    }

    private static Font.PreparedText layout(Font font, String chars) {
        return PreparedTextCache.prepare(font, text(chars), 0, 0, -1, false, false, 0, 0, false);
    }

    private static List<TextRenderable> visited(Font.PreparedText prepared) {
        var output = new ArrayList<TextRenderable>();
        prepared.visit(new Font.GlyphVisitor() {
            @Override public void acceptGlyph(TextRenderable.Styled glyph) { output.add(glyph); }
            @Override public void acceptEffect(TextRenderable effect) { output.add(effect); }
        });
        return output;
    }

    private static void layouts(Font font) throws InterruptedException {
        Font.PreparedText first = layout(font, "abc");
        Font.PreparedText other = layout(font, "def");
        check(first == layout(font, "abc"), "rebuilt sequence hits");
        layout(font, "ghi");
        check(first == layout(font, "abc") && other != layout(font, "def"), "layout LRU");
        first = layout(font, "abc");
        check(first != PreparedTextCache.prepare(font, text("abc"), 1, 0, -1, false, false, 0, 0, false), "origin");
        check(first != PreparedTextCache.prepare(font, text("abc"), 0, 0, -1, false, false, 0, 1, true), "outline");
        var outline = PreparedTextCache.prepare(font, text("abc"), 0, 0, -1, false, false, 0, 1, true);
        check(outline == PreparedTextCache.prepare(font, text("abc"), 0, 0, 123, true, true, 75, 1, true),
                "outline reuse ignores foreground-only parameters");
        var styled = FormattedCharSequence.forward("xyz", Style.EMPTY.withBold(true).withUnderlined(true));
        var expected = visited(font.prepareText(styled, 3, -2, -1, true, false, 0x88123456));
        var cached = PreparedTextCache.prepare(font, styled, 3, -2, -1, true, false, 0x88123456, 0, false);
        check(expected.size() == 7 && expected.equals(visited(cached)) && expected.equals(visited(cached)),
                "repeat visits preserve all glyphs, underlines, shadows and background records");
        var expectedOutline = visited(font.prepare8xTextOutline(styled, 3, -2, 0xff778899));
        var cachedOutline = PreparedTextCache.prepare(font, styled, 3, -2, -1, false, false, 0, 0xff778899, true);
        check(expectedOutline.size() == 24 && expectedOutline.equals(visited(cachedOutline))
                && expectedOutline.equals(visited(cachedOutline)), "all eight outline passes match vanilla");
        var obfuscated = FormattedCharSequence.forward("a", Style.EMPTY.withObfuscated(true));
        long bypasses = SwiftDrawStats.snapshot().textLayoutBypasses();
        PreparedTextCache.prepare(font, obfuscated, 0, 0, -1, false, false, 0, 0, false);
        check(SwiftDrawStats.snapshot().textLayoutBypasses() == bypasses + 1, "obfuscated layout bypass");
        first = layout(font, "abc");
        RenderGeneration.advanceResourceGeneration();
        var afterReload = layout(font, "abc");
        check(first != afterReload, "font reload");
        RenderGeneration.advanceLevelGeneration();
        var afterLevel = layout(font, "abc");
        check(afterReload != afterLevel, "layout level clear");
        var worker = new Font.PreparedText[1];
        Thread.ofPlatform().start(() -> worker[0] = layout(font, "abc")).join();
        check(worker[0] != afterLevel, "worker layout bypass");
    }

    private static void budgetAndGui(Font font) {
        var config = SwiftDrawConfig.get();
        config.maxTextLayoutEntries = 8;
        config.maxTextLayoutGlyphBudget = 6;
        PreparedTextCache.clear();
        var a = text("aaa");
        var b = text("bbb");
        var first = gui(font, a, false);
        var second = gui(font, b, false);
        var guiHit = gui(font, a, false);
        check(first == guiHit && !(first instanceof FormattedCharSink) && !(guiHit instanceof FormattedCharSink),
                "Both the first cached GUI layout and a hit expose only the read-only API");
        gui(font, text("ccc"), false);
        check(gui(font, a, false) == first && gui(font, b, false) != second, "glyph budget evicts true LRU including identity hints");
        var decorated = FormattedCharSequence.forward("four", Style.EMPTY.withUnderlined(true));
        check(gui(font, decorated, false) != gui(font, decorated, false), "four glyphs plus four retained effects exceed budget");
        config.maxTextLayoutGlyphBudget = 262144;
        var tooLarge = text("a".repeat(257));
        check(PreparedTextCache.prepare(font, tooLarge, 0, 0, 0, false, false, 0, -1, true)
                != PreparedTextCache.prepare(font, tooLarge, 0, 0, 0, false, false, 0, -1, true), "2056-glyph outline bypass");
        var max = text("a".repeat(512));
        check(gui(font, max, false) == gui(font, max, false), "512 codepoint boundary");
        max = text("a".repeat(513));
        check(gui(font, max, false) != gui(font, max, false), "513 codepoint bypass");
        var spaces = text("  ");
        var withEmpty = gui(font, spaces, true);
        var expectedAreas = emptyAreas(font.prepareText(spaces, 1, 2, -1, false, true, 0));
        check(expectedAreas.size() == 2 && gui(font, spaces, true) == withEmpty
                && expectedAreas.equals(emptyAreas(withEmpty)) && emptyAreas(gui(font, spaces, false)).isEmpty(),
                "GUI preserves empty hit-test areas and keys includeEmpty");
        var scissor = new ScreenRectangle(12, 4, 4, 3);
        var pose = new Matrix3x2f().translation(10, 2);
        var state = new GuiTextRenderState(font, a, pose, 1, 2, -1, 0, false, false, scissor);
        check(state.bounds().equals(scissor.intersection(gui(font, a, false).bounds().transformMaxBounds(pose))),
                "cached preparation gives vanilla per-state clipped and transformed bounds");
        var interactive = FormattedCharSequence.forward("link", Style.EMPTY.withClickEvent(
                new net.minecraft.network.chat.ClickEvent.SuggestCommand("/help")));
        check(gui(font, interactive, true) != gui(font, interactive, true), "interactive GUI preserves vanilla preparation");
        var stats = SwiftDrawStats.snapshot();
        check(stats.guiTextCacheHits() > 0 && stats.guiTextCacheMisses() > 0 && stats.guiTextCacheBypasses() > 0, "GUI counters");
        config.textCacheLayout = false;
        check(gui(font, a, false) == gui(font, a, false), "GUI toggle independent of world layouts");
        config.textCacheLayout = true;
        config.guiTextCache = false;
        check(gui(font, a, false) != gui(font, a, false), "GUI disabled");
        config.guiTextCache = true;
    }

    private static List<EmptyArea> emptyAreas(Font.PreparedText prepared) {
        var areas = new ArrayList<EmptyArea>();
        prepared.visit(new Font.GlyphVisitor() {
            @Override public void acceptGlyph(TextRenderable.Styled glyph) {}
            @Override public void acceptEffect(TextRenderable effect) {}
            @Override public void acceptEmptyArea(EmptyArea area) { areas.add(area); }
        });
        return areas;
    }

    private static Font.PreparedText gui(Font font, FormattedCharSequence text, boolean includeEmpty) {
        return PreparedTextCache.cached(font, text, 1, 2, -1, false, includeEmpty, 0, false, true, null);
    }

    private static void probes(Font font) {
        var config = SwiftDrawConfig.get();
        config.maxTextWidthEntries = config.maxTextLayoutEntries = 32;
        var custom = new FontDescription.Resource(Identifier.withDefaultNamespace("custom_test"));
        Style[] styles = {Style.EMPTY, Style.EMPTY.withBold(true), Style.EMPTY.withColor(0xabcdef),
                Style.EMPTY.withFont(custom)};
        String chars = "A😀";
        for (Style style : styles) {
            FormattedCharSequence a = FormattedCharSequence.forward(chars, style);
            FormattedCharSequence b = FormattedCharSequence.forward(chars, style);
            check(a != b && gui(font, a, false) == gui(font, b, false), "content key agrees with scratch hash and equality");
            var formatted = FormattedText.of(chars, style);
            TextWidthCache.measureSequence(font, a);
            long hits = SwiftDrawStats.snapshot().textWidthHits();
            check(TextWidthCache.measureFormattedText(font, formatted) == font.width(formatted)
                    && SwiftDrawStats.snapshot().textWidthHits() == hits + 1, "width probe agrees across overloads");
        }
        var equalStyle = Style.EMPTY.withFont(new FontDescription.Resource(Identifier.parse("minecraft:custom_test")));
        check(gui(font, FormattedCharSequence.forward(chars, equalStyle), false)
                == gui(font, FormattedCharSequence.forward(chars, styles[3]), false), "equal independent resource font keys");
        var plain = FormattedCharSequence.forward(chars, styles[0]);
        check(gui(font, plain, false) != gui(font, FormattedCharSequence.forward(chars, Style.EMPTY.withColor(0)), false),
                "full equality resolves null-versus-black color hash collision");
        for (int i = 1; i < styles.length; i++) {
            check(gui(font, plain, false) != gui(font, FormattedCharSequence.forward(chars, styles[i]), false),
                    "layout preserves each glyph-affecting style");
        }
        long hits = SwiftDrawStats.snapshot().textWidthHits();
        TextWidthCache.measureSequence(font, FormattedCharSequence.forward(chars, Style.EMPTY.withColor(0x123456)));
        check(SwiftDrawStats.snapshot().textWidthHits() == hits + 1, "color omitted from width key");

        var bean = ManagementFactory.getPlatformMXBean(com.sun.management.ThreadMXBean.class);
        if (bean != null && bean.isThreadAllocatedMemorySupported()) {
            bean.setThreadAllocatedMemoryEnabled(true);
            // Fresh identities force a content probe on each first pass. Allocate all
            // producers before sampling, so the measurement covers only the two caches.
            var warm = inputs(chars, styles);
            var sample = inputs(chars, styles);
            for (int i = 0; i < 8; i++) hitBatch(font, warm);
            bean.getCurrentThreadAllocatedBytes();
            long before = bean.getCurrentThreadAllocatedBytes();
            hitBatch(font, sample);
            long allocated = bean.getCurrentThreadAllocatedBytes() - before;
            check(allocated == 0, "text identity/content lookup allocated " + allocated + " bytes");
        }
    }

    private static FormattedCharSequence[] inputs(String chars, Style[] styles) {
        var sequences = new FormattedCharSequence[8192];
        for (int i = 0; i < sequences.length; i++) sequences[i] = FormattedCharSequence.forward(chars, styles[i % styles.length]);
        return sequences;
    }

    private static void hitBatch(Font font, FormattedCharSequence[] sources) {
        for (FormattedCharSequence source : sources) {
            gui(font, source, false);
            gui(font, source, false);
            TextWidthCache.measureSequence(font, source);
            TextWidthCache.measureSequence(font, source);
        }
    }

    private static FormattedCharSequence[] factoryInputs() {
        var colored = Style.EMPTY.withColor(0x336699);
        var bold = Style.EMPTY.withBold(true);
        return new FormattedCharSequence[] {
            text("plain sign"),
            FormattedCharSequence.forward("colored sign", colored),
            FormattedCharSequence.fromPair(text("pair"), FormattedCharSequence.forward(" 1", bold)),
            FormattedCharSequence.fromList(List.of(text("list"), FormattedCharSequence.forward(" 2", colored), text("!"))),
            FormattedBidiReorder.reorder(Component.literal("left ").withStyle(colored)
                    .append(Component.literal("(אב)").withStyle(bold)).append(" right"), false),
            FormattedBidiReorder.reorder(FormattedText.of("(גד)"), true),
        };
    }

    private static Font.PreparedText wrappedLayout(Font font, FormattedCharSequence source, boolean outline, boolean gui) {
        return PreparedTextCache.cached(font, source, 3, -2, 0xffaaccee, false, gui, 0, outline, gui, outline ? OUTLINE : PREPARE);
    }

    private static void factorySequences(Font font) {
        PreparedTextCache.clear();
        TextWidthCache.clear();
        var warm = factoryInputs();
        var rebuilt = factoryInputs();
        for (int i = 0; i < warm.length; i++) {
            var source = warm[i];
            var copy = rebuilt[i];
            check(source != copy, "factory test exercises independently rebuilt sources");
            int width = font.width(source);
            check(TextWidthCache.measureSequence(font, source, SEQUENCE_WIDTH) == width, "factory width matches vanilla");
            var stats = SwiftDrawStats.snapshot();
            check(TextWidthCache.measureSequence(font, copy, SEQUENCE_WIDTH) == width
                    && SwiftDrawStats.snapshot().textWidthHits() == stats.textWidthHits() + 1, "rebuilt factory width hit");
            var prepared = wrappedLayout(font, source, false, false);
            check(visited(font.prepareText(source, 3, -2, 0xffaaccee, false, false, 0)).equals(visited(prepared))
                    && wrappedLayout(font, copy, false, false) == prepared, "factory foreground replay and content hit");
            var outline = wrappedLayout(font, source, true, false);
            check(visited(font.prepare8xTextOutline(source, 3, -2, 0xffaaccee)).equals(visited(outline))
                    && wrappedLayout(font, copy, true, false) == outline, "factory eight-pass outline replay and content hit");
            var gui = wrappedLayout(font, source, false, true);
            var pose = new Matrix3x2f().translation(7, 10);
            var scissor = new ScreenRectangle(10, 9, 12, 4);
            var state = new GuiTextRenderState(font, source, pose, 3, -2, 0xffaaccee, 0, false, true, scissor);
            check(wrappedLayout(font, copy, false, true) == gui
                    && state.bounds().equals(scissor.intersection(gui.bounds().transformMaxBounds(pose)))
                    && emptyAreas(gui).equals(emptyAreas(font.prepareText(source, 3, -2, 0xffaaccee, false, true, 0))),
                    "factory GUI hook caches preparation and preserves bounds and hit areas");
        }
    }

    private static void mutableSequences(Font font) {
        var children = new ArrayList<>(List.of(text("q"), text("r")));
        var source = FormattedCharSequence.fromList(children);
        Operation<Integer> width = args -> {
            check(args[1] != source, "wrapped factory width gets replay on a miss");
            return SEQUENCE_WIDTH.call(args);
        };
        Operation<Font.PreparedText> prepare = args -> {
            check(args[1] != source, "wrapped factory layout gets replay on a miss");
            return PREPARE.call(args);
        };
        Operation<Font.PreparedText> outline = args -> {
            check(args[1] != source, "wrapped factory outline gets replay on a miss");
            return OUTLINE.call(args);
        };
        check(TextWidthCache.measureSequence(font, source, width) == 6, "mutable composite original width");
        var old = PreparedTextCache.cached(font, source, 0, 0, -1, false, false, 0, false, false, prepare);
        var oldOutline = PreparedTextCache.cached(font, source, 0, 0, -1, false, false, 0, true, false, outline);
        children.set(1, text("rstu"));
        check(TextWidthCache.measureSequence(font, source, width) == 15, "same composite immediately sees edited list width");
        var updated = PreparedTextCache.cached(font, source, 0, 0, -1, false, false, 0, false, false, prepare);
        var updatedOutline = PreparedTextCache.cached(font, source, 0, 0, -1, false, false, 0, true, false, outline);
        check(old != updated && visited(updated).equals(visited(font.prepareText(source, 0, 0, -1, false, false, 0)))
                && oldOutline != updatedOutline && visited(updatedOutline).equals(visited(font.prepare8xTextOutline(source, 0, 0, -1))),
                "same composite immediately sees edited foreground and outline");
        check(TextWidthCache.measureSign(font, source, SEQUENCE_WIDTH) == 15 && !TextWidthCache.blankSign(font, source),
                "mutable sign with ink");
        children.clear();
        check(TextWidthCache.measureSign(font, source, SEQUENCE_WIDTH) == 0 && TextWidthCache.blankSign(font, source),
                "mutable sign skips a line that becomes empty");
        children.add(text("INK"));
        check(!TextWidthCache.blankSign(font, source) && TextWidthCache.measureSign(font, source, SEQUENCE_WIDTH) == 9,
                "Mutable sign submits ink appended between measurement and submission");

        int[] visits = {0};
        FormattedCharSequence stateful = sink -> sink.accept(0, ++visits[0] == 1 ? Style.EMPTY.withObfuscated(true)
                : Style.EMPTY, 'a') && (visits[0] == 1 || sink.accept(1, Style.EMPTY, 'b'));
        var wrapped = FormattedCharSequence.fromList(new ArrayList<>(List.of(FormattedCharSequence.EMPTY, stateful)));
        check(TextWidthCache.measureSequence(font, wrapped, SEQUENCE_WIDTH) == 3 && visits[0] == 1,
                "rejected composite visits its obfuscated stateful child once for width");
        visits[0] = 0;
        check(visited(wrappedLayout(font, wrapped, false, false)).size() == 1 && visits[0] == 1,
                "rejected composite visits its stateful child once for layout");
        visits[0] = 0;
        check(visited(wrappedLayout(font, wrapped, true, false)).size() == 15 && visits[0] == 8,
                "rejected composite preserves eight distinct outline visits");

        visits[0] = 0;
        var mapped = FormattedCharSequence.forward("Q", Style.EMPTY, cp -> cp + visits[0]++);
        var mappedPair = FormattedCharSequence.fromPair(text("p"), mapped);
        check(TextWidthCache.measureSequence(font, mappedPair, SEQUENCE_WIDTH) == 6 && visits[0] == 1,
                "custom codepoint mapper belongs to vanilla width traversal");
        wrappedLayout(font, mappedPair, true, false);
        check(visits[0] == 9, "custom codepoint mapper belongs to all eight vanilla outline passes");

        var longLine = FormattedCharSequence.fromPair(text("x".repeat(512)), text("x"));
        check(TextWidthCache.measureSequence(font, longLine, SEQUENCE_WIDTH) == 1539
                && visited(wrappedLayout(font, longLine, false, false)).size() == 513,
                "oversized factory fallback retains all characters");
    }

    private static void retainedTextReplays(Font font) {
        TextWidthCache.clear();
        PreparedTextCache.clear();
        var children = new ArrayList<>(List.of(text("IN"), text("K")));
        var source = FormattedCharSequence.fromList(children);
        var escaped = new ArrayList<FormattedCharSequence>();
        Operation<Integer> width = args -> {
            escaped.add((FormattedCharSequence) args[1]);
            return SEQUENCE_WIDTH.call(args);
        };
        Operation<Font.PreparedText> prepare = args -> {
            escaped.add((FormattedCharSequence) args[1]);
            return PREPARE.call(args);
        };
        Operation<Font.PreparedText> outline = args -> {
            escaped.add((FormattedCharSequence) args[1]);
            return OUTLINE.call(args);
        };
        for (int i = 0; i < 2; i++) {
            check(TextWidthCache.measureSequence(font, source, width) == 9
                    && TextWidthCache.measureSign(font, source, width) == 9, "Wrapped widths replay the captured ink");
            check(visited(PreparedTextCache.cached(font, source, 0, 0, -1, false, false, 0, false, false, prepare)).size() == 3
                    && visited(PreparedTextCache.cached(font, source, 0, 0, -1, false, false, 0, true, false, outline)).size() == 24,
                    "Wrapped foreground and outline replay the captured ink");
        }
        check(escaped.size() == 4, "Only the four cold calls reach the wrappers");
        children.clear();
        TextWidthCache.clear();
        PreparedTextCache.clear();
        for (var replay : escaped) {
            var chars = new StringBuilder();
            check(replay.accept((index, style, cp) -> {
                chars.appendCodePoint(cp);
                return true;
            }) && chars.toString().equals("INK"), "Retained replay survives cache release and edits to its producer");
        }

        var immutable = text("INK");
        escaped.clear();
        TextWidthCache.measureSequence(font, immutable, width);
        TextWidthCache.measureSign(font, immutable, width);
        PreparedTextCache.cached(font, immutable, 0, 0, -1, false, false, 0, false, false, prepare);
        check(escaped.size() == 3 && escaped.stream().allMatch(input -> input == immutable),
                "Immutable producers reach each wrapper directly");
    }

    private static void layoutSites(Font font) {
        var source = text("INK");
        for (boolean guiFirst : new boolean[] {false, true}) {
            PreparedTextCache.clear();
            var warmed = PreparedTextCache.cached(font, source, 0, 0, -1, false, false, 0, false, guiFirst, PREPARE);
            check(visited(warmed).size() == 3, "The first site caches the original layout");
            int[] calls = {0};
            Operation<Font.PreparedText> other = args -> {
                calls[0]++;
                args[1] = text("INKINK");
                return PREPARE.call(args);
            };
            var prepared = PreparedTextCache.cached(font, source, 0, 0, -1, false, false, 0, false, !guiFirst, other);
            check(visited(prepared).size() == 6 && calls[0] == 1,
                    "The other site runs its own wrapper with identical layout parameters");
            check(PreparedTextCache.cached(font, source, 0, 0, -1, false, false, 0, false, !guiFirst, other) == prepared
                    && calls[0] == 1, "The other site can reuse its own layout");
        }
    }

    private static void evictedWidthHints(Font font) throws ReflectiveOperationException {
        var config = SwiftDrawConfig.get();
        int previousLimit = config.maxTextWidthEntries;
        config.maxTextWidthEntries = 1;
        TextWidthCache.clear();
        try {
            var widths = TextWidthCache.class.getDeclaredField("WIDTHS");
            widths.setAccessible(true);
            Object cache = widths.get(null);
            var sourcesField = cache.getClass().getDeclaredField("sources");
            sourcesField.setAccessible(true);
            var sources = (Object[]) sourcesField.get(cache);
            var first = Component.literal("retained");
            TextWidthCache.measureFormattedText(font, first);
            int firstSlot = 0;
            while (firstSlot < sources.length && sources[firstSlot] != first) firstSlot++;
            check(firstSlot < sources.length, "The mutable leaf has an identity hint");

            MutableComponent alias = null;
            for (int i = 0; i < 4096; i++) {
                var candidate = Component.literal("retained");
                TextWidthCache.measureFormattedText(font, candidate);
                if (sources[firstSlot] == first) {
                    alias = candidate;
                    break;
                }
                TextWidthCache.measureFormattedText(font, first);
            }
            check(alias != null, "Two identities share the same width entry in separate hint slots");
            first.append(" child");
            TextWidthCache.measureFormattedText(font, Component.literal("evicts"));
            for (Object source : sources) {
                check(source != first && source != alias, "Eviction releases every strong source reference for the entry");
            }
            TextWidthCache.clear();
            for (Object source : sources) check(source == null, "Clear releases all identity sources");
        } finally {
            config.maxTextWidthEntries = previousLimit;
        }
    }

    private static MutableComponent nameplate() {
        return Component.literal("leader ").withStyle(Style.EMPTY.withBold(true)
                .withFont(new FontDescription.Resource(Identifier.withDefaultNamespace("nameplate_test"))))
                .append(Component.literal("rank").withColor(0x336699)
                        .append(Component.literal(" member").withStyle(Style.EMPTY.withBold(false))));
    }

    private static void nameplates(Font font) {
        var tree = nameplate();
        var equal = nameplate();
        int[] calls = {0};
        Operation<Integer> original = args -> {
            check(args[1] == tree, "nameplate miss retains its FormattedText operation");
            calls[0]++;
            return FORMATTED_WIDTH.call(args);
        };
        int oldWidth = font.width(tree);
        check(TextWidthCache.measureFormattedText(font, tree, original) == oldWidth, "nested style inheritance matches vanilla width");
        check(TextWidthCache.measureFormattedText(font, equal, original) == oldWidth && calls[0] == 1,
                "rebuilt nameplate shares content across distinct components");
        var sibling = (MutableComponent) tree.getSiblings().getFirst();
        sibling.setStyle(Style.EMPTY.withBold(false));
        int newWidth = font.width(tree);
        check(newWidth != oldWidth && TextWidthCache.measureFormattedText(font, tree, original) == newWidth && calls[0] == 2,
                "changing descendant style invalidates the width key immediately");
        sibling.append(Component.literal(" §llegacy§r end"));
        check(TextWidthCache.measureFormattedText(font, tree, original) == font.width(tree), "inherited legacy formatting width");
    }

    private static void factoryAllocations(Font font) {
        var bean = ManagementFactory.getPlatformMXBean(com.sun.management.ThreadMXBean.class);
        check(bean != null && bean.isThreadAllocatedMemorySupported(), "allocation measurement requires thread allocation tracking");
        bean.setThreadAllocatedMemoryEnabled(true);
        var warm = factoryInputs();
        var sample = factoryInputs();
        var warmNameplate = nameplate();
        var sampleNameplate = nameplate();
        int repetitions = 8192;
        for (int i = 0; i < 8; i++) factoryBatch(font, warm, warmNameplate, repetitions);
        // Warm the fresh-identity path before measuring a different set of producers.
        factoryBatch(font, factoryInputs(), nameplate(), repetitions);
        // Keep the diagnostic sampler and input construction outside the measured batch.
        bean.getCurrentThreadAllocatedBytes();
        var before = SwiftDrawStats.snapshot();
        long allocatedBefore = bean.getCurrentThreadAllocatedBytes();
        factoryBatch(font, sample, sampleNameplate, repetitions);
        long allocated = bean.getCurrentThreadAllocatedBytes() - allocatedBefore;
        var after = SwiftDrawStats.snapshot();
        long plans = (long) repetitions * sample.length;
        long widths = after.textWidthHits() - before.textWidthHits();
        long layouts = after.textLayoutHits() - before.textLayoutHits();
        long gui = after.guiTextCacheHits() - before.guiTextCacheHits();
        check(widths == plans * 2 + repetitions && layouts == plans * 2 && gui == plans, "all warmed factory calls hit");
        check(allocated == 0, "warmed factory and nameplate lookups allocated " + allocated + " bytes");
        System.out.printf("Warmed text hits: %,d width/sign, %,d foreground/outline, %,d GUI, %,d allocated bytes%n",
                widths, layouts, gui, allocated);
    }

    private static void factoryBatch(Font font, FormattedCharSequence[] sources, FormattedText nameplate, int repetitions) {
        for (int i = 0; i < repetitions; i++) {
            for (FormattedCharSequence source : sources) {
                TextWidthCache.measureSequence(font, source, SEQUENCE_WIDTH);
                TextWidthCache.measureSign(font, source, SEQUENCE_WIDTH);
                TextWidthCache.blankSign(font, source);
                wrappedLayout(font, source, false, false);
                wrappedLayout(font, source, true, false);
                wrappedLayout(font, source, false, true);
            }
            TextWidthCache.measureFormattedText(font, nameplate, FORMATTED_WIDTH);
        }
    }

    private static void signs(Font font) {
        var space = new SpaceFont();
        check(TextSafety.blankGlyph(space, Style.EMPTY, ' '), "invisible space");
        check(!TextSafety.blankGlyph(space, Style.EMPTY, '\t'), "resource pack draws whitespace");
        check(!TextSafety.blankGlyph(space, Style.EMPTY.withUnderlined(true), ' '), "underlined space");
        check(!TextSafety.blankGlyph(space, Style.EMPTY.withStrikethrough(true), ' '), "struck space");
        check(!TextSafety.blankGlyph(space, Style.EMPTY.withObfuscated(true), ' '), "obfuscated space");
        var line = text("sign");
        int[] calls = {0};
        com.llamalad7.mixinextras.injector.wrapoperation.Operation<Integer> measure = args -> {
            calls[0]++;
            return font.width((FormattedCharSequence) args[1]);
        };
        check(TextWidthCache.measureSign(font, line, measure) == 12 && !TextWidthCache.blankSign(font, line), "sign width and ink");
        check(TextWidthCache.measureSign(font, line, measure) == 12 && calls[0] == 1, "sign metrics retained per line");
        RenderGeneration.advanceResourceGeneration();
        TextWidthCache.measureSign(font, line, measure);
        check(calls[0] == 2, "font reload recomputes sign metrics");
        calls[0] = 0;
        FormattedCharSequence dynamic = sink -> { calls[0]++; return text("xyz").accept(sink); };
        check(TextWidthCache.measureSign(font, dynamic, null) == 9 && !TextWidthCache.blankSign(font, dynamic)
                && calls[0] == 1, "sign blank check never probes unknown producer");
        check(TextWidthCache.blankSign(font, FormattedCharSequence.EMPTY), "empty sign");
    }

    private static void glyphLease(Font font) throws ReflectiveOperationException {
        var consumer = shell(BufferBuilder.class);
        var glyph = visited(layout(font, "a")).getFirst();
        var outer = new Matrix4f[1];
        try {
            GuiRenderAccel.buildGlyph(consumer, args -> {
                outer[0] = GuiRenderAccel.glyphMatrix(glyph, consumer);
                outer[0].translation(7, 3, 2);
                GuiRenderAccel.buildGlyph(consumer, nestedArgs -> {
                    var nested = GuiRenderAccel.glyphMatrix(glyph, consumer);
                    check(nested != outer[0] && nested.equals(new Matrix4f()), "nested lease uses fresh identity");
                    nested.translation(99, 99, 99);
                    return null;
                });
                check(outer[0].m30() == 7 && outer[0].m31() == 3, "nested build preserves outer matrix");
                throw new IllegalStateException("test glyph renderer");
            });
            throw new AssertionError("expected renderer failure");
        } catch (IllegalStateException expected) {
            check("test glyph renderer".equals(expected.getMessage()), "original exception propagated");
        }
        GuiRenderAccel.buildGlyph(consumer, args -> {
            var next = GuiRenderAccel.glyphMatrix(glyph, consumer);
            check(next == outer[0] && next.equals(new Matrix4f()), "exception releases and resets render-thread scratch");
            return null;
        });
    }


    private static void bounds() {
        var bounds = new GuiRenderAccel.Bounds();
        var rectangle = new ScreenRectangle(-2, -1, 6, 5);
        check(!bounds.intersects(rectangle), "new node");
        bounds.include(null);
        bounds.include(rectangle);
        // Include zero-sized and inverted rectangles: vanilla uses pairwise strict comparisons.
        for (int x = -4; x <= 6; x++) {
            for (int y = -3; y <= 6; y++) {
                for (int width = -1; width <= 3; width++) {
                    var query = new ScreenRectangle(x, y, width, 2);
                    check(rectangle.intersects(query) == bounds.intersects(query), "single rectangle edge rule");
                }
            }
        }
        bounds.include(new ScreenRectangle(15, 8, 2, 4));
        check(bounds.intersects(new ScreenRectangle(16, 10, 2, 3)), "expanded bounds");
        check(!bounds.intersects(new ScreenRectangle(17, 8, 2, 4)), "touching union edge");
        bounds.includeArea(() -> null);
        check(bounds.intersects(new ScreenRectangle(1000, 1000, 2, 2)), "dynamic area requires vanilla scan");
    }
}
