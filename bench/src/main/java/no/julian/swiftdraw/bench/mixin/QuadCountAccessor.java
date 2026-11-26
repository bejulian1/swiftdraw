package no.julian.swiftdraw.bench.mixin;

import net.minecraft.client.renderer.state.level.QuadParticleRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(QuadParticleRenderState.class)
public interface QuadCountAccessor {
    @Accessor("particleCount")
    int swiftdrawBench$getParticleCount();
}
