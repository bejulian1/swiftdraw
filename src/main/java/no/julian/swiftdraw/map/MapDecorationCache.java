package no.julian.swiftdraw.map;

import com.mojang.blaze3d.systems.RenderSystem;
import it.unimi.dsi.fastutil.ints.Int2ObjectLinkedOpenHashMap;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import net.minecraft.client.renderer.MapRenderer;
import net.minecraft.client.renderer.state.MapRenderState;
import net.minecraft.client.renderer.state.MapRenderState.MapDecorationRenderState;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.saveddata.maps.MapDecoration;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import no.julian.swiftdraw.config.SwiftDrawConfig;
import no.julian.swiftdraw.diag.SwiftDrawStats;
import no.julian.swiftdraw.lifecycle.RenderGeneration;

public final class MapDecorationCache {
    public interface DecorationData {
        int swiftdraw$decorationCount();
        long swiftdraw$decorationRevision();
    }

    private record Marker(TextureAtlasSprite atlasSprite, byte x, byte y, byte rot, boolean renderOnFrame,
                          Component name) {
        Marker(MapDecorationRenderState state) {
            this(state.atlasSprite, state.x, state.y, state.rot, state.renderOnFrame, state.name);
        }

        MapDecorationRenderState restore() {
            var state = new MapDecorationRenderState();
            state.atlasSprite = atlasSprite;
            state.x = x;
            state.y = y;
            state.rot = rot;
            state.renderOnFrame = renderOnFrame;
            state.name = name;
            return state;
        }
    }

    private record Snapshot(MapRenderer renderer, MapItemSavedData data, long revision,
                            Marker[] markers, List<MapDecoration> sources) {
        boolean matches(DecorationData tracked, int size) {
            if (size >= 0 && size != markers.length) return false;
            if (tracked != null) return tracked.swiftdraw$decorationRevision() == revision;
            if (sources == null) return false;
            int index = 0;
            for (MapDecoration decoration : data.getDecorations()) {
                if (index == sources.size() || sources.get(index++) != decoration) return false;
            }
            return index == sources.size();
        }
    }

    private static final Int2ObjectLinkedOpenHashMap<Snapshot> SNAPSHOTS = new Int2ObjectLinkedOpenHashMap<>();

    static {
        RenderGeneration.onResourceReload(MapDecorationCache::clear);
        RenderGeneration.onLevelChange(MapDecorationCache::clear);
    }

    private MapDecorationCache() {}

    public static synchronized void onPacket(int id, MapItemSavedData data, boolean decorations) {
        if (!SwiftDrawConfig.get().mapsCacheDecorations) return;
        Snapshot previous = SNAPSHOTS.get(id);
        if (previous != null && (decorations || previous.data != data)) SNAPSHOTS.remove(id);
    }

    private static int limit() {
        SwiftDrawConfig config = SwiftDrawConfig.get();
        return config.mapsCacheDecorations && RenderSystem.isOnRenderThread() ? config.maxMapDecorationEntries : 0;
    }

    private static int decorationCount(MapItemSavedData data, DecorationData tracked) {
        if (tracked != null) return tracked.swiftdraw$decorationCount();
        return data.getDecorations() instanceof Collection<?> decorations ? decorations.size() : -1;
    }

    public static boolean restore(MapRenderer renderer, int id, MapItemSavedData data, MapRenderState dest) {
        int limit = limit();
        if (limit <= 0) return false;
        DecorationData tracked = data instanceof DecorationData decorationData ? decorationData : null;
        int size = decorationCount(data, tracked);
        if (size == 0) {
            if (!dest.decorations.isEmpty()) dest.decorations.clear();
            return true;
        }

        synchronized (MapDecorationCache.class) {
            trim(limit);
            Snapshot snapshot = SNAPSHOTS.getAndMoveToLast(id);
            if (snapshot == null || snapshot.data != data || snapshot.renderer != renderer || !snapshot.matches(tracked, size)) {
                SwiftDrawStats.recordMapDecorationMiss();
                return false;
            }
            dest.decorations.clear();
            for (Marker marker : snapshot.markers) dest.decorations.add(marker.restore());
            SwiftDrawStats.recordMapDecorationHit();
            return true;
        }
    }

    public static synchronized void store(MapRenderer renderer, int id, MapItemSavedData data, MapRenderState state) {
        int limit = limit();
        if (limit <= 0 || state.decorations.isEmpty()) return;
        DecorationData tracked = data instanceof DecorationData decorationData ? decorationData : null;
        int size = state.decorations.size();
        if (tracked != null && tracked.swiftdraw$decorationCount() != size) return;

        List<MapDecoration> sources = null;
        if (tracked == null) {
            sources = new ArrayList<>(size);
            for (MapDecoration decoration : data.getDecorations()) sources.add(decoration);
            if (sources.size() != size) return;
        }

        var markers = new Marker[size];
        for (int i = 0; i < size; i++) markers[i] = new Marker(state.decorations.get(i));
        long revision = tracked == null ? 0 : tracked.swiftdraw$decorationRevision();
        SNAPSHOTS.putAndMoveToLast(id, new Snapshot(renderer, data, revision, markers, sources));
        trim(limit);
    }

    private static void trim(int limit) {
        while (SNAPSHOTS.size() > limit) SNAPSHOTS.removeFirst();
    }

    public static synchronized void clear() { SNAPSHOTS.clear(); }
}
