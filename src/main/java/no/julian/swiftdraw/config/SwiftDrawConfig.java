package no.julian.swiftdraw.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.Strictness;
import java.io.IOException;
import java.io.Reader;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.fabricmc.loader.api.FabricLoader;

public final class SwiftDrawConfig {
    public static final List<String> MODULE_IDS = List.of(
        "gui.layerBoundsAccel", "gui.textPoseReuse", "gui.textCache", "text.cacheLayout", "text.cacheWidth",
        "signs.skipBlankLines", "maps.coalesceUploads", "maps.cacheDecorations", "maps.deferItemModel",
        "features.fastMaterialLookup", "particles.fastLayerLookup", "diagnostics.command", "diagnostics.hud"
    );

    private static final System.Logger LOGGER = System.getLogger("SwiftDraw");
    private static final Gson GSON = new GsonBuilder().setStrictness(Strictness.STRICT).setPrettyPrinting().create();
    private static final JsonObject DEFAULT_JSON = GSON.toJsonTree(new SwiftDrawConfig()).getAsJsonObject();
    private static volatile SwiftDrawConfig active;

    public boolean guiLayerBoundsAccel = true;
    public boolean guiTextPoseReuse = true;
    public boolean guiTextCache = true;
    public boolean textCacheLayout = true;
    public boolean textCacheWidth = true;
    public boolean signsSkipBlankLines = true;
    public boolean mapsCoalesceUploads = true;
    public boolean mapsCacheDecorations = true;
    public boolean mapsDeferItemModel = true;
    public boolean featuresFastMaterialLookup = false;
    public boolean particlesFastLayerLookup = true;
    public boolean diagnosticsCommand = true;
    public volatile boolean diagnosticsHud = false;
    public int maxTextLayoutEntries = 4096;
    public int maxTextLayoutGlyphBudget = 262144;
    public int maxTextWidthEntries = 4096;
    public int maxMapDecorationEntries = 1024;

    private final transient Map<String, String> reasons = new LinkedHashMap<>();

    public static SwiftDrawConfig get() {
        SwiftDrawConfig current = active;
        return current != null ? current : initialize();
    }

    private static synchronized SwiftDrawConfig initialize() {
        if (active == null) {
            FabricLoader loader = FabricLoader.getInstance();
            try {
                loader.getGameDir();
            } catch (IllegalStateException outsideFabric) {
                active = new SwiftDrawConfig();
                return active;
            }

            try {
                active = loadFrom(loader.getConfigDir().resolve("swiftdraw.json"));
            } catch (RuntimeException failure) {
                LOGGER.log(System.Logger.Level.WARNING, "SwiftDraw could not open the Fabric config directory. Using defaults.");
                active = new SwiftDrawConfig();
            }
        }
        return active;
    }

    public static synchronized void setActive(SwiftDrawConfig config) {
        active = config;
    }

    public static SwiftDrawConfig loadFrom(Path path) {
        try {
            try {
                return read(path);
            } catch (NoSuchFileException missing) {
                Path parent = path.getParent();
                if (parent != null) {
                    Files.createDirectories(parent);
                }
                try {
                    Files.writeString(path, GSON.toJson(DEFAULT_JSON) + "\n", StandardOpenOption.CREATE_NEW);
                } catch (FileAlreadyExistsException createdMeanwhile) {
                    return read(path);
                }
                return new SwiftDrawConfig();
            }
        } catch (IOException | RuntimeException failure) {
            LOGGER.log(System.Logger.Level.WARNING, "SwiftDraw could not read or create config at {0}. Using defaults.", path);
            return new SwiftDrawConfig();
        }
    }

    private static SwiftDrawConfig read(Path path) throws IOException {
        try (Reader reader = Files.newBufferedReader(path)) {
            JsonObject values = GSON.fromJson(reader, JsonObject.class);
            if (values == null) {
                throw new IllegalArgumentException("Expected a JSON object");
            }
            for (Map.Entry<String, JsonElement> entry : DEFAULT_JSON.entrySet()) {
                JsonElement value = values.get(entry.getKey());
                if (value == null) {
                    continue;
                }
                if (!value.isJsonPrimitive()) {
                    throw new IllegalArgumentException(entry.getKey());
                }
                var primitive = value.getAsJsonPrimitive();
                if (entry.getValue().getAsJsonPrimitive().isBoolean()) {
                    if (!primitive.isBoolean()) {
                        throw new IllegalArgumentException(entry.getKey());
                    }
                } else if (!primitive.isNumber() || primitive.getAsBigDecimal().intValueExact() < 0) {
                    throw new IllegalArgumentException(entry.getKey());
                }
            }
            return GSON.fromJson(values, SwiftDrawConfig.class);
        }
    }

    public boolean isModuleEnabled(String moduleId) {
        return switch (moduleId) {
            case "gui.layerBoundsAccel" -> guiLayerBoundsAccel;
            case "gui.textPoseReuse" -> guiTextPoseReuse;
            case "gui.textCache" -> guiTextCache;
            case "text.cacheLayout" -> textCacheLayout;
            case "text.cacheWidth" -> textCacheWidth;
            case "signs.skipBlankLines" -> signsSkipBlankLines;
            case "maps.coalesceUploads" -> mapsCoalesceUploads;
            case "maps.cacheDecorations" -> mapsCacheDecorations;
            case "maps.deferItemModel" -> mapsDeferItemModel;
            case "features.fastMaterialLookup" -> featuresFastMaterialLookup;
            case "particles.fastLayerLookup" -> particlesFastLayerLookup;
            case "diagnostics.command" -> diagnosticsCommand;
            case "diagnostics.hud" -> isHudEnabled();
            default -> false;
        };
    }

    public synchronized Map<String, String> disabledReasons() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(reasons));
    }

    public synchronized void recordDisabledReason(String moduleId, String reason) {
        reasons.put(moduleId, reason);
    }

    public boolean isHudEnabled() {
        return diagnosticsHud;
    }

    public synchronized void setHudEnabled(boolean enabled) {
        if (diagnosticsHud == enabled) {
            return;
        }
        diagnosticsHud = enabled;
        if (enabled) {
            reasons.remove("diagnostics.hud");
        } else {
            reasons.put("diagnostics.hud", "Disabled at runtime");
        }
    }
}
