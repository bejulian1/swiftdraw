package no.julian.swiftdraw.feature;

import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;

import java.util.List;
import java.util.Objects;

/** First-index lookup for the append-only material list of one feature group. */
public final class FeatureMaterialIndex {
    public static final int MIN_SIZE = 16;

    private Object2IntOpenHashMap<Object> firstIndices;
    private int indexedSize;

    public int indexOf(List<?> materials, Object material) {
        int size = materials.size();
        if (size < indexedSize) {
            clear();
        }
        if (size < MIN_SIZE) {
            for (int i = 0; i < size; i++) {
                if (Objects.equals(material, materials.get(i))) {
                    return i;
                }
            }
            return -1;
        }
        if (firstIndices == null) {
            firstIndices = new Object2IntOpenHashMap<>(size);
            firstIndices.defaultReturnValue(-1);
        }
        // Index actual list entries, including entries appended through the ordered path.
        for (int i = indexedSize; i < size; i++) {
            firstIndices.putIfAbsent(materials.get(i), i);
        }
        indexedSize = size;
        return firstIndices.getInt(material);
    }

    public void clear() {
        firstIndices = null;
        indexedSize = 0;
    }

    public boolean isActive() {
        return firstIndices != null;
    }
}
