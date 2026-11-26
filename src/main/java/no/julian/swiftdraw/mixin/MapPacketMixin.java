package no.julian.swiftdraw.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.resources.MapTextureManager;
import net.minecraft.network.protocol.game.ClientboundMapItemDataPacket;
import net.minecraft.world.level.saveddata.maps.MapId;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import no.julian.swiftdraw.diag.SwiftDrawStats;
import no.julian.swiftdraw.map.MapDecorationCache;
import no.julian.swiftdraw.map.MapUploadCoalescer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
abstract class MapPacketMixin {
    @WrapOperation(method = "handleMapItemData(Lnet/minecraft/network/protocol/game/ClientboundMapItemDataPacket;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/resources/MapTextureManager;update("
                    + "Lnet/minecraft/world/level/saveddata/maps/MapId;Lnet/minecraft/world/level/saveddata/maps/MapItemSavedData;)V"),
            require = 1, allow = 1)
    private void swiftdraw$update(MapTextureManager manager, MapId id, MapItemSavedData data, Operation<Void> original,
                                  ClientboundMapItemDataPacket packet) {
        MapDecorationCache.onPacket(id.id(), data, packet.decorations().isPresent());
        if (!MapUploadCoalescer.skipDirtyRequest(manager, id, data, packet.colorPatch().isPresent())) {
            original.call(manager, id, data);
            SwiftDrawStats.recordMapUploadExecuted();
        }
    }
}

@Mixin(MapTextureManager.class)
abstract class MapTextureResetMixin {
    // close() goes through resetData().
    @Inject(method = "resetData()V", at = @At("HEAD"), allow = 1)
    private void swiftdraw$reset(CallbackInfo ci) { MapUploadCoalescer.clear(); }
}

@Mixin(targets = "net.minecraft.client.resources.MapTextureManager$MapInstance")
abstract class MapTextureUploadMixin {
    @Shadow private MapItemSavedData data;
    @Unique private MapTextureManager swiftdraw$owner;
    @Unique private int swiftdraw$id;

    @Inject(method = "<init>(Lnet/minecraft/client/resources/MapTextureManager;I"
            + "Lnet/minecraft/world/level/saveddata/maps/MapItemSavedData;)V", at = @At("RETURN"), allow = 1)
    private void swiftdraw$trackTexture(MapTextureManager owner, int id, MapItemSavedData initialData, CallbackInfo ci) {
        swiftdraw$owner = owner;
        swiftdraw$id = id;
    }

    @Inject(method = "replaceMapData(Lnet/minecraft/world/level/saveddata/maps/MapItemSavedData;)V",
            at = @At("HEAD"), allow = 1)
    private void swiftdraw$replaceTextureData(MapItemSavedData replacement, CallbackInfo ci) {
        if (data != replacement) MapUploadCoalescer.textureDataReplaced(swiftdraw$owner, swiftdraw$id);
    }

    @Inject(method = "updateTextureIfNeeded()V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/texture/DynamicTexture;upload()V",
                    shift = At.Shift.AFTER), allow = 1)
    private void swiftdraw$recordUpload(CallbackInfo ci) {
        MapUploadCoalescer.textureUploaded(swiftdraw$owner, swiftdraw$id, data);
    }
}
