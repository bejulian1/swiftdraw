package no.julian.swiftdraw.diag;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import java.util.Locale;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.network.chat.Component;
import no.julian.swiftdraw.config.SwiftDrawConfig;

public final class SwiftDrawCommand {
    private SwiftDrawCommand() {
    }

    public static void register() {
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, context) -> dispatcher.register(
            literal("swiftdraw")
                .executes(command -> status(command.getSource()))
                .then(literal("status").executes(command -> status(command.getSource())))
                .then(literal("modules").executes(command -> modules(command.getSource())))
                .then(literal("stats").executes(command -> stats(command.getSource())))
                .then(literal("reset").executes(command -> reset(command.getSource())))
                .then(literal("hud")
                    .then(literal("on").executes(command -> toggleHud(command.getSource(), true)))
                    .then(literal("off").executes(command -> toggleHud(command.getSource(), false))))
        ));
    }

    private static LiteralArgumentBuilder<FabricClientCommandSource> literal(String name) {
        return LiteralArgumentBuilder.literal(name);
    }

    private static int status(FabricClientCommandSource source) {
        FabricLoader loader = FabricLoader.getInstance();
        SwiftDrawConfig config = SwiftDrawConfig.get();
        long enabled = SwiftDrawConfig.MODULE_IDS.stream().filter(config::isModuleEnabled).count();
        source.sendFeedback(Component.translatable("swiftdraw.command.status",
            modVersion(loader, "swiftdraw"), enabled, SwiftDrawConfig.MODULE_IDS.size()));
        source.sendFeedback(Component.translatable("swiftdraw.command.status.mods",
            modVersion(loader, "sodium"), modVersion(loader, "lightshade")));
        return 1;
    }

    private static Component modVersion(FabricLoader loader, String id) {
        return loader.getModContainer(id)
            .map(mod -> Component.literal(mod.getMetadata().getVersion().getFriendlyString()))
            .orElseGet(() -> Component.translatable("swiftdraw.command.mod.absent"));
    }

    private static int modules(FabricClientCommandSource source) {
        SwiftDrawConfig config = SwiftDrawConfig.get();
        var reasons = config.disabledReasons();
        for (String module : SwiftDrawConfig.MODULE_IDS) {
            if (config.isModuleEnabled(module)) {
                source.sendFeedback(Component.translatable("swiftdraw.command.module.on", module));
            } else {
                String reason = reasons.get(module);
                if (reason == null) {
                    source.sendFeedback(Component.translatable("swiftdraw.command.module.off", module));
                } else {
                    source.sendFeedback(Component.translatable("swiftdraw.command.module.off_reason", module, reason));
                }
            }
        }
        return 1;
    }

    private static int stats(FabricClientCommandSource source) {
        SwiftDrawStats.Snapshot stats = SwiftDrawStats.snapshot();
        source.sendFeedback(Component.translatable("swiftdraw.command.stats.frames",
            stats.frameSamples(), formatMs(stats.avgFrameMs()), formatMs(stats.p95FrameMs())));
        source.sendFeedback(Component.translatable("swiftdraw.command.stats.layout",
            stats.textLayoutHits(), stats.textLayoutMisses(), stats.textLayoutBypasses()));
        source.sendFeedback(Component.translatable("swiftdraw.command.stats.width",
            stats.textWidthHits(), stats.textWidthMisses(), stats.blankSignLinesSkipped()));
        source.sendFeedback(Component.translatable("swiftdraw.command.stats.maps",
            stats.mapUploadsSkipped(), stats.mapUploadsExecuted(), stats.mapDecorationHits(), stats.mapDecorationMisses()));
        source.sendFeedback(Component.translatable("swiftdraw.command.stats.map_item_models",
            stats.mapItemModelsSkipped(), stats.mapItemModelsResolved()));
        source.sendFeedback(Component.translatable("swiftdraw.command.stats.features",
            stats.featureMaterialHits(), stats.featureMaterialMisses(), stats.particleLayerFastHits(), stats.particleLayerSlowLookups()));
        source.sendFeedback(Component.translatable("swiftdraw.command.stats.gui",
            stats.guiLayerShortcuts(), stats.guiLayerScansSkipped(), stats.guiGlyphPosesReused()));
        source.sendFeedback(Component.translatable("swiftdraw.command.stats.gui_text",
            stats.guiTextCacheHits(), stats.guiTextCacheMisses(), stats.guiTextCacheBypasses()));
        return 1;
    }

    private static int reset(FabricClientCommandSource source) {
        SwiftDrawStats.reset();
        source.sendFeedback(Component.translatable("swiftdraw.command.reset"));
        return 1;
    }

    private static int toggleHud(FabricClientCommandSource source, boolean enabled) {
        SwiftDrawConfig.get().setHudEnabled(enabled);
        source.sendFeedback(Component.translatable(enabled ? "swiftdraw.command.hud.on" : "swiftdraw.command.hud.off"));
        return 1;
    }

    static String formatMs(double ms) {
        return String.format(Locale.ROOT, "%.2f", ms);
    }
}
