package no.julian.swiftdraw.bench.mixin;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.GameRenderer;
import no.julian.swiftdraw.bench.BenchClient;
import no.julian.swiftdraw.bench.FrameRecorder.Stage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
abstract class GameRendererMixin {
    @ModifyVariable(method = "extract(Lnet/minecraft/client/DeltaTracker;Z)V", at = @At("HEAD"), argsOnly = true)
    private DeltaTracker swiftdrawBench$visualDelta(DeltaTracker delta) {
        return BenchClient.fixedVisualTime() ? DeltaTracker.ZERO : delta;
    }

    @Inject(method = "renderItemInHand(Lnet/minecraft/client/renderer/state/level/CameraRenderState;"
            + "Lnet/minecraft/client/renderer/state/level/PlayerRenderState;"
            + "Lcom/mojang/renderpearl/api/textures/GpuTextureView;)V", at = @At("HEAD"), cancellable = true)
    private void swiftdrawBench$hideVisualHand(CallbackInfo callback) {
        if (BenchClient.fixedVisualTime()) {
            callback.cancel();
        }
    }

    @Inject(method = "extract(Lnet/minecraft/client/DeltaTracker;Z)V", at = @At("HEAD"))
    private void swiftdrawBench$beginExtract(CallbackInfo callback) {
        BenchClient.enterStage(Stage.GAME_EXTRACT);
    }

    @Inject(method = "extract(Lnet/minecraft/client/DeltaTracker;Z)V", at = @At("RETURN"))
    private void swiftdrawBench$endExtract(CallbackInfo callback) {
        BenchClient.leaveStage(Stage.GAME_EXTRACT);
    }

    @Inject(method = "render()V", at = @At("HEAD"))
    private void swiftdrawBench$beginRender(CallbackInfo callback) {
        BenchClient.enterStage(Stage.GAME_RENDER);
    }

    @Inject(method = "render()V", at = @At("RETURN"))
    private void swiftdrawBench$endRender(CallbackInfo callback) {
        BenchClient.leaveStage(Stage.GAME_RENDER);
    }
}
