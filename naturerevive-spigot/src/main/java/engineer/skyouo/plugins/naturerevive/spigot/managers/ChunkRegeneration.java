package engineer.skyouo.plugins.naturerevive.spigot.managers;

import engineer.skyouo.plugins.naturerevive.spigot.NatureReviveComponentLogger;
import engineer.skyouo.plugins.naturerevive.spigot.lang.Lang;
import engineer.skyouo.plugins.naturerevive.spigot.constants.OreBlocksCompat;
import engineer.skyouo.plugins.naturerevive.spigot.events.ChunkRegenEvent;
import engineer.skyouo.plugins.naturerevive.spigot.integration.ExecutableBlocksIntegration;
import engineer.skyouo.plugins.naturerevive.spigot.integration.IntegrationUtil;
import engineer.skyouo.plugins.naturerevive.spigot.integration.engine.IEngineIntegration;
import engineer.skyouo.plugins.naturerevive.spigot.integration.land.ILandPluginIntegration;
import engineer.skyouo.plugins.naturerevive.spigot.listeners.ObfuscateLootListener;
import engineer.skyouo.plugins.naturerevive.spigot.managers.features.ElytraRegeneration;
import engineer.skyouo.plugins.naturerevive.spigot.managers.features.StructureRegeneration;
import engineer.skyouo.plugins.naturerevive.spigot.structs.BlockDataChangeWithPos;
import engineer.skyouo.plugins.naturerevive.spigot.structs.BukkitPositionInfo;
import engineer.skyouo.plugins.naturerevive.spigot.structs.NbtWithPos;
import engineer.skyouo.plugins.naturerevive.spigot.util.ScheduleUtil;
import engineer.skyouo.plugins.naturerevive.spigot.util.Util;
import org.bukkit.*;
import org.bukkit.block.Biome;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.data.BlockData;

import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;

import static engineer.skyouo.plugins.naturerevive.spigot.NatureRevivePlugin.*;

public class ChunkRegeneration {
    private static int radius = 2;

    private static final int MAX_LOGGING_QUEUE  = 50_000;

    private static final int MAX_GENERATED_CACHE_PER_WORLD = 65_536;
    private static final Map<String, Set<Long>> generatedChunkCache = new ConcurrentHashMap<>();

    private static final Map<String, Integer> heldTickets = new ConcurrentHashMap<>();

    private static final Map<String, Predicate<Location>> pendingPreserved = new ConcurrentHashMap<>();
    private static final ThreadLocal<Predicate<Location>> applyingPreserved = new ThreadLocal<>();

    public static void beginApply(Chunk chunk) {
        applyingPreserved.set(pendingPreserved.remove(chunk.getWorld().getName() + ":" + chunk.getX() + ":" + chunk.getZ()));
    }

    public static void endApply() {
        applyingPreserved.remove();
    }

    public static boolean isDuplicateDrop(Location location) {
        Predicate<Location> preserved = applyingPreserved.get();
        return preserved != null && preserved.test(location);
    }

    public static void holdTicket(World world, int chunkX, int chunkZ) {
        heldTickets.compute(world.getName() + ":" + chunkX + ":" + chunkZ, (key, count) -> {
            if (count != null) return count + 1;
            world.addPluginChunkTicket(chunkX, chunkZ, instance);
            return 1;
        });
    }

    public static void dropTicket(World world, int chunkX, int chunkZ) {
        heldTickets.computeIfPresent(world.getName() + ":" + chunkX + ":" + chunkZ, (key, count) -> {
            if (count > 1) return count - 1;
            world.removePluginChunkTicket(chunkX, chunkZ, instance);
            return null;
        });
    }

    private static void releaseTicket(World world, int chunkX, int chunkZ) {
        if (!heldTickets.containsKey(world.getName() + ":" + chunkX + ":" + chunkZ))
            world.removePluginChunkTicket(chunkX, chunkZ, instance);
    }

    private static boolean isChunkGeneratedCached(Set<Long> known, World world, int chunkX, int chunkZ) {
        long key = Chunk.getChunkKey(chunkX, chunkZ);

        if (known.contains(key)) return true;
        if (!nmsWrapper.isChunkGenerated(world, chunkX, chunkZ)) return false;

        if (known.size() >= MAX_GENERATED_CACHE_PER_WORLD) known.clear();
        known.add(key);
        return true;
    }

    public static boolean enqueue(BukkitPositionInfo bukkitPositionInfo) {
        if (!regenInFlight.add(bukkitPositionInfo.getChunkKey()))
            return false;

        queue.add(bukkitPositionInfo);
        return true;
    }

    public static final long RETRY_BACKOFF_MS = 5 * 60 * 1000L;

    public static void completeRegen(String worldName, int chunkX, int chunkZ) {
        if (databaseConfig != null) {
            try {
                BukkitPositionInfo positionInfo = new BukkitPositionInfo(worldName, chunkX, chunkZ, 0);
                if (databaseConfig.get(positionInfo) != null) databaseConfig.unset(positionInfo);
            } catch (Exception ignored) {
            }
        }

        regenInFlight.remove(worldName + ":" + chunkX + ":" + chunkZ);
    }

    public static void retryLater(String worldName, int chunkX, int chunkZ) {
        pendingPreserved.remove(worldName + ":" + chunkX + ":" + chunkZ);
        regenInFlight.remove(worldName + ":" + chunkX + ":" + chunkZ);

        if (databaseConfig == null) return;

        BukkitPositionInfo retry = new BukkitPositionInfo(worldName, chunkX, chunkZ,
                System.currentTimeMillis() + RETRY_BACKOFF_MS);

        try {
            databaseConfig.set(retry);
            ExpiryIndex.add(retry);
        } catch (Exception ignored) {
        }
    }

    public static void parkUntilRestart(String worldName, int chunkX, int chunkZ) {
        regenInFlight.remove(worldName + ":" + chunkX + ":" + chunkZ);

        NatureReviveComponentLogger.debug("Parked %s:%d:%d (world unloaded or blacklisted): kept in database, left the expiry index until next startup.",
                worldName, chunkX, chunkZ);
    }

    public static void releaseInFlightWithTickets(org.bukkit.World world, int chunkX, int chunkZ) {
        retryLater(world.getName(), chunkX, chunkZ);
        ScheduleUtil.GLOBAL.runTask(instance, () -> {
            for (int x = -radius; x < (radius + 1); x++) {
                for (int z = -radius; z < (radius + 1); z++) {
                    releaseTicket(world, chunkX + x, chunkZ + z);
                }
            }
        });
    }

    public static void regenerateChunk(BukkitPositionInfo bukkitPositionInfo) {
        regenerateChunk(bukkitPositionInfo, IntegrationUtil.getRegenEngine(), false);
    }

    public static void regenerateChunk(BukkitPositionInfo bukkitPositionInfo, IEngineIntegration engine) {
        regenerateChunk(bukkitPositionInfo, engine, false);
    }

    public static boolean regenerateChunk(BukkitPositionInfo bukkitPositionInfo, IEngineIntegration engine, boolean bypassClaimCheck) {
        Location location = bukkitPositionInfo.getLocation();

        List<NbtWithPos> nbtWithPos = new ArrayList<>();

        World world = location.getWorld();

        if (world == null) {
            completeRegen(bukkitPositionInfo.getWorldName(), bukkitPositionInfo.getX(), bukkitPositionInfo.getZ());
            return false;
        }

        // Thanks to xuan
        int centerX = location.getBlockX() >> 4;
        int centerZ = location.getBlockZ() >> 4;

        Set<Long> generated = generatedChunkCache.computeIfAbsent(world.getName(), k -> ConcurrentHashMap.newKeySet());

        if (!isChunkGeneratedCached(generated, world, centerX, centerZ)) {
            completeRegen(world.getName(), centerX, centerZ);
            return false;
        }

        for (int x = -radius; x < (radius + 1); x++) {
            for (int z = -radius; z < (radius + 1); z++) {
                if (isChunkGeneratedCached(generated, world, centerX + x, centerZ + z))
                    world.addPluginChunkTicket(centerX + x, centerZ + z, instance);
            }
        }

        Chunk chunk = location.getChunk();

        boolean checkBiomes = !readonlyConfig.ignoredBiomes.isEmpty();
        ChunkSnapshot oldChunkSnapshot = chunk.getChunkSnapshot(checkBiomes, checkBiomes, false);

        if (checkBiomes) {
            for (int x = 0; x < 16; x++) {
                for (int z = 0; z < 16; z++) {
                    for (int y = nmsWrapper.getWorldMinHeight(chunk.getWorld()) + 1; y <= oldChunkSnapshot.getHighestBlockYAt(x, z); y++) {
                        Biome biome = oldChunkSnapshot.getBiome(x, y, z);

                        if (readonlyConfig.isIgnoredBiome(biome.getKey())) {
                            for (x = -radius; x < (radius + 1); x++) {
                                for (z = -radius; z < (radius + 1); z++) {
                                    releaseTicket(chunk.getWorld(), chunk.getX() + x, chunk.getZ() + z);
                                }
                            }

                            completeRegen(chunk.getWorld().getName(), chunk.getX(), chunk.getZ());
                            return false;
                        }
                    }
                }
            }
        }

        // todo: make this asynchronous.
        List<ILandPluginIntegration> integrations = IntegrationUtil.getLandIntegrations();

        if (!bypassClaimCheck) {
            for (ILandPluginIntegration integration : integrations) {
                if (!integration.checkHasLand(chunk)) continue;

                for (BlockState blockState : chunk.getTileEntities()) {
                    if (integration.
                            isInLand(new Location(location.getWorld(), blockState.getX(), blockState.getY(), blockState.getZ()))) {
                        String nbt = nmsWrapper.getNbtAsString(chunk.getWorld(), blockState);

                        nbtWithPos.add(new NbtWithPos(nbt, chunk.getWorld(), blockState.getX(), blockState.getY(), blockState.getZ()));
                    }
                }
            }
        }

        for (BlockState blockState : chunk.getTileEntities()) {
            if (blockState.getType() == Material.END_GATEWAY) {
                nbtWithPos.add(new NbtWithPos(nmsWrapper.getNbtAsString(chunk.getWorld(), blockState), chunk.getWorld(), blockState.getX(), blockState.getY(), blockState.getZ()));
            }
        }

        ExecutableBlocksIntegration.clear(chunk, loc -> !bypassClaimCheck && integrations.stream().anyMatch(i -> i.isInLand(loc)));

        if (!bypassClaimCheck && !integrations.isEmpty())
            pendingPreserved.put(world.getName() + ":" + centerX + ":" + centerZ, loc ->
                    loc.getBlockX() >> 4 == centerX && loc.getBlockZ() >> 4 == centerZ
                            && integrations.stream().anyMatch(i -> i.isInLand(loc)));

        try {
            engine.regenerateChunk(instance, chunk, () -> {
                regenerateAfterWork(chunk, oldChunkSnapshot, integrations, nbtWithPos, bypassClaimCheck);
            });
        } catch (Exception ex) {
            restorePreserved(chunk, oldChunkSnapshot, integrations, nbtWithPos, bypassClaimCheck);
            retryLater(chunk.getWorld().getName(), chunk.getX(), chunk.getZ());

            NatureReviveComponentLogger.warning(Lang.get("console.chunk-regen-error",
                    chunk.getWorld().getName(), chunk.getX(), chunk.getZ()));
            ex.printStackTrace();
            return false;
        }

        return true;
    }

    private static void regenerateAfterWork(Chunk chunk, ChunkSnapshot oldChunkSnapshot, List<ILandPluginIntegration> integrations, List<NbtWithPos> nbtWithPos, boolean bypassClaimCheck) {
        for (int x = -radius; x < (radius + 1); x++) {
            for (int z = -radius; z < (radius + 1); z++) {
                releaseTicket(chunk.getWorld(), chunk.getX() + x, chunk.getZ() + z);
            }
        }

        completeRegen(chunk.getWorld().getName(), chunk.getX(), chunk.getZ());
        pendingPreserved.remove(chunk.getWorld().getName() + ":" + chunk.getX() + ":" + chunk.getZ());

        if (readonlyConfig.enableOreObfuscation) {
            try {
                ObfuscateLootListener.randomizeChunkOre(chunk);
            } catch (Exception e) {
                e.printStackTrace();
            }
        }

        ChunkSnapshot newChunkSnapshot = chunk.getChunkSnapshot();

        restorePreserved(chunk, oldChunkSnapshot, integrations, nbtWithPos, bypassClaimCheck);

        // We can offload it to other thread if not on folia
        if (!Util.isFolia()) {
            AtomicReference<ChunkSnapshot> oldRef = new AtomicReference<>(oldChunkSnapshot);
            AtomicReference<ChunkSnapshot> newRef = new AtomicReference<>(newChunkSnapshot);
            ScheduleUtil.GLOBAL.runTaskAsynchronously(instance, () -> {
                ChunkSnapshot old = oldRef.getAndSet(null);
                ChunkSnapshot nw  = newRef.getAndSet(null);

                ElytraRegeneration.isEndShip(integrations, chunk, nw);

                if (!IntegrationUtil.getLoggingIntegrations().isEmpty())
                    coreProtectAPILogging(chunk, old);
            });
        } else {
            ElytraRegeneration.isEndShip(integrations, chunk, newChunkSnapshot);

            if (IntegrationUtil.hasValidLoggingIntegration())
                coreProtectAPILogging(chunk, oldChunkSnapshot);
        }

        ScheduleUtil.GLOBAL.runTaskLater(instance, () -> Bukkit.getPluginManager().callEvent(new ChunkRegenEvent(chunk, LocalDateTime.now())), 4L);
    }

    private static void restorePreserved(Chunk chunk, ChunkSnapshot oldChunkSnapshot, List<ILandPluginIntegration> integrations, List<NbtWithPos> nbtWithPos, boolean bypassClaimCheck) {
        StructureRegeneration.savingMovableStructure(chunk, oldChunkSnapshot);

        if (!integrations.isEmpty() && !bypassClaimCheck)
            landOldStateRevert(integrations, chunk, oldChunkSnapshot);

        restoreTileEntities(chunk, oldChunkSnapshot, nbtWithPos);
    }

    private static void coreProtectAPILogging(Chunk chunk, ChunkSnapshot oldChunkSnapshot) {
        synchronized (blockDataChangeWithPos) {
            // 計算本次可新增的預算，避免 ConcurrentLinkedQueue.size() 在迴圈內被重複呼叫（O(n)）
            int budget = MAX_LOGGING_QUEUE - blockDataChangeWithPos.size();
            if (budget <= 0) {
                NatureReviveComponentLogger.warning("blockDataChangeWithPos 佇列過大，跳過此區塊的日誌記錄 (%s %d %d)",
                        chunk.getWorld().getName(), chunk.getX(), chunk.getZ());
                return;
            }

            int added = 0;
            int minY = nmsWrapper.getWorldMinHeight(chunk.getWorld());
            int maxY = chunk.getWorld().getMaxHeight();
            outer:
            for (int x = 0; x < 16; x++) {
                for (int y = minY; y < maxY; y++) {
                    for (int z = 0; z < 16; z++) {
                        Block newBlock = chunk.getBlock(x, y, z);

                        Material oldBlockType = oldChunkSnapshot.getBlockType(x, y, z);
                        Material newBlockType = newBlock.getType();

                        if (OreBlocksCompat.contains(oldBlockType)) continue;
                        if (oldBlockType.equals(newBlockType)) continue;

                        if (added >= budget) {
                            NatureReviveComponentLogger.warning("blockDataChangeWithPos 佇列預算耗盡，略過剩餘方塊日誌 (%s %d %d)",
                                    chunk.getWorld().getName(), chunk.getX(), chunk.getZ());
                            break outer;
                        }

                        Location location = new Location(chunk.getWorld(), (chunk.getX() << 4) + x, y, (chunk.getZ() << 4) + z);
                        BlockData oldBlockData = oldChunkSnapshot.getBlockData(x, y, z);
                        BlockData newBlockData = newBlock.getBlockData();
                        if (oldBlockType.equals(Material.AIR)) {
                            blockDataChangeWithPos.add(new BlockDataChangeWithPos(location, oldBlockData, newBlockData, BlockDataChangeWithPos.Type.PLACEMENT));
                        } else {
                            blockDataChangeWithPos.add(new BlockDataChangeWithPos(location, oldBlockData, newBlockData,
                                    newBlockType.equals(Material.AIR) ? BlockDataChangeWithPos.Type.REMOVAL : BlockDataChangeWithPos.Type.REPLACE));
                        }
                        added++;
                    }
                }
            }
        }
    }

    private static void landOldStateRevert(List<ILandPluginIntegration> integration, Chunk chunk, ChunkSnapshot oldChunkSnapshot) {
        if (integration.stream().noneMatch(i -> i.checkHasLand(chunk))) return;

        Map<Location, BlockData> preservedBlocks = new HashMap<>();

        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                for (int y = nmsWrapper.getWorldMinHeight(chunk.getWorld()); y < chunk.getWorld().getMaxHeight(); y++) {
                    BlockData block = oldChunkSnapshot.getBlockData(x, y, z);
                    if (chunk.getBlock(x, y, z).getBlockData().equals(block)) continue;

                    Location targetLocation = new Location(chunk.getWorld(), (chunk.getX() << 4) + x, y, (chunk.getZ() << 4) + z);
                    if (integration.stream().anyMatch(i -> i.isInLand(targetLocation)))
                        preservedBlocks.put(targetLocation, block);
                }
            }
        }

        restoreBlocks(preservedBlocks);
    }

    public static void restoreBlocks(Map<Location, BlockData> preservedBlocks) {
        preservedBlocks.forEach((location, block) -> location.getBlock().setBlockData(block, false));
    }

    private static void restoreTileEntities(Chunk chunk, ChunkSnapshot oldChunkSnapshot, List<NbtWithPos> tileEntities) {
        for (NbtWithPos tileEntity : tileEntities) {
            Location location = tileEntity.getLocation();
            int x = location.getBlockX(), y = location.getBlockY(), z = location.getBlockZ();

            if (!location.getBlock().getBlockData().equals(oldChunkSnapshot.getBlockData(x & 15, y, z & 15))) continue;

            try {
                nmsWrapper.loadTileEntity(chunk.getWorld(), x, y, z, tileEntity.getNbt());
            } catch (RuntimeException e) {
                e.printStackTrace();
            }
        }
    }
}
