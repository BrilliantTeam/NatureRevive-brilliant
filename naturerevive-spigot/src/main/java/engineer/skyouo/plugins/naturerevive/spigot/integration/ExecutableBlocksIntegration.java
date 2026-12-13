package engineer.skyouo.plugins.naturerevive.spigot.integration;

import com.ssomar.score.api.executableblocks.ExecutableBlocksAPI;
import com.ssomar.score.api.executableblocks.config.placed.ExecutableBlockPlacedInterface;
import com.ssomar.score.api.executableblocks.config.placed.ExecutableBlocksPlacedManagerInterface;
import engineer.skyouo.plugins.naturerevive.spigot.NatureReviveComponentLogger;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;

import java.util.ArrayList;
import java.util.function.Predicate;

public final class ExecutableBlocksIntegration {
    private static boolean enabled;

    private ExecutableBlocksIntegration() {
    }

    public static boolean load() {
        enabled = false;
        if (!Bukkit.getPluginManager().isPluginEnabled("ExecutableBlocks")) return false;

        try {
            ExecutableBlocksAPI.getExecutableBlocksPlacedManager();
            enabled = true;
        } catch (LinkageError e) {
            NatureReviveComponentLogger.warning("ExecutableBlocks API not found, skipping integration: %s", e);
        }
        return enabled;
    }

    public static void clear(Chunk chunk, Predicate<Location> keep) {
        if (enabled) remove(chunk, keep);
    }

    private static void remove(Chunk chunk, Predicate<Location> keep) {
        try {
            ExecutableBlocksPlacedManagerInterface manager = ExecutableBlocksAPI.getExecutableBlocksPlacedManager();
            if (manager == null) return;

            for (ExecutableBlockPlacedInterface block : new ArrayList<>(manager.getExecutableBlocksPlaced(chunk))) {
                if (block != null && !keep.test(block.getLocation())) block.remove();
            }
        } catch (RuntimeException | LinkageError e) {
            NatureReviveComponentLogger.warning("Failed to clear ExecutableBlocks in %s %d %d: %s",
                    chunk.getWorld().getName(), chunk.getX(), chunk.getZ(), e);
        }
    }
}
