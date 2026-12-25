package engineer.skyouo.plugins.naturerevive.common;

import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.BlockState;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;

public interface INMSWrapper {
    List<String> getCompatibleNMSVersion();

    String getNbtAsString(World world, BlockState blockState);

    void setBlockNMS(World world, int x, int y, int z, BlockData data);

    void loadTileEntity(World world, int x, int y, int z, String nbt);

    void createTileEntity(World world, int x, int y, int z, BlockData data, String nbt);

    double[] getRecentTps();

    double getLuckForPlayer(Player player);

    BlockState convertBlockDataToBlockState(BlockData blockData);

    int getWorldMinHeight(World world);

    Material[] getOreBlocks();

    default boolean isChunkGenerated(World world, int chunkX, int chunkZ) {
        return world.isChunkGenerated(chunkX, chunkZ);
    }

    default CompletableFuture<Boolean> isSavedAsFull(World world, int chunkX, int chunkZ) {
        return CompletableFuture.completedFuture(false);
    }

    default boolean supportsInPlaceRegeneration() {
        return false;
    }

    default Object captureRegenerationContext(World world, int chunkX, int chunkZ) {
        throw new UnsupportedOperationException("In-place regeneration is not implemented on this Minecraft version.");
    }

    default Object prepareRegeneratedChunk(World world, int chunkX, int chunkZ, Object context) {
        throw new UnsupportedOperationException("In-place regeneration is not implemented on this Minecraft version.");
    }

    default void applyRegeneratedChunk(World world, int chunkX, int chunkZ, Object prepared) {
        throw new UnsupportedOperationException("In-place regeneration is not implemented on this Minecraft version.");
    }

    default void applyRegeneratedChunk(World world, int chunkX, int chunkZ, Object prepared, boolean regenerateEntities) {
        applyRegeneratedChunk(world, chunkX, chunkZ, prepared);
    }

    default void applyRegeneratedChunk(World world, int chunkX, int chunkZ, Object prepared, boolean regenerateEntities, boolean updateStructures) {
        applyRegeneratedChunk(world, chunkX, chunkZ, prepared, regenerateEntities);
    }

    default IFeatureScanner createFeatureScanner(World world, List<String> biomePatterns, List<String> structurePatterns) {
        return null;
    }
}
