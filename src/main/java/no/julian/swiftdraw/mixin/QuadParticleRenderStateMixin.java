package no.julian.swiftdraw.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.renderer.state.level.QuadParticleRenderState;
import no.julian.swiftdraw.config.SwiftDrawConfig;
import no.julian.swiftdraw.diag.SwiftDrawStats;
import no.julian.swiftdraw.feature.ParticleLayerCache;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;
import java.util.function.Function;

@Mixin(QuadParticleRenderState.class)
abstract class QuadParticleRenderStateMixin {
    // Storage is private in the target. Use the types of the erased Map call.
    @Unique
    private ParticleLayerCache<Object, Object> swiftdraw$layerCache;

    @WrapOperation(method = "add(Lnet/minecraft/client/particle/SingleQuadParticle$Layer;FFFFFFFFFFFFII)V",
            at = @At(value = "INVOKE", target = "Ljava/util/Map;computeIfAbsent"
                    + "(Ljava/lang/Object;Ljava/util/function/Function;)Ljava/lang/Object;"))
    private Object swiftdraw$findLayer(Map<?, ?> particles, Object layer, Function<?, ?> factory,
                                      Operation<Object> original) {
        if (!SwiftDrawConfig.get().particlesFastLayerLookup) {
            if (swiftdraw$layerCache != null) {
                swiftdraw$layerCache.clear();
            }
            return original.call(particles, layer, factory);
        }
        if (swiftdraw$layerCache == null) {
            swiftdraw$layerCache = new ParticleLayerCache<>();
        }
        Object storage = swiftdraw$layerCache.get(layer, particles);
        if (storage != null) {
            SwiftDrawStats.recordParticleLayerFastHit();
            return storage;
        }
        SwiftDrawStats.recordParticleLayerSlowLookup();
        storage = original.call(particles, layer, factory);
        swiftdraw$layerCache.remember(layer, storage, particles);
        return storage;
    }

    @Inject(method = "clear()V", at = @At("HEAD"))
    private void swiftdraw$clearLayer(CallbackInfo callback) {
        // layers() returns particles.keySet() and clear() only clears its values' contents.
        // A view retained by another caller still addresses the same map after clear().
        if (swiftdraw$layerCache != null) {
            swiftdraw$layerCache.clear();
        }
    }
}
