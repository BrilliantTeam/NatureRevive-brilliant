package engineer.skyouo.plugins.naturerevive.spigot.managers.features;

public record FeatureArea(int minX, int minZ, int maxX, int maxZ) {
    public static FeatureArea of(int[] borderChunks, int radiusBlocks) {
        FeatureArea border = new FeatureArea(borderChunks[0], borderChunks[1], borderChunks[2], borderChunks[3]);
        if (radiusBlocks <= 0) return border;

        int centerX = Math.floorDiv(border.minX + border.maxX, 2);
        int centerZ = Math.floorDiv(border.minZ + border.maxZ, 2);
        int radius = -Math.floorDiv(-radiusBlocks, 16);

        return new FeatureArea(
                Math.max(border.minX, centerX - radius),
                Math.max(border.minZ, centerZ - radius),
                Math.min(border.maxX, centerX + radius),
                Math.min(border.maxZ, centerZ + radius));
    }

    public long chunks() {
        if (maxX < minX || maxZ < minZ) return 0;
        return ((long) maxX - minX + 1) * ((long) maxZ - minZ + 1);
    }

    public boolean contains(int chunkX, int chunkZ) {
        return chunkX >= minX && chunkX <= maxX && chunkZ >= minZ && chunkZ <= maxZ;
    }
}
