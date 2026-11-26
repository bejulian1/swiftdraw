package no.julian.swiftdraw.map;

import it.unimi.dsi.fastutil.ints.Int2ObjectLinkedOpenHashMap;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.nio.ByteOrder;
import java.util.Arrays;
import net.minecraft.client.resources.MapTextureManager;
import net.minecraft.world.level.saveddata.maps.MapId;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import no.julian.swiftdraw.config.SwiftDrawConfig;
import no.julian.swiftdraw.diag.SwiftDrawStats;
import no.julian.swiftdraw.lifecycle.RenderGeneration;

public final class MapUploadCoalescer {
    private static final int MAX_REGISTRATIONS = 1024;
    private static final VarHandle LONGS = MethodHandles.byteArrayViewVarHandle(long[].class, ByteOrder.nativeOrder());
    private static final long HASH_MULTIPLIER = 0x9E3779B185EBCA87L;

    private static final class Registration {
        final MapTextureManager owner;
        final MapItemSavedData data;
        final byte[] pixels;
        long colorHash;

        Registration(MapTextureManager owner, MapItemSavedData data) {
            this.owner = owner;
            this.data = data;
            this.pixels = new byte[data.colors.length];
        }

        boolean matches(MapTextureManager owner, MapItemSavedData data) {
            return this.owner == owner && this.data == data;
        }
    }

    private static final Int2ObjectLinkedOpenHashMap<Registration> REGISTERED = new Int2ObjectLinkedOpenHashMap<>();

    static {
        RenderGeneration.onLevelChange(MapUploadCoalescer::clear);
        RenderGeneration.onResourceReload(MapUploadCoalescer::clear);
    }

    private MapUploadCoalescer() {}

    public static synchronized boolean skipDirtyRequest(MapTextureManager manager, MapId id,
                                                        MapItemSavedData data, boolean colors) {
        if (colors || !SwiftDrawConfig.get().mapsCoalesceUploads) return false;
        var previous = REGISTERED.getAndMoveToLast(id.id());
        if (previous == null || !previous.matches(manager, data)) return false;
        byte[] pixels = data.colors;
        // Compare the uploaded bytes as well so a checksum collision cannot hide an edit.
        if (colorHash(pixels) != previous.colorHash || !Arrays.equals(pixels, previous.pixels)) return false;
        SwiftDrawStats.recordMapUploadSkipped();
        return true;
    }

    public static synchronized void textureUploaded(MapTextureManager manager, int id, MapItemSavedData data) {
        byte[] pixels = data.colors;
        var registration = REGISTERED.getAndMoveToLast(id);
        if (registration == null || !registration.matches(manager, data) || registration.pixels.length != pixels.length) {
            registration = new Registration(manager, data);
            REGISTERED.putAndMoveToLast(id, registration);
            if (REGISTERED.size() > MAX_REGISTRATIONS) REGISTERED.removeFirst();
        }
        System.arraycopy(pixels, 0, registration.pixels, 0, pixels.length);
        registration.colorHash = colorHash(registration.pixels);
    }

    public static synchronized void textureDataReplaced(MapTextureManager manager, int id) {
        var registration = REGISTERED.get(id);
        if (registration != null && registration.owner == manager) REGISTERED.remove(id);
    }

    private static long colorHash(byte[] pixels) {
        long hash = pixels.length;
        int offset = 0;
        for (; offset <= pixels.length - Long.BYTES; offset += Long.BYTES) {
            hash = (hash ^ (long) LONGS.get(pixels, offset)) * HASH_MULTIPLIER;
        }
        for (; offset < pixels.length; offset++) {
            hash = (hash ^ Byte.toUnsignedLong(pixels[offset])) * HASH_MULTIPLIER;
        }
        return hash;
    }

    public static synchronized void clear() { REGISTERED.clear(); }
}
