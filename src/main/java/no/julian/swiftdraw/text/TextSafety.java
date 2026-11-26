package no.julian.swiftdraw.text;

import com.google.common.collect.ImmutableList;
import it.unimi.dsi.fastutil.ints.Int2IntFunction;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.font.glyphs.BakedGlyph;
import net.minecraft.client.gui.font.glyphs.EmptyGlyph;
import net.minecraft.client.resources.language.FormattedBidiReorder;
import net.minecraft.network.chat.ComponentContents;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.SubStringSource;
import net.minecraft.network.chat.contents.PlainTextContents;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.FormattedCharSink;
import net.minecraft.util.StringDecomposer;
import net.minecraft.util.Unit;

public final class TextSafety {
    static final int MAX_CODE_POINTS = 512;
    static final int WIDTH = 1, OUTLINE = 2, SHADOW = 4, INCLUDE_EMPTY = 8, SIGN = 16, GUI_SITE = 32, WORLD_SITE_2 = 64;
    private static final int MAX_TREE_DEPTH = 8;
    private static final int MAX_SIBLINGS = 16;
    private static final Class<?> EMPTY_GLYPH = new EmptyGlyph(0).bake(null).getClass();
    // These particular factories capture only a String/int and a final Style. Other
    // overloads capture callbacks. Composite/fromList can even capture mutable lists.
    private static final Class<?> FORWARD = FormattedCharSequence.forward("x", Style.EMPTY).getClass();
    private static final Class<?> BACKWARD = FormattedCharSequence.backward("x", Style.EMPTY).getClass();
    private static final Class<?> CODEPOINT = FormattedCharSequence.codepoint(0, Style.EMPTY).getClass();
    private static final Class<?> PAIR = FormattedCharSequence.fromPair(FormattedCharSequence.EMPTY, FormattedCharSequence.EMPTY).getClass();
    private static final Class<?> LIST = FormattedCharSequence.fromList(List.of()).getClass();
    private static final Class<?> MAPPED_FORWARD = FormattedCharSequence.forward("x", Style.EMPTY, i -> i).getClass();
    private static final Class<?> MAPPED_BACKWARD = FormattedCharSequence.backward("x", Style.EMPTY, i -> i).getClass();
    private static final Class<?> JDK_SMALL_LIST = List.of("x").getClass();
    private static final Class<?> JDK_LIST = List.of().getClass();
    private static final Class<?> GUAVA_SINGLETON = ImmutableList.of("x").getClass();
    private static final Class<?> GUAVA_LIST = ImmutableList.of("x", "y").getClass();
    private static final Class<?> ARRAY_VIEW = Arrays.asList("x").getClass();
    private static final Class<?> PLAIN = FormattedText.of("").getClass();
    private static final Class<?> STYLED = FormattedText.of("", Style.EMPTY).getClass();
    private static final Class<?> LITERAL = PlainTextContents.create("x").getClass();

    private TextSafety() {}

    public interface GlyphLookup {
        BakedGlyph swiftdraw$getGlyph(int codePoint, Style style);
    }

    static boolean managed(Font font) {
        Minecraft client = Minecraft.getInstance();
        return client != null && font.getClass() == Font.class && (font == client.font || font == client.fontFilterFishy);
    }

    static boolean identityRepeatable(FormattedCharSequence sequence) {
        Class<?> type = sequence.getClass();
        return sequence == FormattedCharSequence.EMPTY || type == FORWARD || type == BACKWARD || type == CODEPOINT;
    }

    static boolean contentCacheable(FormattedCharSequence sequence) {
        Class<?> type = sequence.getClass();
        // composite uses fromPair/fromList or returns its single child directly.
        return identityRepeatable(sequence) || type == PAIR || type == LIST || type == MAPPED_FORWARD || type == MAPPED_BACKWARD;
    }

    private static VarHandle field(Class<?> owner, String name, Class<?> type) {
        try {
            return MethodHandles.privateLookupIn(owner, MethodHandles.lookup()).findVarHandle(owner, name, type);
        } catch (ReflectiveOperationException | SecurityException ex) {
            return null;
        }
    }

    private static final class SequenceCaptures {
        static final VarHandle FIRST = field(PAIR, "arg$1", FormattedCharSequence.class);
        static final VarHandle SECOND = field(PAIR, "arg$2", FormattedCharSequence.class);
        static final VarHandle CHILDREN = field(LIST, "arg$1", List.class);
        static final VarHandle FORWARD_RUN = field(MAPPED_FORWARD, "arg$1", String.class);
        static final VarHandle BACKWARD_RUN = field(MAPPED_BACKWARD, "arg$1", String.class);
        static final VarHandle FORWARD_STYLE = field(MAPPED_FORWARD, "arg$2", Style.class);
        static final VarHandle BACKWARD_STYLE = field(MAPPED_BACKWARD, "arg$2", Style.class);
        static final VarHandle FORWARD_MAPPER = field(MAPPED_FORWARD, "arg$3", Int2IntFunction.class);
        static final VarHandle BACKWARD_MAPPER = field(MAPPED_BACKWARD, "arg$3", Int2IntFunction.class);
        static final Int2IntFunction MIRROR = mapper(FormattedBidiReorder.reorder(FormattedText.of("א"), true));
        static final Int2IntFunction IDENTITY = mapper(SubStringSource.create(FormattedText.of("x")).substring(0, 1, true).getFirst());

        private static Int2IntFunction mapper(FormattedCharSequence sequence) {
            return BACKWARD_MAPPER != null && sequence.getClass() == MAPPED_BACKWARD
                    ? (Int2IntFunction) BACKWARD_MAPPER.get(sequence) : null;
        }
    }

    private static boolean indexedVanillaList(List<?> list) {
        Class<?> type = list.getClass();
        return type == ArrayList.class || type == ARRAY_VIEW || type == JDK_SMALL_LIST || type == JDK_LIST
                || type == GUAVA_SINGLETON || type == GUAVA_LIST;
    }

    // Inspect captures before invoking any children or callbacks. If a branch is
    // unknown, vanilla still owns every visit to it, including all eight outline passes.
    static boolean capture(FormattedCharSequence sequence, LookupKey probe, int depth) {
        if (sequence == null || depth > MAX_TREE_DEPTH || --probe.sequenceNodes < 0) return false;
        if (identityRepeatable(sequence)) return sequence.accept(probe);
        Class<?> type = sequence.getClass();
        if (type == PAIR && SequenceCaptures.FIRST != null && SequenceCaptures.SECOND != null) {
            return capture((FormattedCharSequence) SequenceCaptures.FIRST.get(sequence), probe, depth + 1)
                    && capture((FormattedCharSequence) SequenceCaptures.SECOND.get(sequence), probe, depth + 1);
        }
        if (type == LIST && SequenceCaptures.CHILDREN != null) {
            var children = (List<?>) SequenceCaptures.CHILDREN.get(sequence);
            if (children == null || !indexedVanillaList(children) || children.size() > MAX_CODE_POINTS) return false;
            for (int i = 0, size = children.size(); i < size; i++) {
                if (!(children.get(i) instanceof FormattedCharSequence child) || !capture(child, probe, depth + 1)) return false;
            }
            return true;
        }
        if (type == MAPPED_FORWARD) return captureMapped(sequence, probe, false, SequenceCaptures.FORWARD_RUN,
                SequenceCaptures.FORWARD_STYLE, SequenceCaptures.FORWARD_MAPPER);
        if (type == MAPPED_BACKWARD) return captureMapped(sequence, probe, true, SequenceCaptures.BACKWARD_RUN,
                SequenceCaptures.BACKWARD_STYLE, SequenceCaptures.BACKWARD_MAPPER);
        return false;
    }

    private static boolean captureMapped(FormattedCharSequence sequence, LookupKey probe, boolean backward,
            VarHandle runField, VarHandle styleField, VarHandle mapperField) {
        if (runField == null || styleField == null || mapperField == null) return false;
        var mapper = (Int2IntFunction) mapperField.get(sequence);
        if (mapper == null || (mapper != SequenceCaptures.MIRROR && mapper != SequenceCaptures.IDENTITY)) return false;
        var run = (String) runField.get(sequence);
        var style = (Style) styleField.get(sequence);
        // Minecraft's decorateOutput boxes codepoints above the Integer cache.
        probe.mapper = mapper;
        try {
            return backward ? StringDecomposer.iterateBackwards(run, style, probe) : StringDecomposer.iterate(run, style, probe);
        } finally {
            probe.mapper = null;
        }
    }

    // A mutable leaf can reuse its hint while its sibling list stays empty and its
    // current style is identical. Trees always need a fresh content probe.
    static Style identityStyle(FormattedText text) {
        if (text.getClass() == PLAIN || text.getClass() == STYLED || text == FormattedText.EMPTY) return Style.EMPTY;
        if (text instanceof MutableComponent leaf && indexedVanillaList(leaf.getSiblings())
                && leaf.getSiblings().isEmpty() && vanillaContents(leaf.getContents())) return leaf.getStyle();
        return null;
    }

    private static boolean vanillaContents(ComponentContents contents) {
        return contents.getClass() == LITERAL || contents == PlainTextContents.EMPTY
                || (contents.getClass() == TranslatableContents.class && ((TranslatableContents) contents).getArgs().length == 0);
    }

    private static final class WidthStyle {
        static final VarHandle FONT = field(Style.class, "font", FontDescription.class);
        static final VarHandle BOLD = field(Style.class, "bold", Boolean.class);
    }

    static boolean isVanillaImmutableTree(FormattedText text) {
        return checkTree(text, 0, MAX_CODE_POINTS * 2) >= 0;
    }

    private static int checkTree(FormattedText text, int depth, int remaining) {
        if (text == null || depth > MAX_TREE_DEPTH || remaining == 0) return -1;
        remaining--;
        if (text.getClass() == PLAIN || text.getClass() == STYLED || text == FormattedText.EMPTY) return remaining;
        if (!(text instanceof MutableComponent node) || !vanillaContents(node.getContents())) return -1;
        var siblings = node.getSiblings();
        if (!indexedVanillaList(siblings) || siblings.size() > MAX_SIBLINGS) return -1;
        for (int i = 0, size = siblings.size(); i < size; i++) {
            remaining = checkTree(siblings.get(i), depth + 1, remaining);
            if (remaining < 0) return -1;
        }
        return remaining;
    }

    static boolean captureWidthTree(MutableComponent node, LookupKey probe, FontDescription inheritedFont, boolean inheritedBold) {
        if (WidthStyle.FONT == null || WidthStyle.BOLD == null) return false;
        Style style = node.getStyle();
        if (!cacheableStyle(style)) return false;
        var localFont = (FontDescription) WidthStyle.FONT.get(style);
        var localBold = (Boolean) WidthStyle.BOLD.get(style);
        FontDescription font = localFont == null ? inheritedFont : localFont;
        boolean bold = localBold == null ? inheritedBold : localBold;
        // Style.applyTo allocates when both styles are nonempty. Width only needs
        // the resolved font and bold flag, which we can pass down separately.
        probe.treeFont = font;
        probe.treeBold = bold;
        if (!node.getContents().visit(probe, Style.EMPTY).isEmpty()) return false;
        var siblings = node.getSiblings();
        for (int i = 0, size = siblings.size(); i < size; i++) {
            if (!captureWidthTree((MutableComponent) siblings.get(i), probe, font, bold)) return false;
        }
        return true;
    }

    static boolean cacheableStyle(Style style) {
        return !style.isObfuscated() && style.getFont() instanceof FontDescription.Resource
                && style.getHoverEvent() == null && style.getClickEvent() == null;
    }

    public static boolean blankGlyph(Font font, Style style, int cp) {
        return Character.isWhitespace(cp) && !style.isUnderlined() && !style.isStrikethrough()
                && !style.isObfuscated() && font instanceof GlyphLookup lookup
                && lookup.swiftdraw$getGlyph(cp, style).getClass() == EMPTY_GLYPH;
    }

    // Both key types use precisely the same equality, including when HashMap invokes
    // equals on the lookup argument. Only LookupKey can change its fields.
    static class Key {
        Font font;
        int x, y, color, background, flags, hash, size;
        int[] points, indices;
        Style[] styles;
        FontDescription[] widthFonts;
        boolean[] bold;

        Key() {}

        Key(LookupKey probe) {
            font = probe.font;
            x = probe.x;
            y = probe.y;
            color = probe.color;
            background = probe.background;
            flags = probe.flags;
            size = probe.size;
            hash = probe.hash;
            points = Arrays.copyOf(probe.points, size);
            if (flags == WIDTH) {
                widthFonts = Arrays.copyOf(probe.widthFonts, size);
                bold = Arrays.copyOf(probe.bold, size);
            } else {
                indices = Arrays.copyOf(probe.indices, size);
                styles = Arrays.copyOf(probe.styles, size);
            }
        }

        boolean sameParameters(Key k) {
            return font == k.font && flags == k.flags && color == k.color && background == k.background
                    && x == k.x && y == k.y;
        }

        @Override public final int hashCode() { return hash; }

        @Override public final boolean equals(Object other) {
            if (this == other) return true;
            if (!(other instanceof Key k) || hash != k.hash || size != k.size || !sameParameters(k)) return false;
            for (int i = 0; i < size; i++) {
                if (points[i] != k.points[i]) return false;
                if (flags == WIDTH) {
                    if (bold[i] != k.bold[i] || !widthFonts[i].equals(k.widthFonts[i])) return false;
                } else if (indices[i] != k.indices[i] || !styles[i].equals(k.styles[i])) return false;
            }
            return true;
        }
    }

    private record Replay(int[] points, int[] indices, Style[] styles) implements FormattedCharSequence {
        @Override public boolean accept(FormattedCharSink sink) {
            for (int i = 0; i < points.length; i++) {
                if (!sink.accept(indices[i], styles[i], points[i])) return false;
            }
            return true;
        }
    }

    static final class LookupKey extends Key implements FormattedCharSequence, FormattedCharSink, FormattedText.StyledContentConsumer<Unit> {
        boolean busy;
        private Style previous;
        private int styleHash;
        private int sequenceNodes;
        private Int2IntFunction mapper;
        private FontDescription treeFont;
        private boolean treeBold;
        int parameterHash;

        LookupKey() {
            points = new int[MAX_CODE_POINTS];
            indices = new int[MAX_CODE_POINTS];
            styles = new Style[MAX_CODE_POINTS];
            widthFonts = new FontDescription[MAX_CODE_POINTS];
            bold = new boolean[MAX_CODE_POINTS];
        }

        void begin(Font f, float originX, float originY, int foreground, int bg, int options) {
            busy = true;
            font = f;
            flags = options;
            x = Float.floatToRawIntBits(originX);
            y = Float.floatToRawIntBits(originY);
            color = foreground;
            background = bg;
            sequenceNodes = MAX_CODE_POINTS * 2;
            hash = 31 * (31 * (31 * (31 * (31 * System.identityHashCode(f) + flags) + x) + y) + color) + bg;
            parameterHash = hash;
        }

        void release() {
            Arrays.fill(styles, 0, size, null);
            if (flags == WIDTH) Arrays.fill(widthFonts, 0, size, null);
            font = null;
            previous = null;
            treeFont = null;
            size = 0;
            busy = false;
        }

        @Override public boolean accept(int index, Style style, int cp) {
            if (size == MAX_CODE_POINTS) return false;
            if (mapper != null) cp = mapper.get(cp);
            if (treeFont != null) return acceptTreeWidth(cp);
            if (previous != style) {
                if (!cacheableStyle(style)) return false;
                previous = style;
                styleHash = 31 * style.getFont().hashCode() + (style.isBold() ? 1 : 0);
                if (flags != WIDTH) {
                    int bits = (style.isItalic() ? 1 : 0) | (style.isUnderlined() ? 2 : 0)
                            | (style.isStrikethrough() ? 4 : 0);
                    styleHash = 31 * styleHash + bits;
                    styleHash = 31 * styleHash + (style.getColor() == null ? 0 : style.getColor().getValue());
                    styleHash = 31 * styleHash + (style.getShadowColor() == null ? 0 : style.getShadowColor());
                }
            }
            points[size] = cp;
            styles[size] = style;
            indices[size] = index;
            if (flags == WIDTH) {
                widthFonts[size] = style.getFont();
                bold[size] = style.isBold();
            }
            size++;
            hash = 31 * (31 * hash + cp) + styleHash;
            if (flags != WIDTH) hash = 31 * hash + index;
            return true;
        }

        private boolean acceptTreeWidth(int cp) {
            points[size] = cp;
            widthFonts[size] = treeFont;
            bold[size++] = treeBold;
            hash = 31 * (31 * hash + cp) + (31 * treeFont.hashCode() + (treeBold ? 1 : 0));
            return true;
        }

        FormattedCharSequence immutableReplay() {
            return new Replay(Arrays.copyOf(points, size), Arrays.copyOf(indices, size), Arrays.copyOf(styles, size));
        }

        @Override public boolean accept(FormattedCharSink sink) {
            for (int i = 0; i < size; i++) {
                if (!sink.accept(indices[i], styles[i], points[i])) return false;
            }
            return true;
        }

        @Override public Optional<Unit> accept(Style style, String run) {
            if (treeFont != null) {
                if (run.indexOf('\u00A7') < 0) {
                    return StringDecomposer.iterate(run, style, this) ? Optional.empty() : FormattedText.STOP_ITERATION;
                }
                // Legacy codes can reset bold mid-run. Let vanilla decompose them
                // from the same effective width style used for the ordinary runs.
                var inheritedFont = treeFont;
                treeFont = null;
                try {
                    return accept(Style.EMPTY.withFont(inheritedFont).withBold(treeBold), run);
                } finally {
                    treeFont = inheritedFont;
                }
            }
            return StringDecomposer.iterateFormatted(run, 0, style, this) ? Optional.empty() : FormattedText.STOP_ITERATION;
        }
    }

    private static final class Entry<V> {
        final Key key;
        final V value;
        final int weight;
        int firstHint = -1;

        Entry(Key key, V value, int weight) {
            this.key = key;
            this.value = value;
            this.weight = weight;
        }
    }

    // Direct-mapped identity hints are generation scoped. Multiple input identities can
    // share an LRU entry. Per-entry links let eviction clear only its occupied slots.
    static final class Cache<V> {
        private static final int SLOTS = 4096;
        final LookupKey probe = new LookupKey();
        private final LinkedHashMap<Key, Entry<V>> entries = new LinkedHashMap<>(64, .75f, true);
        private final Object[] sources = new Object[SLOTS];
        private final Style[] versions = new Style[SLOTS];
        private final Entry<?>[] hints = new Entry<?>[SLOTS];
        private final int[] previousHint = new int[SLOTS];
        private final int[] nextHint = new int[SLOTS];
        private long weight;
        int generation;

        private int slot(Object source) {
            int h = System.identityHashCode(source) ^ probe.parameterHash;
            return (h ^ (h >>> 16)) & (SLOTS - 1);
        }

        V identity(Object source, Style version) {
            int i = slot(source);
            Entry<?> hint = hints[i];
            if (sources[i] == source && versions[i] == version && hint != null && hint.key.sameParameters(probe)) {
                return entries.get(hint.key).value;
            }
            return null;
        }

        V content(Object source, Style version) {
            Entry<V> entry = entries.get(probe);
            if (entry == null) return null;
            if (version != null) remember(source, version, entry);
            return entry.value;
        }

        private void remember(Object source, Style version, Entry<V> entry) {
            int i = slot(source);
            sources[i] = source;
            versions[i] = version;
            if (hints[i] == entry) return;
            if (hints[i] != null) unlinkHint(i);
            hints[i] = entry;
            previousHint[i] = -1;
            nextHint[i] = entry.firstHint;
            if (entry.firstHint != -1) previousHint[entry.firstHint] = i;
            entry.firstHint = i;
        }

        private void unlinkHint(int i) {
            int previous = previousHint[i];
            int next = nextHint[i];
            if (previous == -1) hints[i].firstHint = next;
            else nextHint[previous] = next;
            if (next != -1) previousHint[next] = previous;
        }

        void put(Object source, Style version, V value, int cost, int limit, int budget) {
            if (limit <= 0 || cost > budget) return;
            var entry = new Entry<>(new Key(probe), value, cost);
            entries.put(entry.key, entry);
            weight += cost;
            if (version != null) remember(source, version, entry);
            trim(limit, budget);
        }

        void trim(int limit, int budget) {
            while (!entries.isEmpty() && (entries.size() > limit || weight > budget)) {
                var evicted = entries.pollFirstEntry().getValue();
                weight -= evicted.weight;
                for (int i = evicted.firstHint; i != -1; i = nextHint[i]) {
                    sources[i] = null;
                    versions[i] = null;
                    hints[i] = null;
                }
            }
        }

        void clear() {
            generation++;
            entries.clear();
            Arrays.fill(sources, null);
            Arrays.fill(versions, null);
            Arrays.fill(hints, null);
            weight = 0;
        }
    }
}
