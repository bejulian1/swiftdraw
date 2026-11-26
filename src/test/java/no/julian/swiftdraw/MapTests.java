package no.julian.swiftdraw;

import com.mojang.blaze3d.systems.RenderSystem;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Optional;
import net.fabricmc.api.EnvType;
import net.fabricmc.loader.impl.launch.knot.Knot;
import net.minecraft.SharedConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MapRenderer;
import net.minecraft.client.renderer.entity.ItemFrameRenderer;
import net.minecraft.client.renderer.entity.state.ItemFrameRenderState;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.state.MapRenderState;
import net.minecraft.client.renderer.state.MapRenderState.MapDecorationRenderState;
import net.minecraft.client.resources.MapTextureManager;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.resources.Identifier;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.decoration.GlowItemFrame;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.saveddata.maps.MapDecoration;
import net.minecraft.world.level.saveddata.maps.MapDecorationType;
import net.minecraft.world.level.saveddata.maps.MapId;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import no.julian.swiftdraw.config.SwiftDrawConfig;
import no.julian.swiftdraw.diag.SwiftDrawStats;
import no.julian.swiftdraw.lifecycle.RenderGeneration;
import no.julian.swiftdraw.map.MapDecorationCache;
import no.julian.swiftdraw.map.MapUploadCoalescer;

public final class MapTests {
    private static final int PIXEL = 16383;

    private MapTests() {}

    public static void main(String[] args) throws ReflectiveOperationException {
        if (args.length == 1) {
            var knot = new Knot(EnvType.CLIENT);
            var loader = knot.init(new String[] {"--gameDir", "."});
            knot.addToClassPath(Path.of(args[0]));
            loader.loadClass(MapTests.class.getName()).getMethod("framedMaps").invoke(null);
            return;
        }
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        if (!RenderSystem.isOnRenderThread()) RenderSystem.initRenderThread();
        var config = new SwiftDrawConfig();
        SwiftDrawConfig.setActive(config);
        uploads();
        decorations(config);
        levelDetach();
        System.out.println("MapTests passed");
    }

    private static void uploads() {
        var textures = new TestTextures();
        var id = new MapId(7);
        var data = newMap();
        applyPacket(textures, id, data, false, true);
        applyPacket(textures, id, data, false, true);
        check(textures.requests == 2, "Do not suppress a dirty request before the first upload");
        textures.prepare();
        int originalPixel = textures.uploadedPixel;

        applyPacket(textures, id, data, false, true);
        check(textures.requests == 2, "Identical uploaded colors allow decoration-only requests to skip");
        data.colors[PIXEL] = 17;
        applyPacket(textures, id, data, false, true);
        check(textures.requests == 3, "A decoration-only packet forwards an in-place color edit");
        textures.prepare();
        check(textures.uploadedPixel != originalPixel && textures.uploadedPixel == MapColor.getColorFromPackedId(17),
            "The forwarded request uploads the edited pixel");
        applyPacket(textures, id, data, false, true);
        check(textures.requests == 3, "The completed upload establishes the new snapshot");
        applyPacket(textures, id, data, true, false);
        check(textures.requests == 4, "A color-patch dirty request always forwards");
        textures.prepare();

        var replacement = newMap();
        replacement.colors[PIXEL] = 17;
        applyPacket(textures, id, replacement, false, true);
        check(textures.requests == 5, "Equal pixels on replacement saved data still forward");
        textures.prepare();
        textures.replaceData(id, data);
        applyPacket(textures, id, replacement, false, true);
        check(textures.requests == 6, "External backing-data replacement clears the upload snapshot");

        var secondManager = new TestTextures();
        textures.prepare();
        applyPacket(secondManager, id, replacement, false, true);
        check(secondManager.requests == 1, "Different texture managers get their own first dirty request");
    }

    private static void decorations(SwiftDrawConfig config) {
        config.mapsCoalesceUploads = false;
        config.maxMapDecorationEntries = 2;
        var textures = new TestTextures();
        var id = new MapId(8);
        var data = newMap();
        var marker = marker(3);
        data.addClientSideDecorations(List.of(marker));
        var extracted = extracted(marker);
        MapDecorationCache.store(null, id.id(), data, extracted);
        applyPacket(textures, id, data, true, false);
        applyPacket(textures, id, data, true, false);
        var first = new MapRenderState();
        var second = new MapRenderState();
        check(textures.requests == 2 && MapDecorationCache.restore(null, id.id(), data, first),
            "Color-only packets preserve decorations when coalescing is disabled");
        var firstMarker = first.decorations.getFirst();
        check(firstMarker.x == 3 && firstMarker.y == 5 && firstMarker.rot == 7
            && firstMarker.renderOnFrame && firstMarker.name == marker.name().orElseThrow(),
            "The snapshot preserves the extracted marker fields");
        firstMarker.x = 99;
        check(MapDecorationCache.restore(null, id.id(), data, second) && second.decorations.getFirst() != firstMarker
            && second.decorations.getFirst().x == 3, "A mutation to one frame's marker cannot leak into the next frame");
        first.decorations.clear();
        check(second.decorations.size() == 1, "Destination lists are independent");

        applyPacket(textures, id, data, false, true);
        check(!MapDecorationCache.restore(null, id.id(), data, first), "Decoration packets invalidate without upload coalescing");
        MapDecorationCache.store(null, id.id(), data, extracted);
        var replacement = newMap();
        replacement.addClientSideDecorations(List.of(marker));
        applyPacket(textures, id, replacement, true, false);
        check(!MapDecorationCache.restore(null, id.id(), replacement, first)
            && !MapDecorationCache.restore(null, id.id(), data, first), "Color-only replacement drops the old snapshot");

        MapDecorationCache.store(null, id.id(), data, extracted);
        var moved = marker(4);
        data.addClientSideDecorations(List.of(moved));
        check(!MapDecorationCache.restore(null, id.id(), data, first), "Moving a marker outside packet handling invalidates");
        MapDecorationCache.store(null, id.id(), data, extracted(moved));
        RenderGeneration.advanceResourceGeneration();
        check(!MapDecorationCache.restore(null, id.id(), data, first), "Resource reload drops extracted markers");

        var empty = newMap();
        var emptyDestination = extracted(marker);
        var initialStats = SwiftDrawStats.snapshot();
        check(MapDecorationCache.restore(null, id.id(), empty, emptyDestination)
            && emptyDestination.decorations.isEmpty(), "Empty maps clear a reused render state and finish immediately");
        MapDecorationCache.store(null, 1, data, extracted(moved));
        MapDecorationCache.store(null, 2, data, extracted(moved));
        MapDecorationCache.store(null, 3, empty, emptyDestination);
        check(MapDecorationCache.restore(null, 3, empty, emptyDestination), "Empty maps need no cached entry");
        var emptyStats = SwiftDrawStats.snapshot();
        check(initialStats.mapDecorationHits() == emptyStats.mapDecorationHits()
            && initialStats.mapDecorationMisses() == emptyStats.mapDecorationMisses(), "The empty path avoids snapshot lookups");
        check(MapDecorationCache.restore(null, 1, data, first) && MapDecorationCache.restore(null, 2, data, second),
            "Empty maps consume no cache capacity");
        MapDecorationCache.store(null, 4, data, extracted(moved));
        check(!MapDecorationCache.restore(null, 1, data, first), "A new nonempty snapshot evicts the least recently used map");
        config.mapsCoalesceUploads = true;
    }

    // Called in Fabric's transforming class loader without launching the client.
    public static void framedMaps() throws ReflectiveOperationException {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        if (!RenderSystem.isOnRenderThread()) RenderSystem.initRenderThread();

        setField(Minecraft.class, null, "instance", shell(Minecraft.class));
        var level = shell(ClientLevel.class);
        var maps = new CountingMaps();
        setField(ClientLevel.class, level, "mapData", maps);
        var id = new MapId(42);
        maps.put(id, newMap());

        var textures = new MapTextureManager(null) {
            @Override public Identifier prepareMapTexture(MapId mapId, MapItemSavedData data) {
                return Identifier.withDefaultNamespace("test_map");
            }
        };
        var mapRenderer = shell(MapRenderer.class);
        setField(MapRenderer.class, mapRenderer, "mapTextureManager", textures);
        var resolver = new CountingResolver();
        var renderer = shell(TestFrameRenderer.class);
        setField(ItemFrameRenderer.class, renderer, "itemModelResolver", resolver);
        setField(ItemFrameRenderer.class, renderer, "mapRenderer", mapRenderer);

        // Client login normally supplies the item component prototypes.
        for (String name : List.of("filled_map", "paper")) {
            var model = Identifier.withDefaultNamespace(name);
            BuiltInRegistries.ITEM.get(model).orElseThrow()
                .bindComponents(DataComponentMap.builder().set(DataComponents.ITEM_MODEL, model).build());
        }

        var state = new ItemFrameRenderState();
        var normal = new ItemFrame(EntityTypes.ITEM_FRAME, level);
        var vanilla = new ItemStack(Items.FILLED_MAP);
        vanilla.set(DataComponents.MAP_ID, id);
        setFrameItem(normal, vanilla);
        renderer.extractRenderState(normal, state, 0);
        check(resolver.calls == 0 && id.equals(state.mapId), "A resolved vanilla frame skips its default item model");

        var glow = new GlowItemFrame(EntityTypes.GLOW_ITEM_FRAME, level);
        var withoutModel = vanilla.copy();
        withoutModel.remove(DataComponents.ITEM_MODEL);
        setFrameItem(glow, withoutModel);
        renderer.extractRenderState(glow, state, 0);
        check(resolver.calls == 0 && id.equals(state.mapId) && state.isGlowFrame,
            "A resolved vanilla glow frame skips a stack with no item model");

        var custom = vanilla.copy();
        var customModel = Identifier.fromNamespaceAndPath("test", "custom_map");
        custom.set(DataComponents.ITEM_MODEL, customModel);
        setFrameItem(normal, custom);
        maps.lookups = 0;
        renderer.extractRenderState(normal, state, 0);
        check(resolver.calls == 1 && customModel.equals(resolver.lastModel) && maps.lookups == 1 && id.equals(state.mapId),
            "A custom item model reaches the resolver and retains the vanilla map lookup");

        var modded = new ItemFrame(EntityTypes.ITEM_FRAME, level) {
            private int queries;

            @Override public MapId getFramedMapId(ItemStack stack) {
                check(resolver.calls == 2, "The modded frame queries the map after resolving its item");
                check(++queries == 1, "The modded frame must receive exactly one map ID query");
                return id;
            }
        };
        setFrameItem(modded, vanilla);
        maps.lookups = 0;
        renderer.extractRenderState(modded, state, 0);
        check(resolver.calls == 2 && maps.lookups == 1 && id.equals(state.mapId),
            "A modded frame retains the resolver and its overridden map selection");

        var otherItem = new ItemStack(Items.PAPER);
        otherItem.set(DataComponents.MAP_ID, id);
        setFrameItem(normal, otherItem);
        renderer.extractRenderState(normal, state, 0);
        check(resolver.calls == 3 && id.equals(state.mapId), "A different item with a map component still resolves its model");

        maps.clear();
        setFrameItem(normal, vanilla);
        renderer.extractRenderState(normal, state, 0);
        check(resolver.calls == 4 && state.mapId == null, "A filled map with missing saved data still resolves its item model");
        System.out.println("Fabric-transformed item-frame checks passed");
    }

    private static void setFrameItem(ItemFrame frame, ItemStack stack) throws ReflectiveOperationException {
        var field = ItemFrame.class.getDeclaredField("DATA_ITEM");
        field.setAccessible(true);
        @SuppressWarnings("unchecked")
        var accessor = (EntityDataAccessor<ItemStack>) field.get(null);
        frame.setInvisible(true);
        frame.getEntityData().set(accessor, stack);
    }

    private static <T> T shell(Class<T> type) throws ReflectiveOperationException {
        var unsafe = Class.forName("sun.misc.Unsafe");
        var field = unsafe.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        return type.cast(unsafe.getMethod("allocateInstance", Class.class).invoke(field.get(null), type));
    }

    private static void setField(Class<?> owner, Object object, String name, Object value) throws ReflectiveOperationException {
        var field = owner.getDeclaredField(name);
        field.setAccessible(true);
        field.set(object, value);
    }

    private static final class TestFrameRenderer extends ItemFrameRenderer<ItemFrame> {
        TestFrameRenderer() { super(null); }

        @Override protected void extractNameTags(ItemFrame frame, ItemFrameRenderState state, float tick) {}
        @Override protected int getBlockLightLevel(ItemFrame frame, BlockPos pos) { return 0; }
        @Override protected int getSkyLightLevel(ItemFrame frame, BlockPos pos) { return 0; }
    }

    private static final class CountingMaps extends HashMap<MapId, MapItemSavedData> {
        int lookups;

        @Override public MapItemSavedData get(Object id) {
            lookups++;
            return super.get(id);
        }
    }

    private static final class CountingResolver extends ItemModelResolver {
        int calls;
        Identifier lastModel;

        CountingResolver() {
            super(null);
        }

        @Override public void updateForNonLiving(ItemStackRenderState state, ItemStack stack,
                ItemDisplayContext context, Entity entity) {
            calls++;
            lastModel = stack.get(DataComponents.ITEM_MODEL);
            state.clear();
        }
    }

    private static void levelDetach() {
        var id = new MapId(19);
        var data = newMap();
        var marker = marker(0);
        data.addClientSideDecorations(List.of(marker));
        var textures = new TestTextures();
        applyPacket(textures, id, data, false, true);
        textures.prepare();
        MapDecorationCache.store(null, id.id(), data, extracted(marker));
        int previous = RenderGeneration.levelGeneration();

        RenderGeneration.onLevelDetach(true);
        check(!MapDecorationCache.restore(null, id.id(), data, new MapRenderState()),
            "Play to configuration invalidates the map while the old data is still reachable");
        applyPacket(textures, id, data, false, true);
        check(textures.requests == 2, "Play to configuration clears the uploaded color snapshot");
        RenderGeneration.onLevelDetach(false);
        check(RenderGeneration.levelGeneration() == previous + 1, "Disconnect from configuration does not advance again");
    }

    private static void applyPacket(MapTextureManager manager, MapId id, MapItemSavedData data,
                                    boolean colors, boolean decorations) {
        MapDecorationCache.onPacket(id.id(), data, decorations);
        if (!MapUploadCoalescer.skipDirtyRequest(manager, id, data, colors)) manager.update(id, data);
    }

    private static MapItemSavedData newMap() {
        return MapItemSavedData.createForClient((byte) 0, false, Level.OVERWORLD);
    }

    private static MapDecoration marker(int x) {
        var type = Holder.direct(new MapDecorationType(Identifier.withDefaultNamespace("test"), true, false));
        return new MapDecoration(type, (byte) x, (byte) 5, (byte) 7, Optional.of(Component.literal("Banner")));
    }

    private static MapRenderState extracted(MapDecoration value) {
        var state = new MapRenderState();
        var decoration = new MapDecorationRenderState();
        decoration.x = value.x();
        decoration.y = value.y();
        decoration.rot = value.rot();
        decoration.renderOnFrame = value.renderOnFrame();
        decoration.name = value.name().orElseThrow();
        state.decorations.add(decoration);
        return state;
    }

    private static final class TestTextures extends MapTextureManager {
        MapId dirtyId;
        MapItemSavedData data;
        boolean dirty;
        int requests;
        int uploadedPixel;

        TestTextures() {
            super(null);
        }

        @Override
        public void update(MapId id, MapItemSavedData data) {
            replaceData(id, data);
            dirty = true;
            requests++;
        }

        void replaceData(MapId id, MapItemSavedData nextData) {
            if (data != null && data != nextData) {
                MapUploadCoalescer.textureDataReplaced(this, id.id());
                dirty = true;
            }
            data = nextData;
            dirtyId = id;
        }

        void prepare() {
            check(dirty, "Only dirty textures upload");
            uploadedPixel = MapColor.getColorFromPackedId(data.colors[PIXEL]);
            MapUploadCoalescer.textureUploaded(this, dirtyId.id(), data);
            dirty = false;
        }
    }

    private static void check(boolean result, String message) {
        if (!result) throw new AssertionError(message);
    }
}
