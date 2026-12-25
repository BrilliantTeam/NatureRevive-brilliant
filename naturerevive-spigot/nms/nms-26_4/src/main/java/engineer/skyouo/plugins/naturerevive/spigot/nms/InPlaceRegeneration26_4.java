package engineer.skyouo.plugins.naturerevive.spigot.nms;

import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.QuartPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.GenerationChunkHolder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntitySpawnRequest;
import net.minecraft.world.entity.EntityType;
import net.minecraft.util.StaticCache2D;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.biome.NoiseBiomeResolver;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.UpgradeData;
import net.minecraft.world.level.chunk.status.ChunkDependencies;
import net.minecraft.world.level.chunk.status.ChunkPyramid;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.chunk.status.ChunkStep;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureStart;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiConsumer;

/** Replays the vanilla worldgen pipeline into detached chunks, then diffs the result onto the live chunk. */
final class InPlaceRegeneration26_4 {
    private InPlaceRegeneration26_4() {
    }

    /** One chunk's structure bookkeeping, copied out of the live world. */
    record Structures(Map<Structure, StructureStart> starts, Map<Structure, LongSet> references) {
    }

    /** Hands out a detached chunk without touching the real chunk system, so nothing can collide with it. */
    private static final class DetachedHolder extends GenerationChunkHolder {
        private final Scratch scratch;
        private final int x;
        private final int z;

        DetachedHolder(Scratch scratch, int x, int z) {
            super(new ChunkPos(x, z));
            this.scratch = scratch;
            this.x = x;
            this.z = z;
        }

        @Override
        public ChunkAccess getChunkIfPresentUnchecked(ChunkStatus status) {
            return this.scratch.chunk(this.x, this.z);
        }

        @Override
        protected void addSaveDependency(CompletableFuture<?> future) {
        }

        @Override
        public int getTicketLevel() {
            return 0;
        }

        @Override
        public int getQueueLevel() {
            return 0;
        }
    }

    static final class Scratch {
        private final ServerLevel level;
        private final Map<Long, Structures> captured;
        private final Map<Long, ProtoChunk> chunks = new HashMap<>();
        private final Map<Long, GenerationChunkHolder> holders = new HashMap<>();

        Scratch(ServerLevel level, Map<Long, Structures> captured) {
            this.level = level;
            this.captured = captured;
        }

        /** Created on first read: a region's cache spans 289 positions, most of which stay untouched. */
        ProtoChunk chunk(int x, int z) {
            return this.chunks.computeIfAbsent(ChunkPos.pack(x, z),
                    key -> new ProtoChunk(new ChunkPos(x, z), UpgradeData.EMPTY, this.level, level.palettedContainerFactory(), null));
        }

        private GenerationChunkHolder holder(int x, int z) {
            return this.holders.computeIfAbsent(ChunkPos.pack(x, z), key -> new DetachedHolder(this, x, z));
        }

        /** Per step: WorldGenRegion#getChunk refuses distances >= step.directDependencies().size(). */
        WorldGenRegion region(ChunkStep step, int x, int z) {
            StaticCache2D<GenerationChunkHolder> cache =
                    StaticCache2D.create(x, z, step.directDependencies().size() - 1, this::holder);

            return new WorldGenRegion(this.level, cache, step, chunk(x, z));
        }

        /** Scoped to the region so nothing can reach out and load a real chunk off-thread. */
        StructureManager structures(WorldGenRegion region) {
            return this.level.structureManager().forWorldGenRegion(region);
        }

        /**
         * Freshly generated starts win: a captured start's pieces have their one-shot placement flags
         * already set (DesertPyramidPiece#hasPlacedChest and friends) and would skip their chests.
         * The captured ones stay as a fallback for structures this version no longer generates.
         */
        void mergeCapturedStarts(ProtoChunk chunk, int x, int z) {
            Structures structures = this.captured.get(ChunkPos.pack(x, z));
            if (structures == null) return;

            Map<Structure, StructureStart> starts = new HashMap<>(structures.starts());
            starts.putAll(chunk.getAllStarts());
            chunk.setAllStarts(starts);
        }

        void mergeCapturedReferences(ProtoChunk chunk, int x, int z) {
            Structures structures = this.captured.get(ChunkPos.pack(x, z));
            if (structures == null) return;

            Map<Structure, LongSet> references = new HashMap<>(structures.references());
            references.putAll(chunk.getAllReferences());
            chunk.setAllReferences(references);
        }
    }

    /** Largest chessboard distance at which {@code step} needs a neighbour at {@code status} or later. */
    private static int halo(ChunkStep step, ChunkStatus status) {
        ChunkDependencies dependencies = step.directDependencies();
        for (int distance = dependencies.size() - 1; distance >= 0; distance--) {
            if (dependencies.get(distance).isOrAfter(status)) return distance;
        }

        return 0;
    }

    /**
     * Chunk thread, before {@link #prepare}. Structure starts live in the chunk's bookkeeping rather
     * than in its blocks, so they survive whatever players did to the terrain; an unloaded neighbour
     * simply means a structure starting there will not be replaced.
     */
    static Map<Long, Structures> capture(ServerLevel level, int minX, int minZ, int maxX, int maxZ) {
        // A start can sit up to MAX_STRUCTURE_DISTANCE away, plus the rings we generate references for.
        int radius = ChunkStatus.MAX_STRUCTURE_DISTANCE + 2;
        Map<Long, Structures> captured = new HashMap<>();

        for (int x = minX - radius; x <= maxX + radius; x++) {
            for (int z = minZ - radius; z <= maxZ + radius; z++) {
                LevelChunk live = level.getChunkIfLoaded(x, z);
                if (live == null) continue;

                Map<Structure, StructureStart> starts = live.getAllStarts();
                Map<Structure, LongSet> references = live.getAllReferences();
                if (starts.isEmpty() && references.isEmpty()) continue;

                captured.put(ChunkPos.pack(x, z), new Structures(new HashMap<>(starts), new HashMap<>(references)));
            }
        }

        return captured;
    }

    /** Off-thread. Vanilla runs these same calls on its worldgen executor. */
    static Scratch prepare(ServerLevel level, int minX, int minZ, int maxX, int maxZ, int margin, Map<Long, Structures> captured) {
        ChunkPyramid pyramid = ChunkPyramid.GENERATION_PYRAMID;
        ChunkStep referencesStep = pyramid.getStepTo(ChunkStatus.STRUCTURE_REFERENCES);
        ChunkStep noiseBiomesStep = pyramid.getStepTo(ChunkStatus.NOISE_BIOMES);
        ChunkStep biomesStep = pyramid.getStepTo(ChunkStatus.BIOMES);
        ChunkStep terrainStep = pyramid.getStepTo(ChunkStatus.TERRAIN);
        ChunkStep featuresStep = pyramid.getStepTo(ChunkStatus.FEATURES);

        // Walk the pyramid backwards. Do NOT use directDependencies().size() - 1: that is the
        // structure search radius (8) for every step, which over-generates and still fails at the
        // edges with "Requested chunk unavailable during world generation".
        int terrainRadius = margin + halo(featuresStep, ChunkStatus.TERRAIN);
        int biomesRadius = terrainRadius + halo(terrainStep, ChunkStatus.BIOMES);
        int noiseBiomesRadius = biomesRadius + halo(biomesStep, ChunkStatus.NOISE_BIOMES);
        int referencesRadius = noiseBiomesRadius + halo(noiseBiomesStep, ChunkStatus.STRUCTURE_REFERENCES);
        int startsRadius = referencesRadius + halo(referencesStep, ChunkStatus.STRUCTURE_STARTS);

        ChunkGenerator generator = level.getChunkSource().getGenerator();
        RandomState randomState = level.getChunkSource().randomState();
        Scratch scratch = new Scratch(level, captured);

        for (int x = minX - startsRadius; x <= maxX + startsRadius; x++) {
            for (int z = minZ - startsRadius; z <= maxZ + startsRadius; z++) {
                ProtoChunk chunk = scratch.chunk(x, z);

                generator.createStructures(level.registryAccess(), level.getChunkSource().getGeneratorState(),
                        level.structureManager(), chunk, level.getServer().getStructureTemplateManager(), level.dimension()).join();
                scratch.mergeCapturedStarts(chunk, x, z);
                chunk.setPersistedStatus(ChunkStatus.STRUCTURE_STARTS);
            }
        }

        for (int x = minX - referencesRadius; x <= maxX + referencesRadius; x++) {
            for (int z = minZ - referencesRadius; z <= maxZ + referencesRadius; z++) {
                ProtoChunk chunk = scratch.chunk(x, z);
                WorldGenRegion region = scratch.region(referencesStep, x, z);

                generator.createReferences(region, scratch.structures(region), chunk);
                scratch.mergeCapturedReferences(chunk, x, z);
                chunk.setPersistedStatus(ChunkStatus.STRUCTURE_REFERENCES);
            }
        }

        for (int x = minX - noiseBiomesRadius; x <= maxX + noiseBiomesRadius; x++) {
            for (int z = minZ - noiseBiomesRadius; z <= maxZ + noiseBiomesRadius; z++) {
                ProtoChunk chunk = scratch.chunk(x, z);

                generator.createNoiseBiomes(randomState, Blender.empty(), chunk, level.palettedContainerFactory()).join();
                chunk.setPersistedStatus(ChunkStatus.NOISE_BIOMES);
            }
        }

        NoiseBiomeResolver noiseBiomes = (quartX, quartY, quartZ) -> scratch
                .chunk(QuartPos.toSection(quartX), QuartPos.toSection(quartZ))
                .getNoiseBiomeChunk()
                .getNoiseBiome(quartX, quartY, quartZ);

        for (int x = minX - biomesRadius; x <= maxX + biomesRadius; x++) {
            for (int z = minZ - biomesRadius; z <= maxZ + biomesRadius; z++) {
                ProtoChunk chunk = scratch.chunk(x, z);

                generator.createBiomes(noiseBiomes, randomState, chunk).join();
                chunk.setPersistedStatus(ChunkStatus.BIOMES);
            }
        }

        for (int x = minX - terrainRadius; x <= maxX + terrainRadius; x++) {
            for (int z = minZ - terrainRadius; z <= maxZ + terrainRadius; z++) {
                ProtoChunk chunk = scratch.chunk(x, z);
                WorldGenRegion region = scratch.region(terrainStep, x, z);

                generator.buildTerrain(chunk, Blender.empty(), randomState, scratch.structures(region),
                        region, chunk.collectBiomesInPalette(new HashSet<>())).join();
                Heightmap.primeHeightmaps(chunk, ChunkStatus.FINAL_HEIGHTMAPS);
                Heightmap.copyHeightmap(chunk, Heightmap.Types.WORLD_SURFACE, Heightmap.Types.WORLD_SURFACE_WG);
                Heightmap.copyHeightmap(chunk, Heightmap.Types.OCEAN_FLOOR, Heightmap.Types.OCEAN_FLOOR_WG);
                chunk.setPersistedStatus(ChunkStatus.TERRAIN);
            }
        }

        for (int x = minX - margin; x <= maxX + margin; x++) {
            for (int z = minZ - margin; z <= maxZ + margin; z++) {
                WorldGenRegion region = scratch.region(featuresStep, x, z);

                generator.applyBiomeDecoration(region, scratch.chunk(x, z), scratch.structures(region));
            }
        }

        return scratch;
    }

    /** Chunk thread. {@code blockEntityLoader} is the handler's own loadTileEntity. */
    static void apply(ServerLevel level, int chunkX, int chunkZ, ProtoChunk generated, BiConsumer<BlockPos, String> blockEntityLoader,
                      boolean regenerateEntities, boolean updateStructures) {
        LevelChunk live = level.getChunkIfLoaded(chunkX, chunkZ);
        if (live == null)
            throw new IllegalStateException("Chunk %d,%d unloaded before its regeneration could be applied.".formatted(chunkX, chunkZ));

        int baseX = chunkX << 4;
        int baseZ = chunkZ << 4;
        int minY = level.getMinY();
        int maxY = minY + level.getHeight();

        // ponytail: block-by-block diff, letting setBlock do lighting, block entities and client
        // updates. Ceiling: ~98k setBlock calls on a fully rewritten chunk. Upgrade path is swapping
        // the LevelChunkSection arrays and sending one ClientboundLevelChunkWithLightPacket.
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int y = minY; y < maxY; y++) {
            for (int x = 0; x < 16; x++) {
                for (int z = 0; z < 16; z++) {
                    pos.set(baseX + x, y, baseZ + z);

                    BlockState next = generated.getBlockState(pos);
                    if (next == live.getBlockState(pos)) continue;

                    level.setBlock(pos, next, Block.UPDATE_ALL);
                }
            }
        }

        live.fillBiomes(generated);
        if (updateStructures) {
            live.setAllStarts(generated.getAllStarts());
            live.setAllReferences(generated.getAllReferences());
        }
        live.markUnsaved();
        level.getChunkSource().chunkMap.resendBiomesForChunks(List.of(live));

        // setBlock only makes bare block entities, so push the generated NBT in for the LootTable tag.
        Set<BlockPos> blockEntities = new HashSet<>(generated.getBlockEntities().keySet());
        blockEntities.addAll(generated.getBlockEntityNbts().keySet());

        for (BlockPos blockEntityPos : blockEntities) {
            if (level.getBlockEntity(blockEntityPos) == null) continue;

            CompoundTag nbt = generated.getBlockEntityNbtForSaving(blockEntityPos, level.registryAccess());
            if (nbt != null) blockEntityLoader.accept(blockEntityPos, nbt.toString());
        }

        if (regenerateEntities) spawnGeneratedEntities(level, generated);
    }

    private static void spawnGeneratedEntities(ServerLevel level, ProtoChunk generated) {
        for (CompoundTag entityNbt : generated.getEntities()) {
            Entity entity = EntityType.loadEntityRecursive(entityNbt, level,
                    new EntitySpawnRequest(EntitySpawnReason.LOAD, false), loaded -> loaded);
            if (entity != null) {
                if (isElytraItemFrame(entity)) continue;
                removeUnmovedGeneratedEntities(level, entity);
                level.tryAddFreshEntityWithPassengers(entity);
            }
        }
    }

    private static void removeUnmovedGeneratedEntities(ServerLevel level, Entity generated) {
        level.getEntities((Entity) null, generated.getBoundingBox().inflate(0.001D), entity ->
                        entity.getType() == generated.getType()
                                && entity.position().distanceToSqr(generated.position()) < 0.000001D)
                .forEach(entity -> entity.getBukkitEntity().remove());
    }

    private static boolean isElytraItemFrame(Entity entity) {
        return entity.getBukkitEntity() instanceof org.bukkit.entity.ItemFrame itemFrame
                && itemFrame.getItem().getType() == org.bukkit.Material.ELYTRA;
    }
}
