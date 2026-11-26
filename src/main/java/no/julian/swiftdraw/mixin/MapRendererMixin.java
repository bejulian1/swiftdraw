package no.julian.swiftdraw.mixin;

import java.util.Map;
import net.minecraft.client.renderer.MapRenderer;
import net.minecraft.client.renderer.state.MapRenderState;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.world.level.saveddata.maps.MapDecoration;
import net.minecraft.world.level.saveddata.maps.MapId;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import no.julian.swiftdraw.map.MapDecorationCache;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MapRenderer.class)
abstract class MapRendererMixin {
    private static final String EXTRACT = "extractRenderState(Lnet/minecraft/world/level/saveddata/maps/MapId;"
            + "Lnet/minecraft/world/level/saveddata/maps/MapItemSavedData;Lnet/minecraft/client/renderer/state/MapRenderState;)V";

    // Texture assignment and any pending pixel upload precede this point.
    @Inject(method = EXTRACT, at = @At(value = "INVOKE", target = "Ljava/util/List;clear()V"), cancellable = true, allow = 1)
    private void swiftdraw$restore(MapId id, MapItemSavedData data, MapRenderState dest, CallbackInfo ci) {
        if (MapDecorationCache.restore((MapRenderer) (Object) this, id.id(), data, dest)) ci.cancel();
    }

    @Inject(method = EXTRACT, at = @At("RETURN"), allow = 1)
    private void swiftdraw$store(MapId id, MapItemSavedData data, MapRenderState dest, CallbackInfo ci) {
        MapDecorationCache.store((MapRenderer) (Object) this, id.id(), data, dest);
    }
}

@Mixin(MapItemSavedData.class)
abstract class MapDecorationDataMixin implements MapDecorationCache.DecorationData {
    @Shadow @Final private Map<String, MapDecoration> decorations;
    @Unique private long swiftdraw$decorationRevision;

    @Override
    public int swiftdraw$decorationCount() {
        return decorations.size();
    }

    @Override
    public long swiftdraw$decorationRevision() {
        return swiftdraw$decorationRevision;
    }

    // Public values views can remove markers, which is also detected by the size check.
    @Inject(method = {"setDecorationsDirty()V", "addClientSideDecorations(Ljava/util/List;)V"},
            at = @At("HEAD"), require = 2, expect = 2, allow = 2)
    private void swiftdraw$invalidateDecorations(CallbackInfo ci) {
        swiftdraw$decorationRevision++;
    }
}

@Mixin(TextureAtlas.class)
abstract class MapDecorationAtlasMixin {
    @Inject(method = "upload(Lnet/minecraft/client/renderer/texture/SpriteLoader$Preparations;)V",
            at = @At(value = "FIELD", target = "Lnet/minecraft/client/renderer/texture/TextureAtlas;"
                    + "missingSprite:Lnet/minecraft/client/renderer/texture/TextureAtlasSprite;",
                    opcode = Opcodes.PUTFIELD, shift = At.Shift.AFTER), allow = 1)
    private void swiftdraw$invalidateSprites(CallbackInfo ci) {
        MapDecorationCache.clear();
    }
}
