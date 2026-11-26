package no.julian.swiftdraw.bench.mixin;

import net.minecraft.client.Minecraft;
import no.julian.swiftdraw.bench.BenchClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
abstract class MinecraftMixin {
    @Inject(method = "renderFrame(Z)V", at = @At("HEAD"))
    private void swiftdrawBench$beginFrame(boolean renderLevel, CallbackInfo callback) {
        BenchClient.beginFrame();
    }

    @Inject(method = "renderFrame(Z)V", at = @At(value = "INVOKE",
            target = "Lcom/mojang/renderpearl/api/device/GpuSurface;present()V", shift = At.Shift.AFTER))
    private void swiftdrawBench$presented(boolean renderLevel, CallbackInfo callback) {
        BenchClient.presented((Minecraft) (Object) this);
    }
}
