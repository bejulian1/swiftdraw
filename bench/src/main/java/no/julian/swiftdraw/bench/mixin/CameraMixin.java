package no.julian.swiftdraw.bench.mixin;

import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import no.julian.swiftdraw.bench.BenchClient;
import no.julian.swiftdraw.bench.BenchScene;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Camera.class)
abstract class CameraMixin {
    @Shadow
    protected abstract void setPosition(double x, double y, double z);

    @Shadow
    protected abstract void setRotation(float yaw, float pitch);

    @Inject(method = "update(Lnet/minecraft/client/DeltaTracker;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;alignWithEntity(F)V",
                    shift = At.Shift.AFTER))
    private void swiftdrawBench$positionCamera(DeltaTracker delta, CallbackInfo callback) {
        BenchScene.Pose pose = BenchClient.cameraPose();
        if (pose != null) {
            setPosition(pose.x(), pose.y(), pose.z());
            setRotation(pose.yaw(), pose.pitch());
        }
    }
}
