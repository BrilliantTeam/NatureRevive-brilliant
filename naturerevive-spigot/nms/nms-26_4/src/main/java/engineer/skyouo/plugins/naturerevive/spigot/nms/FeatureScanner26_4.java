package engineer.skyouo.plugins.naturerevive.spigot.nms;

import engineer.skyouo.plugins.naturerevive.common.IFeatureScanner;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.core.Registry;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.NoiseBiomeResolver;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.biome.MultiNoiseBiomeSource;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.UpgradeData;
import net.minecraft.world.level.levelgen.densityfunction.SamplerContext;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.placement.StructurePlacement;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;
import java.util.regex.Pattern;

final class FeatureScanner26_4 implements IFeatureScanner {
    private final ServerLevel level;
    private final List<String> targets = new ArrayList<>();
    private final List<String> unmatched = new ArrayList<>();
    private final Map<String, Integer> biomeIds = new HashMap<>();
    private final Map<String, Integer> structureIds = new HashMap<>();
    private final Map<Biome, Integer> biomeIndex = new IdentityHashMap<>();
    private final Map<Structure, Integer> structureIndex = new IdentityHashMap<>();
    private final List<StructurePlacement> placements;
    private final ChunkGeneratorStructureState structureState;
    private final BiomeSource biomes;
    private final NoiseBiomeResolver resolver;
    private final Climate.Sampler sampler;
    private final int minQuartY;
    private final int maxQuartY;
    private final int[] border;
    private final double depthSlope;

    FeatureScanner26_4(ServerLevel level, List<String> biomePatterns, List<String> structurePatterns) {
        this.level = level;

        Registry<Biome> biomeRegistry = level.registryAccess().lookupOrThrow(Registries.BIOME);
        resolve(biomePatterns, biomeRegistry, Registries.BIOME, (id, holder) -> {
            int index = index(biomeIds, "biome", id);
            if (index >= 0) biomeIndex.put(holder.value(), index);
        });

        Registry<Structure> structureRegistry = level.registryAccess().lookupOrThrow(Registries.STRUCTURE);
        List<Holder<Structure>> structureHolders = new ArrayList<>();
        resolve(structurePatterns, structureRegistry, Registries.STRUCTURE, (id, holder) -> {
            int index = index(structureIds, "structure", id);
            if (index < 0) return;
            structureIndex.put(holder.value(), index);
            structureHolders.add(holder);
        });

        this.structureState = level.getChunkSource().getGeneratorState();
        Set<StructurePlacement> placementSet = new LinkedHashSet<>();
        for (Holder<Structure> holder : structureHolders) {
            placementSet.addAll(structureState.getPlacementsForStructure(holder));
        }
        this.placements = List.copyOf(placementSet);

        this.biomes = level.getChunkSource().getGenerator().getBiomeSource();
        this.resolver = biomes.createUncachedResolver(level.getChunkSource().randomState());
        this.sampler = level.getChunkSource().randomState().createClimateSampler(SamplerContext.EMPTY_UNCACHED);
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
        this.depthSlope = biomeIndex.isEmpty() ? Double.NaN : depthSlope();
    }

    private int index(Map<String, Integer> ids, String kind, String id) {
        Integer existing = ids.get(id);
        if (existing != null) return existing;

        targets.add(kind + ":" + id);
        int index = targets.size() - 1;
        if (index >= MAX_TARGETS) return -1;

        ids.put(id, index);
        return index;
    }

    private <T> void resolve(List<String> patterns, Registry<T> registry, ResourceKey<? extends Registry<T>> registryKey,
                             java.util.function.BiConsumer<String, Holder<T>> sink) {
        for (String pattern : patterns) {
            String raw = pattern == null ? "" : pattern.trim().toLowerCase(Locale.ROOT);
            if (raw.isEmpty()) continue;

            boolean tag = raw.startsWith("#");
            String body = tag ? raw.substring(1) : raw;
            if (!body.contains(":")) body = "minecraft:" + body;

            boolean[] matched = {false};
            Consumer<Holder<T>> add = holder -> holder.unwrapKey().ifPresent(key -> {
                matched[0] = true;
                sink.accept(key.identifier().toString(), holder);
            });

            if (tag) {
                Identifier id = Identifier.tryParse(body);
                if (id != null) registry.getTagOrEmpty(TagKey.create(registryKey, id)).forEach(add);
            } else if (body.contains("*")) {
                Pattern glob = Pattern.compile(("\\Q" + body + "\\E").replace("*", "\\E.*\\Q"));
                registry.listElements()
                        .filter(entry -> glob.matcher(entry.key().identifier().toString()).matches())
                        .forEach(add::accept);
            } else {
                Identifier id = Identifier.tryParse(body);
                if (id != null) registry.get(id).ifPresent(add::accept);
            }

            if (!matched[0]) unmatched.add(pattern);
        }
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
                Climate.TargetPoint base = Double.isNaN(depthSlope) ? null : sampler.sample(quartX + dx, minQuartY, quartZ + dz);

                for (int quartY = minQuartY; quartY <= maxQuartY; quartY += 4) {
                    Holder<Biome> biome = base == null
                            ? resolver.getNoiseBiome(quartX + dx, quartY, quartZ + dz)
                            : ((MultiNoiseBiomeSource) biomes).getNoiseBiome(atDepth(base, depthSlope, quartY - minQuartY));
                    Integer index = biomeIndex.get(biome.value());
                    if (index != null) found |= 1L << index;
                }
            }
        }

        return found;
    }

    private boolean isStructureChunk(int chunkX, int chunkZ) {
        for (StructurePlacement placement : placements) {
            if (placement.isStructureChunk(structureState, chunkX, chunkZ,
                    placement instanceof ChunkGeneratorStructureState.KeyedRandomSpreadStructurePlacement keyed ? keyed.key : null)) {
                return true;
            }
        }

        return false;
    }

    private void structureTargets(int chunkX, int chunkZ, HitSink sink) {
        ProtoChunk chunk = new ProtoChunk(new ChunkPos(chunkX, chunkZ), UpgradeData.EMPTY, level,
                level.palettedContainerFactory(), null);
        level.getChunkSource().getGenerator().createStructures(level.registryAccess(), structureState,
                level.structureManager(), chunk, level.getServer().getStructureTemplateManager(), level.dimension());

        for (Map.Entry<Structure, StructureStart> entry : chunk.getAllStarts().entrySet()) {
            Integer index = structureIndex.get(entry.getKey());
            if (index == null) continue;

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
                        Integer index = biomeIndex.get(live.getBiome(QuartPos.toBlock(quartX + dx), QuartPos.toBlock(quartY), QuartPos.toBlock(quartZ + dz)).value());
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
        return InPlaceRegeneration26_4.capture(level, box[0], box[1], box[2], box[3]);
    }

    @Override
    @SuppressWarnings("unchecked")
    public Map<Long, Object> prepareArea(long[] chunks, Object captured) {
        int[] box = box(chunks);
        InPlaceRegeneration26_4.Scratch scratch = InPlaceRegeneration26_4.prepare(level, box[0], box[1], box[2], box[3], 1,
                (Map<Long, InPlaceRegeneration26_4.Structures>) captured);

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

    private static Climate.TargetPoint atDepth(Climate.TargetPoint base, double depthSlope, int quartsAbove) {
        return new Climate.TargetPoint(base.temperature(), base.humidity(), base.continentalness(), base.erosion(),
                base.depth() + Math.round(depthSlope * quartsAbove), base.weirdness());
    }

    private double depthSlope() {
        if (!(biomes instanceof MultiNoiseBiomeSource) || maxQuartY <= minQuartY) return Double.NaN;

        ThreadLocalRandom random = ThreadLocalRandom.current();
        int minX = border[0], minZ = border[1], maxX = border[2], maxZ = border[3];
        int originX = QuartPos.fromSection(random.nextInt(minX, maxX + 1));
        int originZ = QuartPos.fromSection(random.nextInt(minZ, maxZ + 1));
        double slope = (double) (sampler.sample(originX, maxQuartY, originZ).depth()
                - sampler.sample(originX, minQuartY, originZ).depth()) / (maxQuartY - minQuartY);

        for (int i = 0; i < 256; i++) {
            int quartX = QuartPos.fromSection(random.nextInt(minX, maxX + 1)) + random.nextInt(4);
            int quartZ = QuartPos.fromSection(random.nextInt(minZ, maxZ + 1)) + random.nextInt(4);
            Climate.TargetPoint base = sampler.sample(quartX, minQuartY, quartZ);

            for (int quartY = minQuartY; quartY <= maxQuartY; quartY++) {
                Climate.TargetPoint actual = sampler.sample(quartX, quartY, quartZ);
                Climate.TargetPoint predicted = atDepth(base, slope, quartY - minQuartY);
                if (Math.abs(actual.depth() - predicted.depth()) > 1
                        || !actual.equals(new Climate.TargetPoint(predicted.temperature(), predicted.humidity(),
                        predicted.continentalness(), predicted.erosion(), actual.depth(), predicted.weirdness()))) {
                    return Double.NaN;
                }
            }
        }

        return slope;
    }
}
