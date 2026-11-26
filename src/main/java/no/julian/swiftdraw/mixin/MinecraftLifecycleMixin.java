package no.julian.swiftdraw.mixin;

import java.util.concurrent.CompletableFuture;
import net.minecraft.client.GameLoadCookie;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import no.julian.swiftdraw.diag.SwiftDrawStats;
import no.julian.swiftdraw.lifecycle.RenderGeneration;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Minecraft.class)
public abstract class MinecraftLifecycleMixin {
    @Shadow public ClientLevel level;
    @Unique private boolean swiftdraw$presented;

    @Inject(
        method = "reloadResourcePacks(ZLnet/minecraft/client/GameLoadCookie;)Ljava/util/concurrent/CompletableFuture;",
        at = @At("HEAD"), allow = 1
    )
    private void swiftdraw$beforeReload(boolean recovery, GameLoadCookie cookie,
            CallbackInfoReturnable<CompletableFuture<Void>> callback) {
        RenderGeneration.advanceResourceGeneration();
    }

    // Attach to vanilla's future before any cancellable RETURN hook replaces it.
    @Inject(
        method = "reloadResourcePacks(ZLnet/minecraft/client/GameLoadCookie;)Ljava/util/concurrent/CompletableFuture;",
        at = @At("RETURN"), order = 900, require = 3, expect = 3, allow = 3
    )
    private void swiftdraw$afterReload(boolean recovery, GameLoadCookie cookie,
            CallbackInfoReturnable<CompletableFuture<Void>> callback) {
        Minecraft minecraft = (Minecraft) (Object) this;
        callback.getReturnValue().whenComplete((unused, failure) -> {
            if (minecraft.isSameThread()) {
                RenderGeneration.advanceResourceGeneration();
            } else {
                minecraft.execute(RenderGeneration::advanceResourceGeneration);
            }
        });
    }

    @Inject(method = "setLevel(Lnet/minecraft/client/multiplayer/ClientLevel;)V", at = @At("HEAD"), allow = 1)
    private void swiftdraw$beforeSetLevel(ClientLevel nextLevel, CallbackInfo callback) {
        if (this.level != nextLevel) {
            RenderGeneration.advanceLevelGeneration();
        }
    }

    @Inject(
        method = {
            "clearClientLevel(Lnet/minecraft/client/gui/screens/Screen;)V",
            "disconnect(Lnet/minecraft/client/gui/screens/Screen;ZZ)V"
        },
        at = @At(value = "FIELD", target = "Lnet/minecraft/client/Minecraft;level:Lnet/minecraft/client/multiplayer/ClientLevel;",
            opcode = Opcodes.PUTFIELD), require = 2, expect = 2, allow = 2
    )
    private void swiftdraw$beforeLevelDetach(CallbackInfo callback) {
        RenderGeneration.onLevelDetach(this.level != null);
    }

    @Inject(
        method = "renderFrame(Z)V",
        at = @At(value = "INVOKE", target = "Lcom/mojang/renderpearl/api/device/GpuSurface;present()V", shift = At.Shift.AFTER),
        allow = 1
    )
    private void swiftdraw$afterPresent(boolean renderLevel, CallbackInfo callback) {
        swiftdraw$presented = true;
        SwiftDrawStats.recordPresentation(System.nanoTime());
    }

    @Inject(method = "renderFrame(Z)V", at = @At("RETURN"), require = 2, expect = 2, allow = 2)
    private void swiftdraw$endFrame(boolean renderLevel, CallbackInfo callback) {
        if (!swiftdraw$presented) {
            SwiftDrawStats.clearPresentationBaseline();
        }
        swiftdraw$presented = false;
    }
}
