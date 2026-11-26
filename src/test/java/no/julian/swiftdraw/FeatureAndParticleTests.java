package no.julian.swiftdraw;

import com.mojang.blaze3d.systems.ScissorState;
import net.minecraft.client.renderer.rendertype.PreparedRenderType;
import no.julian.swiftdraw.feature.FeatureMaterialIndex;
import no.julian.swiftdraw.feature.ParticleLayerCache;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public final class FeatureAndParticleTests {
    private record Material(String name, int tint) {}

    public static void main(String[] args) {
        materialIndex();
        preparedMaterialEquality();
        particleLayerCache();
        retainedParticleLayerView();
        System.out.println("Feature and particle tests passed.");
    }

    private static void materialIndex() {
        Material first = new Material("sign", 1);
        Material duplicate = new Material("sign", 1);
        List<Material> materials = new ArrayList<>(Arrays.asList(first, null, duplicate));
        FeatureMaterialIndex index = new FeatureMaterialIndex();

        equal(-1, index.indexOf(List.of(), null));
        equal(0, index.indexOf(materials, duplicate));
        equal(1, index.indexOf(materials, null));
        equal(false, index.isActive());
        Material fourth = new Material("banner", 2);
        materials.add(fourth);
        equal(3, index.indexOf(materials, fourth));
        while (materials.size() < 15) {
            materials.add(new Material("chest", materials.size()));
        }
        equal(0, index.indexOf(materials, duplicate));
        equal(false, index.isActive());
        materials.add(new Material("chest", 15));
        equal(3, index.indexOf(materials, fourth));
        equal(true, index.isActive());
        equal(0, index.indexOf(materials, duplicate));
        equal(1, index.indexOf(materials, null));
        Material appended = new Material("map", 3);
        equal(-1, index.indexOf(materials, appended));
        materials.add(appended);
        materials.add(duplicate);
        equal(16, index.indexOf(materials, appended));
        equal(0, index.indexOf(materials, duplicate));

        materials.clear();
        equal(-1, index.indexOf(materials, null));
        equal(false, index.isActive());
        materials.addAll(Arrays.asList(null, fourth, duplicate, first));
        equal(2, index.indexOf(materials, first));
        index.clear();
        equal(false, index.isActive());
        equal(0, index.indexOf(materials, null));
    }

    private static void preparedMaterialEquality() {
        ScissorState scissor = new ScissorState();
        scissor.enable(2, 3, 10, 12);
        var first = new PreparedRenderType("test", null, null, null, scissor, List.of());
        var copy = new PreparedRenderType("test", null, null, null, new ScissorState(scissor), List.of());
        List<PreparedRenderType> materials = Collections.nCopies(16, first);
        var index = new FeatureMaterialIndex();
        equal(0, index.indexOf(materials, first));
        equal(true, index.isActive());
        equal(-1, materials.indexOf(copy));
        equal(-1, index.indexOf(materials, copy));
    }

    private static void particleLayerCache() {
        ParticleLayerCache<Material, Object> cache = new ParticleLayerCache<>();
        Material layer = new Material("opaque", 1);
        Material equalLayer = new Material("opaque", 1);
        Object storage = new Object();
        Map<Material, Object> layers = new HashMap<>();
        layers.put(layer, storage);
        layers.put(null, storage);

        equal(null, cache.get(layer, layers));
        cache.remember(layer, storage, layers);
        equal(storage, cache.get(layer, layers));
        equal(null, cache.get(equalLayer, layers));
        cache.remember(equalLayer, storage, layers);
        equal(null, cache.get(layer, layers));
        equal(storage, cache.get(equalLayer, layers));
        cache.clear();
        equal(null, cache.get(equalLayer, layers));
        equal(null, cache.get(null, layers));
        cache.remember(null, storage, layers);
        equal(storage, cache.get(null, layers));
        cache.clear();
        equal(null, cache.get(null, layers));
    }

    private static void retainedParticleLayerView() {
        Material layer = new Material("translucent", 1);
        Map<Material, List<Integer>> layers = new HashMap<>();
        ParticleLayerCache<Material, List<Integer>> cache = new ParticleLayerCache<>();

        addParticle(layers, cache, layer, 1);
        var view = layers.keySet();
        equal(true, view.remove(layer));
        addParticle(layers, cache, layer, 2);
        equal(List.of(2), layers.get(layer));

        // Vanilla clear() empties each storage but retains the map and its key set.
        layers.values().forEach(List::clear);
        cache.clear();
        addParticle(layers, cache, layer, 3);
        var iterator = view.iterator();
        equal(layer, iterator.next());
        iterator.remove();
        addParticle(layers, cache, layer, 4);
        equal(List.of(4), layers.get(layer));

        view.clear();
        addParticle(layers, cache, layer, 5);
        addParticle(layers, cache, layer, 6);
        equal(List.of(5, 6), layers.get(layer));
    }

    private static void addParticle(Map<Material, List<Integer>> layers,
                                    ParticleLayerCache<Material, List<Integer>> cache, Material layer, int quad) {
        var storage = cache.get(layer, layers);
        if (storage == null) {
            storage = layers.computeIfAbsent(layer, ignored -> new ArrayList<>());
            cache.remember(layer, storage, layers);
        }
        storage.add(quad);
    }

    private static void equal(Object expected, Object actual) {
        if (!Objects.equals(expected, actual)) {
            throw new AssertionError("Expected " + expected + ", got " + actual);
        }
    }
}
