package no.julian.swiftdraw.mixin;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Hud;
import no.julian.swiftdraw.config.SwiftDrawConfig;
import no.julian.swiftdraw.diag.SwiftDrawHud;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Hud.class)
public abstract class GuiHudMixin {
    @Shadow @Final private Minecraft minecraft;
    @Shadow private boolean isHidden;

    @Inject(
        method = "extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/client/DeltaTracker;)V",
        at = @At("TAIL"), allow = 1
    )
    private void swiftdraw$extractOverlay(GuiGraphicsExtractor graphics, DeltaTracker delta, CallbackInfo callback) {
        if (!isHidden && SwiftDrawConfig.get().isHudEnabled()) {
            SwiftDrawHud.extract(graphics, minecraft.font);
        }
    }
}
