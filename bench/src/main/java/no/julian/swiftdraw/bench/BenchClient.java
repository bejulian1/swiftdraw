package no.julian.swiftdraw.bench;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.device.DeviceInfo;
import com.mojang.renderpearl.api.device.GpuSurface;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.InactivityFpsLimit;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ParticleStatus;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

public final class BenchClient implements ClientModInitializer {
    private static final System.Logger LOG = System.getLogger("SwiftDrawBench");
    private static final Gson JSON = new GsonBuilder().setPrettyPrinting().create();
    private static final String PREFIX = "swiftdraw.bench.";
    private static final Set<String> PROFILES = Set.of("baseline", "swiftdraw", "shader-control", "full-stack");
    private static BenchClient active;

    private enum Phase { BOOT, LOADING, SETTLING, PERF, VISUAL, SAVING, DONE }

    private final Random emitters = new Random(BenchScene.SEED);
    private Phase phase = Phase.BOOT;
    private boolean visual;
    private boolean shaders;
    private boolean fixedVisualTime;
    private boolean cameraActive;
    private boolean capturePending;
    private String profile;
    private BenchScene scene;
    private Path output;
    private int settleTicks;
    private int warmupSec;
    private int scoreSec;
    private int width;
    private int height;
    private int ticksInScene;
    private int readyTicks;
    private int readyPresents;
    private int visualPresents;
    private int updates;
    private int frameQuads;
    private int minScoredQuads = Integer.MAX_VALUE;
    private int maxScoredQuads;
    private int staticQuads;
    private long requestedQuads;
    private long requestCountAtStart;
    private long cameraStart;
    private DeviceInfo device;
    private GpuSurface.PresentMode presentMode;
    private CompletableFuture<BenchScene.Fixture> staged;
    private BenchScene.Fixture fixture;
    private FrameRecorder recorder;

    @Override
    public void onInitializeClient() {
        // A dev client lacking benchmark properties remains an ordinary client.
        if (System.getProperty(PREFIX + "mode") == null) {
            return;
        }
        String mode = property("mode", "visual");
        if (!Set.of("visual", "perf").contains(mode)) {
            throw new IllegalArgumentException("Unknown benchmark mode " + mode);
        }
        visual = mode.equals("visual");
        profile = property("profile", "baseline");
        if (!PROFILES.contains(profile)) {
            throw new IllegalArgumentException("Unknown benchmark profile " + profile);
        }
        shaders = profile.equals("shader-control") || profile.equals("full-stack");
        scene = BenchScene.valueOf(property("scene", "signs").toUpperCase(Locale.ROOT));
        output = Path.of(System.getProperty(PREFIX + "out")).toAbsolutePath().normalize();
        settleTicks = integer("settleTicks", 120, 70, 1200);
        warmupSec = integer("warmupSec", 10, 0, 180);
        scoreSec = integer("scoreSec", 20, 1, 180);
        width = integer("width", 1280, 1, 7680);
        height = integer("height", 720, 1, 4320);
        active = this;
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            try {
                tick(client);
            } catch (Exception failure) {
                fail(client, failure);
            }
        });
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> {
            if (recorder != null) {
                recorder.close();
            }
        });
    }

    private void tick(Minecraft client) throws IOException, ReflectiveOperationException {
        switch (phase) {
            case BOOT -> {
                if (client.isGameLoadFinished() && client.gui.screen() instanceof TitleScreen title) {
                    boot(client, title);
                }
            }
            case LOADING -> {
                if (staged == null && client.level != null && client.player != null
                        && client.getSingleplayerServer() != null && client.gui.screen() == null) {
                    cameraActive = true;
                    var server = client.getSingleplayerServer();
                    staged = server.submit(() -> scene.stage(serverPlayer(client)));
                }
                if (staged != null && staged.isDone()) {
                    fixture = staged.join();
                    phase = Phase.SETTLING;
                }
            }
            case SETTLING -> settle(client);
            case PERF -> {
                checkWindow(client);
                if (client.gui.screen() != null || client.level == null || client.isPaused()) {
                    throw new IllegalStateException("Gameplay was interrupted during measurement");
                }
                tickScene(client);
            }
            case VISUAL, SAVING, DONE -> { }
        }
    }

    private void boot(Minecraft client, TitleScreen title) throws IOException {
        Files.createDirectories(output);
        FabricLoader loader = FabricLoader.getInstance();
        requireMod(loader, "fabric-api", true);
        requireMod(loader, "swiftdraw", profile.equals("swiftdraw") || profile.equals("full-stack"));
        requireMod(loader, "sodium", shaders);
        requireMod(loader, "lightshade", shaders);

        device = RenderSystem.getDevice().getDeviceInfo();
        LOG.log(System.Logger.Level.INFO, "Benchmark device: " + device.name() + " / " + device.backendName()
                + " / " + device.driverInfo() + " / " + device.vendorName());
        String expected = property("expectedDevice", "RTX 2080");
        if (!device.backendName().toLowerCase(Locale.ROOT).contains("vulkan")
                || !device.name().toLowerCase(Locale.ROOT).contains(expected.toLowerCase(Locale.ROOT))) {
            throw new IllegalStateException("Unexpected graphics device: " + device);
        }

        client.options.enableVsync().set(false);
        client.options.framerateLimit().set(260);
        client.options.inactivityFpsLimit().set(InactivityFpsLimit.MINIMIZED);
        client.options.pauseOnLostFocus = false;
        client.options.renderDistance().set(8);
        client.options.simulationDistance().set(6);
        client.options.guiScale().set(2);
        client.options.fov().set(70);
        client.options.bobView().set(false);
        if (visual) {
            // HUD brightness converges once per tick, including during visual capture.
            client.options.vignette().set(false);
        }
        client.options.cloudStatus().set(CloudStatus.OFF);
        client.options.particles().set(ParticleStatus.ALL);

        phase = Phase.LOADING;
        LevelSettings settings = new LevelSettings("SwiftDraw Fixture", GameType.CREATIVE,
                new LevelSettings.DifficultySettings(Difficulty.NORMAL, true, false),
                true, WorldDataConfiguration.DEFAULT);
        client.createWorldOpenFlows().createFreshLevel("swiftdraw-fixture", settings,
                new WorldOptions(BenchScene.SEED, false, false), registries -> registries
                        .lookupOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.FLAT)
                        .value().createWorldDimensions(), title);
    }

    private void settle(Minecraft client) throws ReflectiveOperationException {
        if (client.level == null || client.gui.screen() != null) {
            return;
        }
        tickScene(client);
        boolean ready = readyPresents > 0 && fixture.received(client.level)
                && client.levelRenderer.isSectionCompiledAndVisible(BenchScene.meshProbe(), 0);
        readyTicks = ready ? readyTicks + 1 : 0;
        if (readyTicks < settleTicks || readyPresents < 45 || !client.isWindowActive()) {
            return;
        }
        if (scene == BenchScene.CROWD && frameQuads < 400) {
            throw new IllegalStateException("Crowd particle extraction stayed below 400 quads: " + frameQuads);
        }
        if (!lightshadeReady()) {
            return;
        }
        checkWindow(client);
        presentMode = surfaceMode(client);
        if (presentMode == GpuSurface.PresentMode.FIFO || presentMode == GpuSurface.PresentMode.FIFO_RELAXED) {
            throw new IllegalStateException("VSync is disabled but the Vulkan surface uses " + presentMode);
        }
        if (visual) {
            fixedVisualTime = true;
            staticQuads = frameQuads;
            fixture.fixVisualAnimation(client.level);
            // Client-side book and entity ticks use this clock. The camera is controlled separately.
            client.level.tickRateManager().setFrozen(true);
            phase = Phase.VISUAL;
        } else {
            recorder = new FrameRecorder(warmupSec, scoreSec);
            cameraStart = System.nanoTime();
            phase = Phase.PERF;
        }
    }

    private void tickScene(Minecraft client) {
        ticksInScene++;
        if (scene == BenchScene.CROWD && (!visual || ticksInScene <= 40)) {
            BenchScene.emitQuads(client, emitters, visual);
            requestedQuads += BenchScene.QUADS_PER_TICK;
        }
        if (scene == BenchScene.MAPS && !visual && ticksInScene % 20 == 0) {
            sendMapUpdate(client);
        }
    }

    private void sendMapUpdate(Minecraft client) {
        int current = ++updates;
        client.getSingleplayerServer().execute(() -> BenchScene.moveMarkers(serverPlayer(client), fixture, current));
    }

    private static ServerPlayer serverPlayer(Minecraft client) {
        var players = client.getSingleplayerServer().getPlayerList().getPlayers();
        if (players.size() != 1) {
            throw new IllegalStateException("Expected one integrated-server player");
        }
        return players.getFirst();
    }

    private boolean lightshadeReady() throws ReflectiveOperationException {
        if (!shaders) {
            return true;
        }
        Class<?> renderer = Class.forName("no.julian.lightshade.render.LightshadeRenderer");
        Map<?, ?> status = (Map<?, ?>) renderer.getMethod("status").invoke(null);
        Object failure = status.get("failure");
        if (failure instanceof String message && !message.isBlank()) {
            throw new IllegalStateException("Lightshade failed: " + message);
        }
        if (Boolean.TRUE.equals(status.get("enabled")) && !"daylight".equals(status.get("pack"))) {
            throw new IllegalStateException("Expected Lightshade Daylight: " + status);
        }
        return Boolean.TRUE.equals(status.get("enabled"));
    }

    private static void requireMod(FabricLoader loader, String id, boolean expected) {
        if (loader.isModLoaded(id) != expected) {
            throw new IllegalStateException("Unexpected mod state for " + id + ", expected loaded=" + expected);
        }
    }

    private void checkWindow(Minecraft client) {
        var window = client.getWindow();
        if (!client.isWindowActive() || window.getWidth() != width || window.getHeight() != height) {
            throw new IllegalStateException("Benchmark window lost focus or changed size; expected "
                    + width + "x" + height + ", found " + window.getWidth() + "x" + window.getHeight());
        }
        var state = client.gameRenderer.gameRenderState();
        if (client.options.enableVsync().get() || state.framerateLimit < 260) {
            throw new IllegalStateException("Benchmark must use VSync off and the unlimited framerate setting");
        }
    }

    private static GpuSurface.PresentMode surfaceMode(Minecraft client) {
        return client.windowSurface().currentConfiguration().orElseThrow().presentMode();
    }

    public static BenchScene.Pose cameraPose() {
        BenchClient run = active;
        if (run == null || !run.cameraActive) {
            return null;
        }
        double seconds = run.cameraStart == 0 ? 0 : (System.nanoTime() - run.cameraStart) / 1_000_000_000.0;
        return run.scene.camera(seconds);
    }

    public static boolean fixedVisualTime() {
        return active != null && active.fixedVisualTime;
    }

    public static void beginFrame() {
        BenchClient run = active;
        if (run != null && run.recorder != null) {
            run.recorder.beginFrame();
        }
    }

    public static void enterStage(FrameRecorder.Stage stage) {
        BenchClient run = active;
        if (run != null && run.recorder != null) {
            run.recorder.enter(stage);
        }
    }

    public static void leaveStage(FrameRecorder.Stage stage) {
        BenchClient run = active;
        if (run != null && run.recorder != null) {
            run.recorder.leave(stage);
        }
    }

    public static boolean observingQuads() {
        return active != null && active.scene == BenchScene.CROWD;
    }

    public static void extractedQuads(int count) {
        active.frameQuads = count;
    }

    public static void presented(Minecraft client) {
        long now = System.nanoTime();
        BenchClient run = active;
        if (run != null) {
            try {
                run.present(client, now);
            } catch (Exception failure) {
                run.fail(client, failure);
            }
        }
    }

    private void present(Minecraft client, long now) throws IOException, ReflectiveOperationException {
        if (client.windowSurface().isSuboptimal()) {
            if (phase == Phase.PERF || phase == Phase.VISUAL) {
                throw new IllegalStateException("Vulkan swapchain became suboptimal during the run");
            }
            return;
        }
        switch (phase) {
            case SETTLING -> {
                if (client.gui.screen() == null && client.gameRenderer.gameRenderState().shouldRenderLevel) {
                    readyPresents++;
                }
            }
            case PERF -> {
                checkWindow(client);
                boolean scored = recorder.isMeasuring();
                if (scored && scene == BenchScene.CROWD) {
                    minScoredQuads = Math.min(minScoredQuads, frameQuads);
                    maxScoredQuads = Math.max(maxScoredQuads, frameQuads);
                }
                if (recorder.present(now)) {
                    if (!lightshadeReady()) {
                        throw new IllegalStateException("Lightshade stopped during the run");
                    }
                    phase = Phase.SAVING;
                    save(client, recorder.write(output));
                } else if (!scored && recorder.isMeasuring()) {
                    requestCountAtStart = requestedQuads;
                }
            }
            case VISUAL -> {
                checkWindow(client);
                visualPresents++;
                if (!capturePending && visualPresents >= 12) {
                    if (updates == 0) {
                        screenshot(client, "scene.png");
                    } else if (BenchScene.markersReceived(client.level, fixture, updates)) {
                        screenshot(client, "decorations.png");
                    }
                }
            }
            default -> { }
        }
    }

    private void screenshot(Minecraft client, String name) {
        capturePending = true;
        Screenshot.takeScreenshot(client.gameRenderer.mainRenderTarget(), image -> {
            try (image) {
                image.writeToFile(output.resolve(name));
            } catch (IOException failure) {
                client.execute(() -> fail(client, failure));
                return;
            }
            client.execute(() -> {
                try {
                    if (scene == BenchScene.MAPS && updates == 0) {
                        sendMapUpdate(client);
                        visualPresents = 0;
                        capturePending = false;
                    } else {
                        save(client, null);
                    }
                } catch (IOException failure) {
                    fail(client, failure);
                }
            });
        });
    }

    private void save(Minecraft client, JsonObject measurements) throws IOException {
        JsonObject result = new JsonObject();
        result.addProperty("schemaVersion", 1);
        result.addProperty("mode", visual ? "visual" : "perf");
        result.addProperty("profile", profile);
        result.addProperty("scene", scene.name().toLowerCase(Locale.ROOT));
        result.addProperty("seed", BenchScene.SEED);
        result.addProperty("width", width);
        result.addProperty("height", height);
        result.addProperty("settleTicks", settleTicks);
        result.addProperty("readyPresents", readyPresents);
        if (surfaceMode(client) != presentMode) {
            throw new IllegalStateException("Vulkan present mode changed during the run");
        }
        result.addProperty("vsync", client.options.enableVsync().get());
        result.addProperty("presentMode", presentMode.name());
        result.addProperty("gameFramerateLimit", client.gameRenderer.gameRenderState().framerateLimit);
        result.addProperty("renderDistance", client.options.getEffectiveRenderDistance());
        result.addProperty("simulationDistance", client.options.simulationDistance().get());
        result.addProperty("guiScale", client.options.guiScale().get());
        result.addProperty("fov", client.options.fov().get());
        result.addProperty("cameraPeriodSec", 20);
        result.addProperty("mapDecorationUpdates", updates);
        JsonObject gpu = new JsonObject();
        gpu.addProperty("name", device.name());
        gpu.addProperty("vendor", device.vendorName());
        gpu.addProperty("driver", device.driverInfo());
        gpu.addProperty("backend", device.backendName());
        result.add("device", gpu);
        result.add("fixture", JSON.toJsonTree(fixture.counts()));
        if (shaders) {
            result.addProperty("shaderPack", "daylight");
        }
        if (scene == BenchScene.CROWD) {
            JsonObject particles = new JsonObject();
            particles.addProperty("requestedQuads", visual ? requestedQuads : requestedQuads - requestCountAtStart);
            if (visual) {
                particles.addProperty("extractedQuads", staticQuads);
            } else {
                particles.addProperty("minExtractedQuads", minScoredQuads);
                particles.addProperty("maxExtractedQuads", maxScoredQuads);
            }
            result.add("particleLoad", particles);
        }
        if (measurements != null) {
            result.addProperty("warmupSec", warmupSec);
            result.addProperty("scoreSec", scoreSec);
            result.add("measurements", measurements);
        }
        Files.writeString(output.resolve("result.json"), JSON.toJson(result) + "\n");
        phase = Phase.DONE;
        LOG.log(System.Logger.Level.INFO, "Benchmark completed: " + output);
        client.stop();
    }

    private void fail(Minecraft client, Throwable failure) {
        if (phase == Phase.DONE) {
            return;
        }
        phase = Phase.DONE;
        LOG.log(System.Logger.Level.ERROR, "Benchmark failed", failure);
        try {
            Files.createDirectories(output);
            Files.writeString(output.resolve("error.txt"), failure.toString() + "\n");
        } catch (IOException io) {
            LOG.log(System.Logger.Level.ERROR, "Unable to write the benchmark error", io);
        }
        client.stop();
    }

    private static String property(String key, String defaultValue) {
        return System.getProperty(PREFIX + key, defaultValue);
    }

    private static int integer(String key, int defaultValue, int min, int max) {
        int value = Integer.parseInt(property(key, Integer.toString(defaultValue)));
        if (value < min || value > max) {
            throw new IllegalArgumentException(key + " must be between " + min + " and " + max);
        }
        return value;
    }
}
