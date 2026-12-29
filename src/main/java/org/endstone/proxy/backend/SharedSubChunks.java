package org.endstone.proxy.backend;

import java.lang.ref.WeakReference;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicReferenceArray;

final class SharedSubChunks {

    private static final int SLOTS = 1 << 15;
    private static final AtomicReferenceArray<WeakReference<byte[]>> KEPT = new AtomicReferenceArray<>(SLOTS);

    private SharedSubChunks() {
    }

    static byte[] share(byte[] subChunk) {
        int hash = Arrays.hashCode(subChunk) * 0x9E3779B9;
        int slot = hash >>> 17;
        WeakReference<byte[]> reference = KEPT.get(slot);
        byte[] kept = reference == null ? null : reference.get();
        if (kept != null && Arrays.equals(kept, subChunk)) {
            return kept;
        }
        KEPT.set(slot, new WeakReference<>(subChunk));
        return subChunk;
    }
}
