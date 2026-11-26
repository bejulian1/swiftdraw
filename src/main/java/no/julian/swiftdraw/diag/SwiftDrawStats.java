package no.julian.swiftdraw.diag;

import java.util.Arrays;

/** Render-thread diagnostics. Counter updates and frame samples do not allocate. */
public final class SwiftDrawStats {
    private static final long[] FRAME_TIMES = new long[240];

    private static long textLayoutHits;
    private static long textLayoutMisses;
    private static long textLayoutBypasses;
    private static long textWidthHits;
    private static long textWidthMisses;
    private static long blankSignLinesSkipped;
    private static long mapUploadsSkipped;
    private static long mapUploadsExecuted;
    private static long mapDecorationHits;
    private static long mapDecorationMisses;
    private static long mapItemModelsSkipped;
    private static long mapItemModelsResolved;
    private static long featureMaterialHits;
    private static long featureMaterialMisses;
    private static long guiLayerShortcuts;
    private static long guiLayerScansSkipped;
    private static long guiGlyphPosesReused;
    private static long guiTextCacheHits;
    private static long guiTextCacheMisses;
    private static long guiTextCacheBypasses;
    private static long particleLayerFastHits;
    private static long particleLayerSlowLookups;

    private static int nextFrame;
    private static int frameCount;
    private static long lastPresentationNs;
    private static boolean haveLastPresentation;

    private SwiftDrawStats() {
    }

    public static void recordTextLayoutHit() { textLayoutHits++; }
    public static void recordTextLayoutMiss() { textLayoutMisses++; }
    public static void recordTextLayoutBypass() { textLayoutBypasses++; }
    public static void recordTextWidthHit() { textWidthHits++; }
    public static void recordTextWidthMiss() { textWidthMisses++; }
    public static void recordBlankSignLineSkipped() { blankSignLinesSkipped++; }
    public static void recordMapUploadSkipped() { mapUploadsSkipped++; }
    public static void recordMapUploadExecuted() { mapUploadsExecuted++; }
    public static void recordMapDecorationHit() { mapDecorationHits++; }
    public static void recordMapDecorationMiss() { mapDecorationMisses++; }
    public static void recordMapItemModelSkipped() { mapItemModelsSkipped++; }
    public static void recordMapItemModelResolved() { mapItemModelsResolved++; }
    public static void recordFeatureMaterialHit() { featureMaterialHits++; }
    public static void recordFeatureMaterialMiss() { featureMaterialMisses++; }
    public static void recordGuiLayerShortcut() { guiLayerShortcuts++; }
    public static void recordGuiLayerScanSkipped() { guiLayerScansSkipped++; }
    public static void recordGuiGlyphPoseReused() { guiGlyphPosesReused++; }
    public static void recordGuiTextCacheHit() { guiTextCacheHits++; }
    public static void recordGuiTextCacheMiss() { guiTextCacheMisses++; }
    public static void recordGuiTextCacheBypass() { guiTextCacheBypasses++; }
    public static void recordParticleLayerFastHit() { particleLayerFastHits++; }
    public static void recordParticleLayerSlowLookup() { particleLayerSlowLookups++; }

    public static void recordFrameTimeNs(long frameNs) {
        if (frameNs <= 0) {
            return;
        }
        FRAME_TIMES[nextFrame] = frameNs;
        nextFrame = (nextFrame + 1) % FRAME_TIMES.length;
        if (frameCount < FRAME_TIMES.length) {
            frameCount++;
        }
    }

    public static void recordPresentation(long nowNs) {
        if (haveLastPresentation) {
            recordFrameTimeNs(nowNs - lastPresentationNs);
        }
        lastPresentationNs = nowNs;
        haveLastPresentation = true;
    }

    public static void clearPresentationBaseline() {
        haveLastPresentation = false;
    }

    public static void reset() {
        textLayoutHits = 0;
        textLayoutMisses = 0;
        textLayoutBypasses = 0;
        textWidthHits = 0;
        textWidthMisses = 0;
        blankSignLinesSkipped = 0;
        mapUploadsSkipped = 0;
        mapUploadsExecuted = 0;
        mapDecorationHits = 0;
        mapDecorationMisses = 0;
        mapItemModelsSkipped = 0;
        mapItemModelsResolved = 0;
        featureMaterialHits = 0;
        featureMaterialMisses = 0;
        guiLayerShortcuts = 0;
        guiLayerScansSkipped = 0;
        guiGlyphPosesReused = 0;
        guiTextCacheHits = 0;
        guiTextCacheMisses = 0;
        guiTextCacheBypasses = 0;
        particleLayerFastHits = 0;
        particleLayerSlowLookups = 0;
        nextFrame = 0;
        frameCount = 0;
        clearPresentationBaseline();
    }

    public static Snapshot snapshot() {
        double averageMs = 0;
        double p95Ms = 0;
        if (frameCount > 0) {
            double sumNs = 0;
            for (int index = 0; index < frameCount; index++) {
                sumNs += FRAME_TIMES[index];
            }
            averageMs = sumNs / frameCount / 1_000_000;
            long[] ordered = Arrays.copyOf(FRAME_TIMES, frameCount);
            Arrays.sort(ordered);
            int rank = (95 * frameCount + 99) / 100;
            p95Ms = ordered[rank - 1] / 1_000_000.0;
        }

        return new Snapshot(
            textLayoutHits, textLayoutMisses, textLayoutBypasses, textWidthHits, textWidthMisses,
            blankSignLinesSkipped, mapUploadsSkipped, mapUploadsExecuted, mapDecorationHits, mapDecorationMisses,
            mapItemModelsSkipped, mapItemModelsResolved, featureMaterialHits, featureMaterialMisses,
            guiLayerShortcuts, guiLayerScansSkipped, guiGlyphPosesReused, guiTextCacheHits, guiTextCacheMisses, guiTextCacheBypasses,
            particleLayerFastHits, particleLayerSlowLookups, frameCount, averageMs, p95Ms
        );
    }

    public record Snapshot(
        long textLayoutHits, long textLayoutMisses, long textLayoutBypasses, long textWidthHits, long textWidthMisses,
        long blankSignLinesSkipped, long mapUploadsSkipped, long mapUploadsExecuted, long mapDecorationHits,
        long mapDecorationMisses, long mapItemModelsSkipped, long mapItemModelsResolved,
        long featureMaterialHits, long featureMaterialMisses, long guiLayerShortcuts, long guiLayerScansSkipped,
        long guiGlyphPosesReused, long guiTextCacheHits, long guiTextCacheMisses, long guiTextCacheBypasses,
        long particleLayerFastHits, long particleLayerSlowLookups,
        int frameSamples, double avgFrameMs, double p95FrameMs
    ) {
    }
}
