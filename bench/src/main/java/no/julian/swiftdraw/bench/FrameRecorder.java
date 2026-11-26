package no.julian.swiftdraw.bench;

import com.google.gson.JsonObject;
import jdk.jfr.Event;
import jdk.jfr.Name;
import jdk.jfr.Recording;
import jdk.jfr.consumer.RecordedEvent;
import jdk.jfr.consumer.RecordingFile;

import java.io.BufferedWriter;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

public final class FrameRecorder implements AutoCloseable {
    public enum Stage {
        GAME_EXTRACT("extract"),
        GAME_RENDER("render"),
        FEATURES("submitFeatures"),
        GUI("guiRender"),
        PARTICLE_EXTRACT("particleExtract"),
        PARTICLE_SUBMIT("particleSubmit");

        final String key;

        Stage(String key) {
            this.key = key;
        }
    }

    @Name("swiftdraw.BenchmarkScore")
    static final class ScoreWindow extends Event {}

    private static final Stage[] STAGES = Stage.values();
    private static final int STRIDE = STAGES.length;
    private static final double MILLION = 1_000_000.0;
    private static final int MAX_FPS = 2_500;

    private final long renderThread = Thread.currentThread().threadId();
    private final ThreadMXBean threadBean = ManagementFactory.getThreadMXBean();
    private final com.sun.management.ThreadMXBean allocationBean;
    private final boolean cpuAvailable;
    private final long warmupNs;
    private final long requestedScoreNs;
    private final long[] frameIntervals;
    private final long[] stageWall;
    private final long[] stageCpu;
    private final long[] exclusiveWall;
    private final long[] exclusiveCpu;
    private final int[] stageCalls;
    private final long[] startWall = new long[STRIDE];
    private final long[] startCpu = new long[STRIDE];
    private final long[] childrenWall = new long[STRIDE];
    private final long[] childrenCpu = new long[STRIDE];
    private final long[] currentWall = new long[STRIDE];
    private final long[] currentCpu = new long[STRIDE];
    private final long[] currentExclusiveWall = new long[STRIDE];
    private final long[] currentExclusiveCpu = new long[STRIDE];
    private final int[] currentCalls = new int[STRIDE];
    private final Stage[] stack = new Stage[STRIDE];
    private final Recording gc = new Recording();

    private Instant startInstant;
    private Instant endInstant;
    private ScoreWindow marker;
    private long warmupStart;
    private long scoreStart;
    private long lastPresent;
    private long startAllocated;
    private long endAllocated;
    private int samples;
    private int depth;
    private boolean measuring;

    FrameRecorder(int warmupSec, int scoreSec) {
        warmupNs = Duration.ofSeconds(warmupSec).toNanos();
        requestedScoreNs = Duration.ofSeconds(scoreSec).toNanos();
        int capacity = Math.multiplyExact(scoreSec + 1, MAX_FPS);
        frameIntervals = new long[capacity];
        stageWall = new long[capacity * STRIDE];
        stageCpu = new long[capacity * STRIDE];
        exclusiveWall = new long[capacity * STRIDE];
        exclusiveCpu = new long[capacity * STRIDE];
        stageCalls = new int[capacity * STRIDE];
        if (threadBean.isCurrentThreadCpuTimeSupported() && !threadBean.isThreadCpuTimeEnabled()) {
            threadBean.setThreadCpuTimeEnabled(true);
        }
        cpuAvailable = threadBean.isCurrentThreadCpuTimeSupported() && threadBean.isThreadCpuTimeEnabled();
        if (threadBean instanceof com.sun.management.ThreadMXBean jvm && jvm.isThreadAllocatedMemorySupported()) {
            if (!jvm.isThreadAllocatedMemoryEnabled()) {
                jvm.setThreadAllocatedMemoryEnabled(true);
            }
            allocationBean = jvm;
        } else {
            allocationBean = null;
        }
        gc.enable("jdk.GCPhasePause").withoutThreshold().withoutStackTrace();
        gc.enable(ScoreWindow.class).withoutThreshold().withoutStackTrace();
        gc.setName("SwiftDraw benchmark GC pauses");
        gc.start();
    }

    void beginFrame() {
        if (!measuring) {
            return;
        }
        depth = 0;
        Arrays.fill(currentWall, 0);
        Arrays.fill(currentCpu, 0);
        Arrays.fill(currentExclusiveWall, 0);
        Arrays.fill(currentExclusiveCpu, 0);
        Arrays.fill(currentCalls, 0);
    }

    void enter(Stage stage) {
        if (!measuring || Thread.currentThread().threadId() != renderThread) {
            return;
        }
        int slot = depth++;
        stack[slot] = stage;
        childrenWall[slot] = 0;
        childrenCpu[slot] = 0;
        startWall[slot] = System.nanoTime();
        startCpu[slot] = cpuTime();
    }

    void leave(Stage stage) {
        if (!measuring || Thread.currentThread().threadId() != renderThread) {
            return;
        }
        long cpuNow = cpuTime();
        long wallNow = System.nanoTime();
        if (depth == 0 || stack[depth - 1] != stage) {
            throw new IllegalStateException("Unexpected benchmark stage order for " + stage);
        }
        int slot = --depth;
        int key = stage.ordinal();
        long wall = wallNow - startWall[slot];
        long cpu = cpuNow - startCpu[slot];
        currentCalls[key]++;
        currentWall[key] += wall;
        currentCpu[key] += cpu;
        currentExclusiveWall[key] += wall - childrenWall[slot];
        currentExclusiveCpu[key] += cpu - childrenCpu[slot];
        if (slot > 0) {
            childrenWall[slot - 1] += wall;
            childrenCpu[slot - 1] += cpu;
        }
    }

    private long cpuTime() {
        return cpuAvailable ? threadBean.getCurrentThreadCpuTime() : 0;
    }

    private long allocatedBytes() {
        return allocationBean != null ? allocationBean.getCurrentThreadAllocatedBytes() : -1;
    }

    boolean isMeasuring() {
        return measuring;
    }

    boolean present(long now) {
        if (warmupStart == 0) {
            warmupStart = now;
        }
        if (!measuring) {
            if (now - warmupStart >= warmupNs) {
                marker = new ScoreWindow();
                marker.begin();
                startInstant = Instant.now();
                startAllocated = allocatedBytes();
                scoreStart = lastPresent = now;
                measuring = true;
            }
            return false;
        }
        if (depth != 0) {
            throw new IllegalStateException("Unfinished timing stage at presentation");
        }
        if (samples >= frameIntervals.length) {
            throw new IllegalStateException("Frame buffer overflow");
        }
        int offset = samples * STRIDE;
        frameIntervals[samples++] = now - lastPresent;
        lastPresent = now;
        System.arraycopy(currentWall, 0, stageWall, offset, STRIDE);
        System.arraycopy(currentCpu, 0, stageCpu, offset, STRIDE);
        System.arraycopy(currentExclusiveWall, 0, exclusiveWall, offset, STRIDE);
        System.arraycopy(currentExclusiveCpu, 0, exclusiveCpu, offset, STRIDE);
        System.arraycopy(currentCalls, 0, stageCalls, offset, STRIDE);
        if (now - scoreStart < requestedScoreNs) {
            return false;
        }
        endAllocated = allocatedBytes();
        endInstant = Instant.now();
        marker.commit();
        measuring = false;
        return true;
    }

    JsonObject write(Path directory) throws IOException {
        if (endInstant == null || samples == 0) {
            throw new IllegalStateException("No completed score window");
        }
        gc.stop();
        Path events = directory.resolve("gc.jfr");
        gc.dump(events);

        JsonObject result = new JsonObject();
        long elapsed = lastPresent - scoreStart;
        long[] sorted = Arrays.copyOf(frameIntervals, samples);
        Arrays.sort(sorted);
        int slowCount = (samples + 99) / 100;
        long slowSum = 0;
        for (int i = samples - slowCount; i < samples; i++) {
            slowSum += sorted[i];
        }
        result.addProperty("frames", samples);
        result.addProperty("elapsedSec", elapsed / 1_000_000_000.0);
        result.addProperty("avgFps", 1_000_000_000.0 * samples / elapsed);
        result.addProperty("onePercentLowFps", 1_000_000_000.0 * slowCount / slowSum);
        result.addProperty("p50FrameMs", percentile(sorted, 0.50) / MILLION);
        result.addProperty("p95FrameMs", percentile(sorted, 0.95) / MILLION);
        result.addProperty("p99FrameMs", percentile(sorted, 0.99) / MILLION);
        if (startAllocated >= 0 && endAllocated >= startAllocated) {
            result.addProperty("allocMiBPerSec", (endAllocated - startAllocated) / (1024.0 * 1024)
                    / (elapsed / 1_000_000_000.0));
        }
        result.addProperty("threadCpuAvailable", cpuAvailable);
        result.addProperty("threadAllocationAvailable", startAllocated >= 0 && endAllocated >= startAllocated);
        result.add("stages", summarizeStages());
        result.add("gc", gcSummary(events));
        writeFrames(directory.resolve("frames.csv"));
        return result;
    }

    private JsonObject summarizeStages() {
        JsonObject stages = new JsonObject();
        for (Stage stage : STAGES) {
            int index = stage.ordinal();
            long calls = 0;
            long wall = 0;
            long cpu = 0;
            long ownWall = 0;
            long ownCpu = 0;
            for (int i = 0; i < samples; i++, index += STRIDE) {
                calls += stageCalls[index];
                wall += stageWall[index];
                cpu += stageCpu[index];
                ownWall += exclusiveWall[index];
                ownCpu += exclusiveCpu[index];
            }
            if (calls == 0) {
                throw new IllegalStateException("Benchmark missed stage " + stage.key);
            }
            JsonObject row = new JsonObject();
            row.addProperty("calls", calls);
            row.addProperty("wallMsPerFrame", wall / MILLION / samples);
            row.addProperty("exclusiveWallMsPerFrame", ownWall / MILLION / samples);
            if (cpuAvailable) {
                row.addProperty("cpuMsPerFrame", cpu / MILLION / samples);
                row.addProperty("exclusiveCpuMsPerFrame", ownCpu / MILLION / samples);
            }
            stages.add(stage.key, row);
        }
        JsonObject particleExtract = stages.getAsJsonObject(Stage.PARTICLE_EXTRACT.key);
        JsonObject particleSubmit = stages.getAsJsonObject(Stage.PARTICLE_SUBMIT.key);
        JsonObject particles = new JsonObject();
        particles.addProperty("wallMsPerFrame", particleExtract.get("wallMsPerFrame").getAsDouble()
                + particleSubmit.get("wallMsPerFrame").getAsDouble());
        if (cpuAvailable) {
            particles.addProperty("cpuMsPerFrame", particleExtract.get("cpuMsPerFrame").getAsDouble()
                    + particleSubmit.get("cpuMsPerFrame").getAsDouble());
        }
        stages.add("particles", particles);
        return stages;
    }

    private void writeFrames(Path output) throws IOException {
        try (BufferedWriter writer = Files.newBufferedWriter(output)) {
            writer.write("frame,present_offset_ns,interval_ns");
            for (Stage stage : STAGES) {
                writer.write("," + stage.key + "_calls," + stage.key + "_wall_ns," + stage.key
                        + "_cpu_ns," + stage.key + "_exclusive_wall_ns," + stage.key + "_exclusive_cpu_ns");
            }
            writer.newLine();
            long timestamp = 0;
            StringBuilder row = new StringBuilder(384);
            for (int i = 0; i < samples; i++) {
                long interval = frameIntervals[i];
                timestamp += interval;
                row.setLength(0);
                row.append(i + 1).append(',').append(timestamp).append(',').append(interval);
                for (int index = i * STRIDE; index < (i + 1) * STRIDE; index++) {
                    row.append(',').append(stageCalls[index]).append(',').append(stageWall[index]).append(',');
                    if (cpuAvailable) {
                        row.append(stageCpu[index]);
                    }
                    row.append(',').append(exclusiveWall[index]).append(',');
                    if (cpuAvailable) {
                        row.append(exclusiveCpu[index]);
                    }
                }
                writer.append(row).append('\n');
            }
        }
    }

    private record Pause(Instant start, Instant end) {}

    private JsonObject gcSummary(Path events) throws IOException {
        List<Pause> pauses = new ArrayList<>();
        try (RecordingFile recording = new RecordingFile(events)) {
            while (recording.hasMoreEvents()) {
                RecordedEvent event = recording.readEvent();
                if (event.getEventType().getName().equals("jdk.GCPhasePause")) {
                    Instant start = event.getStartTime().isBefore(startInstant) ? startInstant : event.getStartTime();
                    Instant end = event.getEndTime().isAfter(endInstant) ? endInstant : event.getEndTime();
                    if (start.isBefore(end)) {
                        pauses.add(new Pause(start, end));
                    }
                }
            }
        }
        pauses.sort(Comparator.comparing(Pause::start));
        long[] merged = new long[pauses.size()];
        int count = 0;
        for (int i = 0; i < pauses.size(); i++) {
            Instant start = pauses.get(i).start();
            Instant end = pauses.get(i).end();
            while (i + 1 < pauses.size() && !pauses.get(i + 1).start().isAfter(end)) {
                Instant nextEnd = pauses.get(++i).end();
                if (end.isBefore(nextEnd)) {
                    end = nextEnd;
                }
            }
            merged[count++] = Duration.between(start, end).toNanos();
        }
        long[] sorted = Arrays.copyOf(merged, count);
        Arrays.sort(sorted);
        JsonObject result = new JsonObject();
        result.addProperty("pauseCount", count);
        result.addProperty("totalPauseMs", Arrays.stream(sorted).sum() / MILLION);
        result.addProperty("maxPauseMs", count == 0 ? 0 : sorted[count - 1] / MILLION);
        result.addProperty("p95PauseMs", percentile(sorted, 0.95) / MILLION);
        return result;
    }

    private static long percentile(long[] sorted, double rank) {
        return sorted.length == 0 ? 0 : sorted[(int) Math.ceil(rank * sorted.length) - 1];
    }

    @Override
    public void close() {
        gc.close();
    }
}
