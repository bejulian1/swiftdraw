package no.julian.swiftdraw.feature;

import java.util.Map;

/** Identity shortcut for consecutive uses of the same layer in one render state. */
public final class ParticleLayerCache<L, S> {
    private L lastLayer;
    private S lastStorage;
    private int lastSize;

    public S get(L layer, Map<?, ?> layers) {
        // The public keySet view can only remove entries. Any intervening insertion
        // goes through add and refreshes the shortcut, even if the size returns to lastSize.
        return lastLayer == layer && lastStorage != null && lastSize == layers.size() ? lastStorage : null;
    }

    public void remember(L layer, S storage, Map<?, ?> layers) {
        lastLayer = layer;
        lastStorage = layers.get(layer) == storage ? storage : null;
        lastSize = layers.size();
    }

    public void clear() {
        lastLayer = null;
        lastStorage = null;
    }
}
