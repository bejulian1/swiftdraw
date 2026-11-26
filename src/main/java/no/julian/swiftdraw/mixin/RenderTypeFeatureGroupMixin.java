package no.julian.swiftdraw.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import no.julian.swiftdraw.config.SwiftDrawConfig;
import no.julian.swiftdraw.diag.SwiftDrawStats;
import no.julian.swiftdraw.feature.FeatureMaterialIndex;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;

@Mixin(targets = "net.minecraft.client.renderer.feature.RenderTypeFeatureRenderer$Group")
abstract class RenderTypeFeatureGroupMixin {
    // Vanilla creates each Group with an empty list and drops all groups in finishExecute.
    // 26.3 bytecode: prepare (65–72) copies ScissorState, whose equality is by identity.
    // Group.getOrAddDraw (39–52) reuses the first draw on a hit. On a miss (64–102)
    // it selects vertex sorting from RenderType.sortOnUpload and the current transparency
    // and projection settings. PreparedRenderType does not capture that sorting state.
    // Preserve stock equality and draw boundaries, including Lightshade's solid replay.
    @Unique
    private FeatureMaterialIndex swiftdraw$materialIndex;

    @WrapOperation(method = "getOrAddDraw(Lnet/minecraft/client/renderer/rendertype/RenderType;)"
            + "Lnet/minecraft/client/renderer/StagedVertexBuffer$Draw;",
            at = @At(value = "INVOKE", target = "Ljava/util/List;indexOf(Ljava/lang/Object;)I"))
    private int swiftdraw$findMaterial(List<?> materials, Object material, Operation<Integer> original) {
        if (!SwiftDrawConfig.get().featuresFastMaterialLookup) {
            return original.call(materials, material);
        }

        int index;
        if (swiftdraw$materialIndex == null && materials.size() < FeatureMaterialIndex.MIN_SIZE) {
            index = original.call(materials, material);
        } else {
            if (swiftdraw$materialIndex == null) {
                swiftdraw$materialIndex = new FeatureMaterialIndex();
            }
            index = swiftdraw$materialIndex.indexOf(materials, material);
        }
        if (index >= 0) {
            SwiftDrawStats.recordFeatureMaterialHit();
        } else {
            SwiftDrawStats.recordFeatureMaterialMiss();
        }
        return index;
    }
}
