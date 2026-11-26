package no.julian.swiftdraw.bench.mixin;

import no.julian.swiftdraw.bench.BenchClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Pseudo
@Mixin(targets = "no.julian.lightshade.render.LightshadeRenderer", remap = false)
abstract class LightshadeRendererMixin {
    // The first put in Lightshade 0.0.1's uploadFrame writes LsTime.
    // Its first float is elapsed real time, which drives the pack's clouds and sky.
    @ModifyArg(method = "uploadFrame()V", index = 1,
            at = @At(value = "INVOKE", ordinal = 0,
                    target = "Lno/julian/lightshade/render/LightshadeRenderer;"
                            + "put(Ljava/nio/ByteBuffer;FFFF)V"))
    private static float swiftdrawBench$fixedShaderTime(float seconds) {
        return BenchClient.fixedVisualTime() ? 5.0F : seconds;
    }
}
