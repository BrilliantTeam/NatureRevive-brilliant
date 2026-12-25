package engineer.skyouo.plugins.naturerevive.spigot.managers.features;

import engineer.skyouo.plugins.naturerevive.common.IFeatureScanner;
import engineer.skyouo.plugins.naturerevive.spigot.NatureReviveComponentLogger;
import engineer.skyouo.plugins.naturerevive.spigot.config.ReadonlyConfig;
import engineer.skyouo.plugins.naturerevive.spigot.integration.IntegrationUtil;
import engineer.skyouo.plugins.naturerevive.spigot.integration.engine.IEngineIntegration;
import engineer.skyouo.plugins.naturerevive.spigot.integration.engine.InPlaceEngineIntegration;
import engineer.skyouo.plugins.naturerevive.spigot.integration.land.ILandPluginIntegration;
import engineer.skyouo.plugins.naturerevive.spigot.lang.Lang;
import engineer.skyouo.plugins.naturerevive.spigot.managers.ChunkRegeneration;
import engineer.skyouo.plugins.naturerevive.spigot.structs.BukkitPositionInfo;
import engineer.skyouo.plugins.naturerevive.spigot.tasks.WrappedTask;
import engineer.skyouo.plugins.naturerevive.spigot.util.ScheduleUtil;
import engineer.skyouo.plugins.naturerevive.spigot.util.Util;
import it.unimi.dsi.fastutil.longs.Long2LongMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.io.BufferedWriter;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicLongArray;
import java.util.stream.IntStream;

import static engineer.skyouo.plugins.naturerevive.spigot.NatureRevivePlugin.*;

public final class FeatureRegeneration {
    private static final long CONFIRM_TIMEOUT_MS = TimeUnit.MINUTES.toMillis(10);
    private static final int TILE_SHIFT = 4;
    private static final int LOADS_IN_FLIGHT = 64;
    private static final long FALLBACK_TIMEOUT_TICKS = 20L * 120L;
    private static final int APPLIES_IN_FLIGHT = 8;
    private static final DateTimeFormatter FILE_TIME = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

    private static final Object LOCK = new Object();
    private static Job job;
    private static Plan pending;

    private FeatureRegeneration() {
    }

    private enum Phase { SCANNING, CHECKING, RUNNING }

    private record Settings(int radius, long maxScanChunks, boolean skipTracked, int nearPlayersRadius,
                            double minTps, int threads, int applyBudgetMs, List<String> biomes, List<String> structures) {
        static Settings of(ReadonlyConfig config, Integer radiusOverride) {
            int threads = config.featureThreads > 0 ? config.featureThreads
                    : Math.max(1, Runtime.getRuntime().availableProcessors() / 4);
            return new Settings(radiusOverride != null ? radiusOverride : config.featureRadius, config.featureMaxScanChunks,
                    config.featureSkipTrackedChunks, config.featureSkipNearPlayersRadius, config.featureMinTps, threads,
                    config.featureApplyBudgetMs, List.copyOf(config.featureBiomes), List.copyOf(config.featureStructures));
        }
    }

    private record Plan(String owner, String ownerName, String world, IFeatureScanner scanner, Long2LongOpenHashMap candidates,
                        Settings settings, long createdAt) {
    }

    private static final class Job {
        final String owner;
        final CommandSender sender;
        final String world;
        volatile Phase phase;
        volatile boolean cancelled;
        volatile boolean pausedForTps;
        volatile double tps = 20.0D;
        volatile long[] playerChunks = new long[0];
        final AtomicLong done = new AtomicLong();
        final AtomicLong regenerated = new AtomicLong();
        final AtomicLong failed = new AtomicLong();
        final AtomicLong skippedPlayers = new AtomicLong();
        final AtomicLong skippedLand = new AtomicLong();
        final AtomicLong skippedOther = new AtomicLong();
        volatile long total;
        volatile long startedAt = System.currentTimeMillis();

        Job(String owner, CommandSender sender, String world, Phase phase) {
            this.owner = owner;
            this.sender = sender;
            this.world = world;
            this.phase = phase;
        }

        int percent() {
            return total <= 0 ? 0 : (int) (done.get() * 100L / total);
        }
    }

    public static void scan(CommandSender sender, World world, Integer radiusOverride) {
        String refusal = refusal(world);
        if (refusal != null) {
            send(sender, refusal, world.getName());
            return;
        }

        Job newJob = new Job(owner(sender), sender, world.getName(), Phase.SCANNING);
        synchronized (LOCK) {
            if (job != null) {
                send(sender, "command.regenfeatures.busy");
                return;
            }
            job = newJob;
            pending = null;
        }

        Settings settings = Settings.of(readonlyConfig, radiusOverride);
        ScheduleUtil.GLOBAL.runTaskAsynchronously(instance, () -> {
            try {
                runScan(newJob, world, settings);
            } catch (Throwable ex) {
                NatureReviveComponentLogger.error("regenfeatures scan of %s failed: %s", world.getName(), ex);
                ex.printStackTrace();
                send(sender, "command.regenfeatures.failed", world.getName());
            } finally {
                synchronized (LOCK) {
                    if (job == newJob) job = null;
                }
            }
        });
    }

    public static void confirm(CommandSender sender) {
        Plan plan;
        Job newJob;
        synchronized (LOCK) {
            plan = pending;
            if (plan == null) {
                send(sender, "command.regenfeatures.no-pending");
                return;
            }
            if (!plan.owner.equals(owner(sender))) {
                send(sender, "command.regenfeatures.not-owner", plan.ownerName);
                return;
            }
            if (System.currentTimeMillis() - plan.createdAt > CONFIRM_TIMEOUT_MS) {
                pending = null;
                send(sender, "command.regenfeatures.expired");
                return;
            }
            if (job != null) {
                send(sender, "command.regenfeatures.busy");
                return;
            }

            newJob = new Job(plan.owner, sender, plan.world, Phase.RUNNING);
            job = newJob;
            pending = null;
        }

        World world = Bukkit.getWorld(plan.world);
        if (world == null) {
            synchronized (LOCK) {
                if (job == newJob) job = null;
            }
            send(sender, "command.regenfeatures.world-not-found", plan.world);
            return;
        }

        NatureReviveComponentLogger.info("regenfeatures confirmed by %s for world %s (%d chunks).",
                sender.getName(), plan.world, plan.candidates.size());

        ScheduleUtil.GLOBAL.runTaskAsynchronously(instance, () -> {
            try {
                new Run(newJob, world, plan).run();
            } catch (Throwable ex) {
                NatureReviveComponentLogger.error("regenfeatures run of %s failed: %s", plan.world, ex);
                ex.printStackTrace();
                send(sender, "command.regenfeatures.failed", plan.world);
            } finally {
                synchronized (LOCK) {
                    if (job == newJob) job = null;
                }
            }
        });
    }

    public static void cancel(CommandSender sender) {
        synchronized (LOCK) {
            if (job != null) {
                job.cancelled = true;
                NatureReviveComponentLogger.info("regenfeatures cancelled by %s.", sender.getName());
                send(sender, "command.regenfeatures.cancel-requested");
                return;
            }
            if (pending != null) {
                pending = null;
                send(sender, "command.regenfeatures.cancelled");
                return;
            }
        }

        send(sender, "command.regenfeatures.nothing-to-cancel");
    }

    public static void status(CommandSender sender) {
        synchronized (LOCK) {
            if (job != null) {
                switch (job.phase) {
                    case SCANNING -> send(sender, "command.regenfeatures.status-scanning", job.world, job.percent());
                    case CHECKING -> send(sender, "command.regenfeatures.status-checking", job.world, job.percent());
                    case RUNNING -> send(sender, job.pausedForTps ? "command.regenfeatures.status-paused"
                                    : "command.regenfeatures.status-running", job.world, job.done.get(), job.total,
                            job.regenerated.get(), job.failed.get());
                }
                return;
            }
            if (pending != null) {
                long left = Math.max(0L, CONFIRM_TIMEOUT_MS - (System.currentTimeMillis() - pending.createdAt)) / 1_000L;
                send(sender, "command.regenfeatures.status-pending", pending.world, pending.candidates.size(), left);
                return;
            }
        }

        send(sender, "command.regenfeatures.status-idle");
    }

    public static void shutdown() {
        synchronized (LOCK) {
            if (job != null) job.cancelled = true;
            pending = null;
        }
    }

    public static boolean isWorldAllowed(World world) {
        return refusal(world) == null;
    }

    private static String refusal(World world) {
        String name = world.getName();
        if (readonlyConfig.ignoredWorld.contains(name)
                || (!readonlyConfig.allowedWorld.isEmpty() && !readonlyConfig.allowedWorld.contains(name))
                || (!readonlyConfig.featureWorlds.isEmpty() && !readonlyConfig.featureWorlds.contains(name))
                || readonlyConfig.featureDimensions.stream()
                .noneMatch(dimension -> dimension.equalsIgnoreCase(world.getEnvironment().name()))) {
            return "command.regenfeatures.world-not-allowed";
        }

        if (world.getGenerator() != null || world.getBiomeProvider() != null) {
            return "command.regenfeatures.custom-generator";
        }

        return null;
    }

    private static void runScan(Job job, World world, Settings settings) throws Exception {
        IFeatureScanner scanner = nmsWrapper.createFeatureScanner(world, settings.biomes, settings.structures);
        CommandSender sender = job.sender;
        String worldName = world.getName();

        if (scanner == null) {
            send(sender, "command.regenfeatures.unsupported");
            return;
        }
        if (!scanner.unmatchedPatterns().isEmpty()) {
            send(sender, "command.regenfeatures.unmatched", String.join("、", scanner.unmatchedPatterns()));
            return;
        }
        if (scanner.targets().isEmpty()) {
            send(sender, "command.regenfeatures.no-targets");
            return;
        }
        if (scanner.targets().size() > IFeatureScanner.MAX_TARGETS) {
            send(sender, "command.regenfeatures.too-many-targets", scanner.targets().size(), IFeatureScanner.MAX_TARGETS);
            return;
        }

        FeatureArea area = FeatureArea.of(scanner.borderChunks(), settings.radius);
        if (area.chunks() > settings.maxScanChunks) {
            send(sender, "command.regenfeatures.area-too-large", area.chunks(), settings.maxScanChunks);
            return;
        }

        WrappedTask monitor = ScheduleUtil.GLOBAL.runTaskTimer(instance, () -> sampleServer(job, worldName), 1L, 20L);
        try {
            scanArea(job, world, settings, scanner, area);
        } finally {
            monitor.cancel();
        }
    }

    private static void scanArea(Job job, World world, Settings settings, IFeatureScanner scanner, FeatureArea area) throws Exception {
        CommandSender sender = job.sender;
        String worldName = world.getName();
        long startedAt = System.currentTimeMillis();
        send(sender, "command.regenfeatures.scan-start", worldName, area.minX(), area.maxX(), area.minZ(), area.maxZ(), area.chunks());
        send(sender, "command.regenfeatures.scan-targets", String.join("、", scanner.targets()));

        Map<Long, Long> hits = new ConcurrentHashMap<>();
        int rows = area.maxX() - area.minX() + 1;
        int step = Math.max(1, rows / 10);
        AtomicInteger rowsDone = new AtomicInteger();
        job.total = rows;

        ForkJoinPool pool = new ForkJoinPool(settings.threads);
        try {
            pool.submit(() -> IntStream.rangeClosed(area.minX(), area.maxX()).parallel().forEach(x -> {
                if (job.cancelled) return;

                scanner.scanColumn(x, area.minZ(), area.maxZ(), (chunkX, chunkZ, targets) -> {
                    if (area.contains(chunkX, chunkZ))
                        hits.merge(IFeatureScanner.key(chunkX, chunkZ), targets, (a, b) -> a | b);
                });

                int done = rowsDone.incrementAndGet();
                job.done.set(done);
                if (done % step == 0)
                    send(sender, "command.regenfeatures.scan-progress", worldName, done * 100L / rows, hits.size());
            })).get();
        } finally {
            pool.shutdown();
        }

        if (job.cancelled) {
            send(sender, "command.regenfeatures.cancelled");
            return;
        }

        job.phase = Phase.CHECKING;
        job.total = hits.size();
        job.done.set(0);

        Long2LongOpenHashMap candidates = new Long2LongOpenHashMap();
        AtomicLong tracked = new AtomicLong();
        AtomicLong ungenerated = new AtomicLong();
        AtomicLong upToDate = new AtomicLong();
        AtomicLong unreadable = new AtomicLong();
        AtomicLongArray missingPerTarget = new AtomicLongArray(scanner.targets().size());
        Semaphore loads = new Semaphore(LOADS_IN_FLIGHT);
        long checkStep = Math.max(1, hits.size() / 10);

        for (Map.Entry<Long, Long> hit : hits.entrySet()) {
            if (job.cancelled) break;

            long key = hit.getKey();
            long expected = hit.getValue();
            int chunkX = IFeatureScanner.x(key);
            int chunkZ = IFeatureScanner.z(key);

            if (settings.skipTracked && databaseConfig.get(new BukkitPositionInfo(worldName, chunkX, chunkZ, 0)) != null) {
                tracked.incrementAndGet();
                job.done.incrementAndGet();
                continue;
            }

            if (!waitForTps(job, settings.minTps) || !acquire(job, loads, 1)) break;

            Runnable finished = () -> {
                loads.release();
                long done = job.done.incrementAndGet();
                if (done % checkStep == 0) {
                    int size;
                    synchronized (candidates) {
                        size = candidates.size();
                    }
                    send(sender, "command.regenfeatures.check-progress", worldName, done * 100L / hits.size(), size);
                }
            };

            nmsWrapper.isSavedAsFull(world, chunkX, chunkZ)
                    .thenCompose(full -> world.getChunkAtAsync(chunkX, chunkZ, full, true)).whenComplete((chunk, ex) -> {
                if (ex != null || chunk == null) {
                    (ex != null ? unreadable : ungenerated).incrementAndGet();
                    finished.run();
                    return;
                }

                ScheduleUtil.REGION.runTask(instance, new Location(world, chunkX << 4, 0, chunkZ << 4), () -> {
                    try {
                        Long present = scanner.presentTargets(chunkX, chunkZ);
                        if (present == null) {
                            unreadable.incrementAndGet();
                            return;
                        }

                        long missing = expected & ~present;
                        if (missing == 0) {
                            upToDate.incrementAndGet();
                            return;
                        }

                        synchronized (candidates) {
                            candidates.put(key, missing);
                        }
                        for (int i = 0; i < missingPerTarget.length(); i++) {
                            if ((missing & (1L << i)) != 0) missingPerTarget.incrementAndGet(i);
                        }
                    } catch (Throwable error) {
                        unreadable.incrementAndGet();
                        NatureReviveComponentLogger.debug("regenfeatures could not inspect %s (%d, %d): %s", worldName, chunkX, chunkZ, error);
                    } finally {
                        finished.run();
                    }
                });
            });
        }

        if (!acquire(job, loads, LOADS_IN_FLIGHT) || job.cancelled) {
            send(sender, "command.regenfeatures.cancelled");
            return;
        }

        send(sender, "command.regenfeatures.scan-done", worldName, (System.currentTimeMillis() - startedAt) / 1_000L, candidates.size());
        send(sender, "command.regenfeatures.scan-breakdown", upToDate.get(), ungenerated.get(), tracked.get(), unreadable.get());
        for (int i = 0; i < missingPerTarget.length(); i++) {
            if (missingPerTarget.get(i) > 0)
                send(sender, "command.regenfeatures.scan-missing", scanner.targets().get(i), missingPerTarget.get(i));
        }

        if (candidates.isEmpty()) {
            send(sender, "command.regenfeatures.nothing");
            return;
        }

        synchronized (LOCK) {
            pending = new Plan(job.owner, sender.getName(), worldName, scanner, candidates, settings, System.currentTimeMillis());
        }
        send(sender, "command.regenfeatures.confirm-hint");
    }

    private static final class Run {
        private final Job job;
        private final World world;
        private final Plan plan;
        private final Settings settings;
        private final Queue<Runnable> applies = new ConcurrentLinkedQueue<>();
        private BufferedWriter log;
        private File logFile;

        Run(Job job, World world, Plan plan) {
            this.job = job;
            this.world = world;
            this.plan = plan;
            this.settings = plan.settings;
        }

        void run() throws InterruptedException {
            Long2ObjectOpenHashMap<LongArrayList> tiles = new Long2ObjectOpenHashMap<>();
            long busy = 0;
            long total = 0;
            for (Long2LongMap.Entry entry : plan.candidates.long2LongEntrySet()) {
                long key = entry.getLongKey();
                int x = IFeatureScanner.x(key);
                int z = IFeatureScanner.z(key);
                if (!regenInFlight.add(inFlightKey(x, z))) {
                    busy++;
                    continue;
                }

                tiles.computeIfAbsent(IFeatureScanner.key(x >> TILE_SHIFT, z >> TILE_SHIFT), ignored -> new LongArrayList()).add(key);
                total++;
            }
            job.total = total;
            job.startedAt = System.currentTimeMillis();

            send(job.sender, "command.regenfeatures.run-start", world.getName(), total, tiles.size(), settings.threads);
            if (busy > 0) send(job.sender, "command.regenfeatures.run-busy-skipped", busy);
            openLog();

            WrappedTask monitor = ScheduleUtil.GLOBAL.runTaskTimer(instance, () -> sampleServer(job, world.getName()), 1L, 20L);
            WrappedTask drain = Util.isFolia() ? null : ScheduleUtil.GLOBAL.runTaskTimer(instance, this::drainApplies, 1L, 1L);
            ExecutorService executor = Executors.newFixedThreadPool(settings.threads, runnable -> {
                Thread thread = new Thread(runnable, "NatureRevive-RegenFeatures");
                thread.setDaemon(true);
                return thread;
            });

            try {
                for (LongArrayList tile : tiles.values()) executor.execute(() -> regenerateTile(tile));
                executor.shutdown();
                while (!executor.awaitTermination(1L, TimeUnit.SECONDS)) {
                    if (!instance.isEnabled()) return;
                }
            } finally {
                executor.shutdownNow();
                monitor.cancel();
                if (drain != null) drain.cancel();
                closeLog();
            }

            long seconds = (System.currentTimeMillis() - job.startedAt) / 1_000L;
            send(job.sender, job.cancelled ? "command.regenfeatures.run-cancelled" : "command.regenfeatures.run-done",
                    world.getName(), seconds, job.regenerated.get(), job.failed.get());
            send(job.sender, "command.regenfeatures.run-skipped", job.skippedPlayers.get(), job.skippedLand.get(), job.skippedOther.get());
            if (logFile != null) send(job.sender, "command.regenfeatures.run-log", logFile.getPath());
        }

        private boolean nearPlayer(int chunkX, int chunkZ) {
            int radius = settings.nearPlayersRadius;
            if (radius < 0) return false;

            for (long player : job.playerChunks) {
                if (Math.abs(IFeatureScanner.x(player) - chunkX) <= radius && Math.abs(IFeatureScanner.z(player) - chunkZ) <= radius)
                    return true;
            }
            return false;
        }

        private void regenerateTile(LongArrayList tile) {
            LongArrayList targets = new LongArrayList();
            for (long key : tile) {
                if (job.cancelled) {
                    skip(key, job.skippedOther);
                } else if (nearPlayer(IFeatureScanner.x(key), IFeatureScanner.z(key))) {
                    skip(key, job.skippedPlayers);
                } else {
                    targets.add(key);
                }
            }
            if (targets.isEmpty()) return;

            if (!waitForTps(job, settings.minTps)) {
                targets.forEach(key -> skip(key, job.skippedOther));
                return;
            }

            boolean area = plan.scanner.supportsAreaPreparation();
            int margin = area ? 1 : 0;
            LongSet needed = new LongOpenHashSet();
            for (long key : targets) {
                for (int dx = -margin; dx <= margin; dx++) {
                    for (int dz = -margin; dz <= margin; dz++) {
                        needed.add(IFeatureScanner.key(IFeatureScanner.x(key) + dx, IFeatureScanner.z(key) + dz));
                    }
                }
            }

            LongSet loaded = new LongOpenHashSet();
            CountDownLatch loading = new CountDownLatch(needed.size());
            for (long key : needed) {
                int x = IFeatureScanner.x(key);
                int z = IFeatureScanner.z(key);
                nmsWrapper.isSavedAsFull(world, x, z)
                        .thenCompose(full -> world.getChunkAtAsync(x, z, full, true)).whenComplete((chunk, ex) -> {
                    try {
                        if (chunk != null) {
                            ChunkRegeneration.holdTicket(world, x, z);
                            synchronized (loaded) {
                                loaded.add(key);
                            }
                        }
                    } finally {
                        loading.countDown();
                    }
                });
            }

            try {
                await(loading);

                LongArrayList ready = new LongArrayList();
                for (long key : targets) {
                    boolean isLoaded;
                    synchronized (loaded) {
                        isLoaded = loaded.contains(key);
                    }
                    if (isLoaded && !job.cancelled) ready.add(key);
                    else skip(key, job.skippedOther);
                }
                if (ready.isEmpty()) return;

                long[] chunks = ready.toLongArray();
                Map<Long, Object> prepared = null;
                if (area) try {
                    prepared = plan.scanner.prepareArea(chunks, plan.scanner.captureArea(chunks));
                } catch (Throwable ex) {
                    NatureReviveComponentLogger.error("regenfeatures failed to generate %d chunk(s) around (%d, %d) in %s: %s",
                            chunks.length, IFeatureScanner.x(chunks[0]), IFeatureScanner.z(chunks[0]), world.getName(), ex);
                    ex.printStackTrace();
                    for (long key : chunks) {
                        ChunkRegeneration.retryLater(world.getName(), IFeatureScanner.x(key), IFeatureScanner.z(key));
                        finish(key, false);
                    }
                    return;
                }

                Map<Long, Object> generated = prepared;
                Semaphore window = new Semaphore(APPLIES_IN_FLIGHT);
                CountDownLatch applying = new CountDownLatch(chunks.length);
                for (long key : chunks) {
                    while (!window.tryAcquire(1L, TimeUnit.SECONDS)) {
                        if (!instance.isEnabled()) return;
                    }
                    int x = IFeatureScanner.x(key);
                    int z = IFeatureScanner.z(key);
                    AtomicBoolean signalled = new AtomicBoolean();
                    Runnable release = () -> {
                        if (signalled.compareAndSet(false, true)) {
                            window.release();
                            applying.countDown();
                        }
                    };

                    Runnable apply = () -> {
                        try {
                            applyChunk(key, area, generated == null ? null : generated.get(key), release);
                        } catch (Throwable ex) {
                            ex.printStackTrace();
                            ChunkRegeneration.retryLater(world.getName(), x, z);
                            finish(key, false);
                            release.run();
                        }
                    };

                    if (Util.isFolia()) ScheduleUtil.REGION.runTask(instance, new Location(world, x << 4, 0, z << 4), apply);
                    else applies.add(apply);
                }

                await(applying);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            } finally {
                long[] tickets;
                synchronized (loaded) {
                    tickets = loaded.toLongArray();
                }
                if (instance.isEnabled()) ScheduleUtil.GLOBAL.runTask(instance, () -> {
                    for (long key : tickets) ChunkRegeneration.dropTicket(world, IFeatureScanner.x(key), IFeatureScanner.z(key));
                });
            }
        }

        private void applyChunk(long key, boolean area, Object prepared, Runnable release) {
            int x = IFeatureScanner.x(key);
            int z = IFeatureScanner.z(key);

            if (job.cancelled || (area && prepared == null)) {
                skip(key, job.skippedOther);
                release.run();
                return;
            }
            if (nearPlayer(x, z)) {
                skip(key, job.skippedPlayers);
                release.run();
                return;
            }
            if (!world.isChunkLoaded(x, z)) {
                skip(key, job.skippedOther);
                release.run();
                return;
            }

            Chunk chunk = world.getChunkAt(x, z);
            List<ILandPluginIntegration> lands = IntegrationUtil.getLandIntegrations();
            if (lands != null && lands.stream().anyMatch(land -> land.checkHasLand(chunk) && !land.isStrictMode())) {
                skip(key, job.skippedLand);
                release.run();
                return;
            }

            java.util.function.Consumer<Boolean> done = ok -> {
                finish(key, ok);
                release.run();
            };
            IEngineIntegration engine = area ? new PreparedEngine(prepared, done)
                    : new ForwardingEngine(IntegrationUtil.getRegenEngine(), done);
            if (!ChunkRegeneration.regenerateChunk(new BukkitPositionInfo(world.getName(), x, z, 0), engine, false)) {
                regenInFlight.remove(inFlightKey(x, z));
                job.skippedOther.incrementAndGet();
                job.done.incrementAndGet();
                release.run();
            }
        }

        private void skip(long key, AtomicLong counter) {
            regenInFlight.remove(inFlightKey(IFeatureScanner.x(key), IFeatureScanner.z(key)));
            counter.incrementAndGet();
            job.done.incrementAndGet();
        }

        private void finish(long key, boolean ok) {
            (ok ? job.regenerated : job.failed).incrementAndGet();
            writeLog(IFeatureScanner.x(key), IFeatureScanner.z(key), ok, plan.candidates.get(key));

            long done = job.done.incrementAndGet();
            long step = Math.max(1L, job.total / 10L);
            if (done % step == 0) {
                double rate = done / Math.max(1.0D, (System.currentTimeMillis() - job.startedAt) / 1_000.0D);
                send(job.sender, "command.regenfeatures.run-progress", world.getName(), done, job.total, rate,
                        (long) ((job.total - done) / rate / 60.0D), job.regenerated.get(), job.failed.get());
            }
        }

        private String inFlightKey(int x, int z) {
            return world.getName() + ":" + x + ":" + z;
        }

        private void drainApplies() {
            long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(settings.applyBudgetMs);
            Runnable task;
            while (System.nanoTime() < deadline && (task = applies.poll()) != null) task.run();
        }

        private void openLog() {
            try {
                File folder = new File(instance.getDataFolder(), "logs");
                Files.createDirectories(folder.toPath());
                logFile = new File(folder, "regenfeatures-" + world.getName().replaceAll("[^A-Za-z0-9_.-]", "_") + "-"
                        + LocalDateTime.now().format(FILE_TIME) + ".log");
                log = Files.newBufferedWriter(logFile.toPath(), StandardCharsets.UTF_8);
                log.write("# world=" + world.getName() + " confirmed-by=" + job.sender.getName()
                        + " targets=" + String.join(",", plan.scanner.targets()));
                log.newLine();
                log.write("# chunkX,chunkZ,result,missing-targets");
                log.newLine();
            } catch (IOException ex) {
                NatureReviveComponentLogger.warning("regenfeatures could not open its log file: %s", ex);
                log = null;
                logFile = null;
            }
        }

        private void writeLog(int x, int z, boolean ok, long missing) {
            if (log == null) return;

            List<String> names = new ArrayList<>();
            for (int i = 0; i < plan.scanner.targets().size() && i < IFeatureScanner.MAX_TARGETS; i++) {
                if ((missing & (1L << i)) != 0) names.add(plan.scanner.targets().get(i));
            }

            synchronized (this) {
                try {
                    log.write(x + "," + z + "," + (ok ? "regenerated" : "failed") + "," + String.join(" ", names));
                    log.newLine();
                    log.flush();
                } catch (IOException ignored) {
                }
            }
        }

        private void closeLog() {
            synchronized (this) {
                if (log == null) return;
                try {
                    log.close();
                } catch (IOException ignored) {
                }
                log = null;
            }
        }
    }

    private static final class ForwardingEngine implements IEngineIntegration {
        private final IEngineIntegration delegate;
        private final java.util.function.Consumer<Boolean> done;

        ForwardingEngine(IEngineIntegration delegate, java.util.function.Consumer<Boolean> done) {
            this.delegate = delegate;
            this.done = done;
        }

        @Override
        public void regenerateChunk(Plugin plugin, Chunk chunk, Runnable postTask) {
            AtomicBoolean finished = new AtomicBoolean();
            ScheduleUtil.GLOBAL.runTaskLaterAsynchronously(plugin, () -> {
                if (finished.compareAndSet(false, true)) done.accept(false);
            }, FALLBACK_TIMEOUT_TICKS);

            delegate.regenerateChunk(plugin, chunk, () -> {
                try {
                    postTask.run();
                } finally {
                    if (finished.compareAndSet(false, true)) done.accept(true);
                }
            });
        }

        @Override
        public String getEngineName() {
            return delegate.getEngineName();
        }

        @Override
        public boolean isEnabled() {
            return true;
        }

        @Override
        public String getPluginName() {
            return delegate.getPluginName();
        }

        @Override
        public Type getType() {
            return Type.ENGINE;
        }

        @Override
        public boolean load() {
            return true;
        }

        @Override
        public boolean shouldExitOnFatal() {
            return false;
        }
    }

    private static final class PreparedEngine implements IEngineIntegration {
        private final Object prepared;
        private final java.util.function.Consumer<Boolean> done;

        PreparedEngine(Object prepared, java.util.function.Consumer<Boolean> done) {
            this.prepared = prepared;
            this.done = done;
        }

        @Override
        public void regenerateChunk(Plugin plugin, Chunk chunk, Runnable postTask) {
            World world = chunk.getWorld();
            AtomicBoolean finished = new AtomicBoolean();
            InPlaceEngineIntegration.applyPrepared(plugin, world, chunk, prepared, true, () -> {
                try {
                    postTask.run();
                } finally {
                    if (finished.compareAndSet(false, true)) done.accept(true);
                }
            }, () -> {
                ChunkRegeneration.releaseInFlightWithTickets(world, chunk.getX(), chunk.getZ());
                if (finished.compareAndSet(false, true)) done.accept(false);
            });
        }

        @Override
        public String getEngineName() {
            return "regenfeatures";
        }

        @Override
        public boolean isEnabled() {
            return true;
        }

        @Override
        public String getPluginName() {
            return "NatureRevive (regenfeatures)";
        }

        @Override
        public Type getType() {
            return Type.ENGINE;
        }

        @Override
        public boolean load() {
            return true;
        }

        @Override
        public boolean shouldExitOnFatal() {
            return false;
        }
    }

    private static void sampleServer(Job job, String worldName) {
        try {
            job.tps = Util.isFolia() ? Bukkit.getTPS()[0] : nmsWrapper.getRecentTps()[0];
        } catch (Throwable ignored) {
            job.tps = 20.0D;
        }

        LongArrayList positions = new LongArrayList();
        for (Player player : Bukkit.getOnlinePlayers()) {
            Location location = player.getLocation();
            if (location.getWorld() != null && location.getWorld().getName().equals(worldName))
                positions.add(IFeatureScanner.key(location.getBlockX() >> 4, location.getBlockZ() >> 4));
        }
        job.playerChunks = positions.toLongArray();
    }

    private static boolean waitForTps(Job job, double minTps) {
        while (job.tps < minTps) {
            job.pausedForTps = true;
            if (job.cancelled) return false;
            try {
                Thread.sleep(1_000L);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        job.pausedForTps = false;
        return !job.cancelled;
    }

    private static boolean acquire(Job job, Semaphore semaphore, int permits) {
        try {
            while (!semaphore.tryAcquire(permits, 1L, TimeUnit.SECONDS)) {
                if (job.cancelled) return false;
            }
            return true;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private static void await(CountDownLatch latch) throws InterruptedException {
        while (!latch.await(1L, TimeUnit.SECONDS)) {
            if (!instance.isEnabled()) throw new InterruptedException("NatureRevive was disabled.");
        }
    }

    private static String owner(CommandSender sender) {
        return sender instanceof Player player ? player.getUniqueId().toString() : sender.getName();
    }

    public static void send(CommandSender sender, String key, Object... args) {
        String message = ChatColor.translateAlternateColorCodes('&', Lang.get(key, args));
        sender.sendMessage(message);
        if (!(sender instanceof ConsoleCommandSender))
            NatureReviveComponentLogger.info("[regenfeatures] " + ChatColor.stripColor(message));
    }
}
