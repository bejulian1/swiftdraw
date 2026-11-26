package no.julian.swiftdraw.bench.mixin;

import net.minecraft.client.gui.render.GuiRenderer;
import no.julian.swiftdraw.bench.BenchClient;
import no.julian.swiftdraw.bench.FrameRecorder.Stage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GuiRenderer.class)
abstract class GuiRendererMixin {
    @Inject(method = "render()V", at = @At("HEAD"))
    private void swiftdrawBench$beginGui(CallbackInfo callback) {
        BenchClient.enterStage(Stage.GUI);
    }

    @Inject(method = "render()V", at = @At("RETURN"))
    private void swiftdrawBench$endGui(CallbackInfo callback) {
        BenchClient.leaveStage(Stage.GUI);
    }
}
