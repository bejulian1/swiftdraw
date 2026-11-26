package no.julian.swiftdraw.bench.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.renderer.blockentity.BannerRenderer;
import net.minecraft.world.level.Level;
import no.julian.swiftdraw.bench.BenchClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(BannerRenderer.class)
abstract class BannerRendererMixin {
    @WrapOperation(method = "extractRenderState(Lnet/minecraft/world/level/block/entity/BannerBlockEntity;"
            + "Lnet/minecraft/client/renderer/blockentity/state/BannerRenderState;FLnet/minecraft/world/phys/Vec3;"
            + "Lnet/minecraft/client/renderer/feature/ModelFeatureRenderer$CrumblingOverlay;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;getGameTime()J"))
    private long swiftdrawBench$visualBannerTime(Level level, Operation<Long> original) {
        return BenchClient.fixedVisualTime() ? 263 : original.call(level);
    }
}
