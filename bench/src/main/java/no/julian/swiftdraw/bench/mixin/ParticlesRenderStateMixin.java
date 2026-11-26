package no.julian.swiftdraw.bench.mixin;

import net.minecraft.client.renderer.state.level.ParticlesRenderState;
import no.julian.swiftdraw.bench.BenchClient;
import no.julian.swiftdraw.bench.FrameRecorder.Stage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ParticlesRenderState.class)
abstract class ParticlesRenderStateMixin {
    private static final String SUBMIT = "submit(Lnet/minecraft/client/renderer/SubmitNodeCollector;"
            + "Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V";

    @Inject(method = SUBMIT, at = @At("HEAD"))
    private void swiftdrawBench$beginParticles(CallbackInfo callback) {
        BenchClient.enterStage(Stage.PARTICLE_SUBMIT);
    }

    @Inject(method = SUBMIT, at = @At("RETURN"))
    private void swiftdrawBench$endParticles(CallbackInfo callback) {
        BenchClient.leaveStage(Stage.PARTICLE_SUBMIT);
    }
}
