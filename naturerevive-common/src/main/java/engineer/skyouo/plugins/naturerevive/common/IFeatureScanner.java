package engineer.skyouo.plugins.naturerevive.common;

import java.util.List;
import java.util.Map;

public interface IFeatureScanner {
    int MAX_TARGETS = 64;

    interface HitSink {
        void accept(int chunkX, int chunkZ, long targets);
    }

    static long key(int chunkX, int chunkZ) {
        return (chunkX & 0xFFFFFFFFL) | ((chunkZ & 0xFFFFFFFFL) << 32);
    }

    static int x(long key) {
        return (int) key;
    }

    static int z(long key) {
        return (int) (key >>> 32);
    }

    List<String> targets();

    List<String> unmatchedPatterns();

    int[] borderChunks();

    void scanColumn(int chunkX, int minChunkZ, int maxChunkZ, HitSink sink);

    Long presentTargets(int chunkX, int chunkZ);

    default boolean supportsAreaPreparation() {
        return false;
    }

    default Object captureArea(long[] chunks) {
        throw new UnsupportedOperationException("Area preparation is not implemented on this Minecraft version.");
    }

    default Map<Long, Object> prepareArea(long[] chunks, Object captured) {
        throw new UnsupportedOperationException("Area preparation is not implemented on this Minecraft version.");
    }
}
