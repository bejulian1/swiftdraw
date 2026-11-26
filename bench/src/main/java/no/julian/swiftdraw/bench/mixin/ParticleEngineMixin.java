package no.julian.swiftdraw.bench.mixin;

import net.minecraft.client.Camera;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.state.level.ParticlesRenderState;
import net.minecraft.client.renderer.state.level.QuadParticleRenderState;
import no.julian.swiftdraw.bench.BenchClient;
import no.julian.swiftdraw.bench.FrameRecorder.Stage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ParticleEngine.class)
abstract class ParticleEngineMixin {
    private static final String EXTRACT = "extract(Lnet/minecraft/client/renderer/state/level/ParticlesRenderState;"
            + "Lnet/minecraft/client/renderer/culling/Frustum;Lnet/minecraft/client/Camera;F)V";

    @Inject(method = EXTRACT, at = @At("HEAD"))
    private void swiftdrawBench$beginParticles(CallbackInfo callback) {
        BenchClient.enterStage(Stage.PARTICLE_EXTRACT);
    }

    @Inject(method = EXTRACT, at = @At("RETURN"))
    private void swiftdrawBench$endParticles(ParticlesRenderState state, Frustum frustum, Camera camera,
                                             float partialTick, CallbackInfo callback) {
        BenchClient.leaveStage(Stage.PARTICLE_EXTRACT);
        if (BenchClient.observingQuads()) {
            int count = 0;
            for (int i = 0; i < state.particles.size(); i++) {
                if (state.particles.get(i) instanceof QuadParticleRenderState quads) {
                    count += ((QuadCountAccessor) (Object) quads).swiftdrawBench$getParticleCount();
                }
            }
            BenchClient.extractedQuads(count);
        }
    }
}
