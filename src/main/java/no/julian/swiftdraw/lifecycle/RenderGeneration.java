package no.julian.swiftdraw.lifecycle;

import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

public final class RenderGeneration {
    private static final System.Logger LOGGER = System.getLogger("SwiftDraw");
    // The current client always replaces font resources as part of the same reload.
    private static final AtomicInteger RESOURCE_AND_FONT_GENERATION = new AtomicInteger();
    private static final AtomicInteger LEVEL_GENERATION = new AtomicInteger();
    private static final CopyOnWriteArrayList<Runnable> RESOURCE_LISTENERS = new CopyOnWriteArrayList<>();
    private static final CopyOnWriteArrayList<Runnable> LEVEL_LISTENERS = new CopyOnWriteArrayList<>();

    private RenderGeneration() {
    }

    public static int resourceGeneration() {
        return RESOURCE_AND_FONT_GENERATION.get();
    }

    public static int levelGeneration() {
        return LEVEL_GENERATION.get();
    }

    public static int fontGeneration() {
        return RESOURCE_AND_FONT_GENERATION.get();
    }

    public static void advanceResourceGeneration() {
        RESOURCE_AND_FONT_GENERATION.incrementAndGet();
        notifyListeners(RESOURCE_LISTENERS);
    }

    public static void advanceLevelGeneration() {
        LEVEL_GENERATION.incrementAndGet();
        notifyListeners(LEVEL_LISTENERS);
    }

    public static void onLevelDetach(boolean hadLevel) {
        if (hadLevel) {
            advanceLevelGeneration();
        }
    }

    public static void onResourceReload(Runnable listener) {
        RESOURCE_LISTENERS.add(Objects.requireNonNull(listener));
    }

    public static void onLevelChange(Runnable listener) {
        LEVEL_LISTENERS.add(Objects.requireNonNull(listener));
    }

    private static void notifyListeners(CopyOnWriteArrayList<Runnable> listeners) {
        for (Runnable listener : listeners) {
            try {
                listener.run();
            } catch (RuntimeException failure) {
                LOGGER.log(System.Logger.Level.WARNING, "SwiftDraw lifecycle listener failed", failure);
            }
        }
    }

    public static void resetForTests() {
        RESOURCE_AND_FONT_GENERATION.set(0);
        LEVEL_GENERATION.set(0);
        RESOURCE_LISTENERS.clear();
        LEVEL_LISTENERS.clear();
    }
}
