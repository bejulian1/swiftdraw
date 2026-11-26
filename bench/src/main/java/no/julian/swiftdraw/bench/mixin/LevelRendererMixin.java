package no.julian.swiftdraw.bench.mixin;

import net.minecraft.client.renderer.LevelRenderer;
import no.julian.swiftdraw.bench.BenchClient;
import no.julian.swiftdraw.bench.FrameRecorder.Stage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelRenderer.class)
abstract class LevelRendererMixin {
    private static final String SUBMIT = "submitFeatures(Lnet/minecraft/client/renderer/state/level/LevelRenderState;"
            + "Lnet/minecraft/client/renderer/SubmitNodeCollector;Z)V";

    @Inject(method = SUBMIT, at = @At("HEAD"))
    private void swiftdrawBench$beginFeatures(CallbackInfo callback) {
        BenchClient.enterStage(Stage.FEATURES);
    }

    @Inject(method = SUBMIT, at = @At("RETURN"))
    private void swiftdrawBench$endFeatures(CallbackInfo callback) {
        BenchClient.leaveStage(Stage.FEATURES);
    }
}
