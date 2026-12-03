package engineer.skyouo.plugins.naturerevive.spigot.tasks.regen;

import engineer.skyouo.plugins.naturerevive.spigot.NatureReviveComponentLogger;
import engineer.skyouo.plugins.naturerevive.spigot.config.adapters.SQLDatabaseAdapter;
import engineer.skyouo.plugins.naturerevive.spigot.managers.ChunkRegeneration;
import engineer.skyouo.plugins.naturerevive.spigot.managers.ExpiryIndex;
import engineer.skyouo.plugins.naturerevive.spigot.structs.BukkitPositionInfo;
import engineer.skyouo.plugins.naturerevive.spigot.tasks.Task;
import engineer.skyouo.plugins.naturerevive.spigot.util.ScheduleUtil;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;

import static engineer.skyouo.plugins.naturerevive.spigot.NatureRevivePlugin.*;

public class RegenQueueCheckTask implements Task {

    private static final int MAX_PER_RUN = 4096;

    @Override
    public void run() {
        if (databaseConfig == null) return;

        if (!readonlyConfig.regenerationStrategy.equalsIgnoreCase("passive")
                && !readonlyConfig.regenerationStrategy.equalsIgnoreCase("average")) {
            try {
                for (BukkitPositionInfo positionInfo : ExpiryIndex.drainExpired(System.currentTimeMillis(), MAX_PER_RUN)) {
                    ChunkRegeneration.enqueue(positionInfo);
                }
            } catch (Exception ignored) {
            }
        }

        if (readonlyConfig.regenerationStrategy.equalsIgnoreCase("average")) {
            ScheduleUtil.GLOBAL.runTask(instance, () -> {
                List<BukkitPositionInfo> centers = new ArrayList<>();
                for (Player player : Bukkit.getServer().getOnlinePlayers()) {
                    Location location = player.getLocation();
                    centers.add(new BukkitPositionInfo(location.getWorld().getName(),
                            location.getBlockX() >> 4, location.getBlockZ() >> 4, 0));
                }

                if (isAsync())
                    ScheduleUtil.GLOBAL.runTaskAsynchronously(instance, () -> checkNearbyChunks(centers));
                else
                    checkNearbyChunks(centers);
            });
        }
    }

    private static void checkNearbyChunks(List<BukkitPositionInfo> centers) {
        int radius = Math.max(readonlyConfig.chunkRegenerateRadiusOnAverageApplied - 1, 0);
        int failures = 0;
        Exception firstFailure = null;

        for (BukkitPositionInfo center : centers) {
            for (int x = -radius; x <= radius; x++)
                for (int z = -radius; z <= radius; z++) {
                    if (x == 0 && z == 0)
                        continue;

                    try {
                        BukkitPositionInfo positionInfo = databaseConfig.get(
                                new BukkitPositionInfo(center.getWorldName(), center.getX() + x, center.getZ() + z, 0));

                        if (positionInfo != null && positionInfo.isOverTTL())
                            ChunkRegeneration.enqueue(positionInfo);
                    } catch (Exception e) {
                        if (failures++ == 0)
                            firstFailure = e;
                    }
                }
        }

        if (firstFailure != null)
            NatureReviveComponentLogger.warning("average 策略檢查玩家周圍區塊時有 %d 格查詢失敗：%s", failures, firstFailure);
    }

    @Override
    public boolean isAsync() {
        return databaseConfig instanceof SQLDatabaseAdapter;
    }

    @Override
    public long getDelay() {
        return 20L;
    }

    @Override
    public long getRepeatTime() {
        return readonlyConfig.checkChunkTTLTick;
    }
}
