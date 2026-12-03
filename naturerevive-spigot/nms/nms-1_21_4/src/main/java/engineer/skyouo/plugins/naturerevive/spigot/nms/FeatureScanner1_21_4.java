package engineer.skyouo.plugins.naturerevive.spigot.nms;

import engineer.skyouo.plugins.naturerevive.common.IFeatureScanner;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.core.Registry;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.UpgradeData;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.placement.StructurePlacement;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

final class FeatureScanner1_21_4 implements IFeatureScanner {
    private record Placement(StructurePlacement placement, ResourceKey<StructureSet> key) {
    }

    private final ServerLevel level;
    private final List<String> targets = new ArrayList<>();
    private final List<String> unmatched = new ArrayList<>();
    private final Map<Biome, Integer> biomeIndex = new IdentityHashMap<>();
    private final Map<Structure, Integer> structureIndex = new IdentityHashMap<>();
    private final List<Placement> placements = new ArrayList<>();
    private final ChunkGeneratorStructureState structureState;
    private final BiomeSource biomes;
    private final Climate.Sampler sampler;
    private final int minQuartY;
    private final int maxQuartY;
    private final int[] border;

    FeatureScanner1_21_4(ServerLevel level, List<String> biomePatterns, List<String> structurePatterns) {
        this.level = level;

        resolve(biomePatterns, level.registryAccess().lookupOrThrow(Registries.BIOME), Registries.BIOME, "biome", biomeIndex);
        resolve(structurePatterns, level.registryAccess().lookupOrThrow(Registries.STRUCTURE), Registries.STRUCTURE, "structure", structureIndex);

        this.structureState = level.getChunkSource().getGeneratorState();
        for (Holder<StructureSet> set : structureState.possibleStructureSets()) {
            for (StructureSet.StructureSelectionEntry entry : set.value().structures()) {
                if (!structureIndex.containsKey(entry.structure().value())) continue;
                placements.add(new Placement(set.value().placement(), set.unwrapKey().orElse(null)));
                break;
            }
        }

        this.biomes = level.getChunkSource().getGenerator().getBiomeSource();
        this.sampler = level.getChunkSource().randomState().sampler();
        this.minQuartY = QuartPos.fromBlock(level.getMinY());
        this.maxQuartY = QuartPos.fromBlock(level.getMinY() + level.getHeight() - 1);

        WorldBorder worldBorder = level.getWorldBorder();
        int limit = level.getServer().getAbsoluteMaxWorldSize();
        this.border = new int[]{
                SectionPos.blockToSectionCoord(Mth.floor(Math.max(worldBorder.getMinX(), -limit))),
                SectionPos.blockToSectionCoord(Mth.floor(Math.max(worldBorder.getMinZ(), -limit))),
                SectionPos.blockToSectionCoord(Mth.floor(Math.min(worldBorder.getMaxX(), limit))),
                SectionPos.blockToSectionCoord(Mth.floor(Math.min(worldBorder.getMaxZ(), limit)))
        };
    }

    private <T> void resolve(List<String> patterns, Registry<T> registry, ResourceKey<? extends Registry<T>> registryKey,
                             String kind, Map<T, Integer> index) {
        for (String pattern : patterns) {
            String raw = pattern == null ? "" : pattern.trim().toLowerCase(Locale.ROOT);
            if (raw.isEmpty()) continue;

            boolean tag = raw.startsWith("#");
            String body = tag ? raw.substring(1) : raw;
            if (!body.contains(":")) body = "minecraft:" + body;

            boolean matched = false;
            if (tag) {
                ResourceLocation id = ResourceLocation.tryParse(body);
                if (id != null) {
                    for (Holder<T> holder : registry.getTagOrEmpty(TagKey.create(registryKey, id)))
                        matched |= add(kind, registry.getKey(holder.value()), holder.value(), index);
                }
            } else {
                Pattern glob = Pattern.compile(("\\Q" + body + "\\E").replace("*", "\\E.*\\Q"));
                for (Map.Entry<ResourceKey<T>, T> entry : registry.entrySet()) {
                    if (glob.matcher(entry.getKey().location().toString()).matches())
                        matched |= add(kind, entry.getKey().location(), entry.getValue(), index);
                }
            }

            if (!matched) unmatched.add(pattern);
        }
    }

    private <T> boolean add(String kind, Object id, T value, Map<T, Integer> index) {
        if (id == null) return false;
        if (index.containsKey(value)) return true;

        targets.add(kind + ":" + id);
        int position = targets.size() - 1;
        if (position < MAX_TARGETS) index.put(value, position);
        return true;
    }

    @Override
    public List<String> targets() {
        return targets;
    }

    @Override
    public List<String> unmatchedPatterns() {
        return unmatched;
    }

    @Override
    public int[] borderChunks() {
        return border.clone();
    }

    @Override
    public void scanColumn(int chunkX, int minChunkZ, int maxChunkZ, HitSink sink) {
        for (int chunkZ = minChunkZ; chunkZ <= maxChunkZ; chunkZ++) {
            if (!biomeIndex.isEmpty()) {
                long found = biomeTargets(chunkX, chunkZ);
                if (found != 0) sink.accept(chunkX, chunkZ, found);
            }

            if (!placements.isEmpty() && isStructureChunk(chunkX, chunkZ)) structureTargets(chunkX, chunkZ, sink);
        }
    }

    private long biomeTargets(int chunkX, int chunkZ) {
        int quartX = QuartPos.fromSection(chunkX);
        int quartZ = QuartPos.fromSection(chunkZ);
        long found = 0;

        for (int dx = 0; dx < 4; dx += 2) {
            for (int dz = 0; dz < 4; dz += 2) {
                for (int quartY = minQuartY; quartY <= maxQuartY; quartY += 4) {
                    Integer index = biomeIndex.get(biomes.getNoiseBiome(quartX + dx, quartY, quartZ + dz, sampler).value());
                    if (index != null) found |= 1L << index;
                }
            }
        }

        return found;
    }

    private boolean isStructureChunk(int chunkX, int chunkZ) {
        for (Placement placement : placements) {
            if (placement.placement().isStructureChunk(structureState, chunkX, chunkZ, placement.key())) return true;
        }

        return false;
    }

    private void structureTargets(int chunkX, int chunkZ, HitSink sink) {
        ProtoChunk chunk = new ProtoChunk(new ChunkPos(chunkX, chunkZ), UpgradeData.EMPTY, level, level.registryAccess().lookupOrThrow(Registries.BIOME), null);
        level.getChunkSource().getGenerator().createStructures(level.registryAccess(), structureState, level.structureManager(), chunk, level.getServer().getStructureManager(), level.dimension());

        for (Map.Entry<Structure, StructureStart> entry : chunk.getAllStarts().entrySet()) {
            Integer index = structureIndex.get(entry.getKey());
            if (index == null || !entry.getValue().isValid()) continue;

            BoundingBox box = entry.getValue().getBoundingBox();
            for (int x = SectionPos.blockToSectionCoord(box.minX()); x <= SectionPos.blockToSectionCoord(box.maxX()); x++) {
                for (int z = SectionPos.blockToSectionCoord(box.minZ()); z <= SectionPos.blockToSectionCoord(box.maxZ()); z++) {
                    sink.accept(x, z, 1L << index);
                }
            }
        }
    }

    @Override
    public Long presentTargets(int chunkX, int chunkZ) {
        LevelChunk live = level.getChunkIfLoaded(chunkX, chunkZ);
        if (live == null) return null;

        long found = 0;
        for (Structure structure : live.getAllStarts().keySet()) found |= structureBit(structure);
        for (Structure structure : live.getAllReferences().keySet()) found |= structureBit(structure);

        if (!biomeIndex.isEmpty()) {
            int quartX = QuartPos.fromSection(chunkX);
            int quartZ = QuartPos.fromSection(chunkZ);
            for (int dx = 0; dx < 4; dx += 2) {
                for (int dz = 0; dz < 4; dz += 2) {
                    for (int quartY = minQuartY; quartY <= maxQuartY; quartY += 4) {
                        Integer index = biomeIndex.get(live.getNoiseBiome(quartX + dx, quartY, quartZ + dz).value());
                        if (index != null) found |= 1L << index;
                    }
                }
            }
        }

        return found;
    }

    private long structureBit(Structure structure) {
        Integer index = structureIndex.get(structure);
        return index == null ? 0L : 1L << index;
    }

    @Override
    public boolean supportsAreaPreparation() {
        return true;
    }

    @Override
    public Object captureArea(long[] chunks) {
        int[] box = box(chunks);
        return InPlaceRegeneration1_21_4.capture(level, box[0], box[1], box[2], box[3]);
    }

    @Override
    @SuppressWarnings("unchecked")
    public Map<Long, Object> prepareArea(long[] chunks, Object captured) {
        int[] box = box(chunks);
        InPlaceRegeneration1_21_4.Scratch scratch = InPlaceRegeneration1_21_4.prepare(level, box[0], box[1], box[2], box[3], 1,
                (Map<Long, InPlaceRegeneration1_21_4.Structures>) captured);

        Map<Long, Object> prepared = new HashMap<>();
        for (long key : chunks) prepared.put(key, scratch.chunk(IFeatureScanner.x(key), IFeatureScanner.z(key)));
        return prepared;
    }

    private static int[] box(long[] chunks) {
        int minX = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        for (long key : chunks) {
            minX = Math.min(minX, IFeatureScanner.x(key));
            maxX = Math.max(maxX, IFeatureScanner.x(key));
            minZ = Math.min(minZ, IFeatureScanner.z(key));
            maxZ = Math.max(maxZ, IFeatureScanner.z(key));
        }
        return new int[]{minX, minZ, maxX, maxZ};
    }
}
