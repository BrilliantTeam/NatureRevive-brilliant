package engineer.skyouo.plugins.naturerevive.spigot.commands.regen;

import engineer.skyouo.plugins.naturerevive.spigot.commands.SubCommand;
import engineer.skyouo.plugins.naturerevive.spigot.managers.features.FeatureRegeneration;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Locale;

public class RegenFeaturesCommand implements SubCommand {
    private static final List<String> ACTIONS = List.of("scan", "confirm", "cancel", "status");

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        String action = args.length > 0 ? args[0].toLowerCase(Locale.ROOT) : "";

        switch (action) {
            case "scan" -> scan(sender, args);
            case "confirm" -> FeatureRegeneration.confirm(sender);
            case "cancel" -> FeatureRegeneration.cancel(sender);
            case "status" -> FeatureRegeneration.status(sender);
            default -> FeatureRegeneration.send(sender, "command.regenfeatures.usage");
        }
        return true;
    }

    private void scan(CommandSender sender, String[] args) {
        World world = args.length > 1 ? Bukkit.getWorld(args[1])
                : sender instanceof Player player ? player.getWorld() : null;
        if (world == null) {
            if (args.length > 1) FeatureRegeneration.send(sender, "command.regenfeatures.world-not-found", args[1]);
            else FeatureRegeneration.send(sender, "command.regenfeatures.usage");
            return;
        }

        Integer radius = null;
        if (args.length > 2) {
            try {
                radius = Integer.parseInt(args[2]);
            } catch (NumberFormatException ignored) {
            }
            if (radius == null || radius < 0) {
                FeatureRegeneration.send(sender, "command.regenfeatures.invalid-radius");
                return;
            }
        }

        FeatureRegeneration.scan(sender, world, radius);
    }

    @Override
    public String getName() {
        return "regenfeatures";
    }

    @Override
    public boolean hasPermissionToExecute(CommandSender sender) {
        return sender.hasPermission("naturerevive.regenfeatures");
    }

    @Override
    public @Nullable List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        if (args.length <= 1) {
            String prefix = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
            return ACTIONS.stream().filter(action -> action.startsWith(prefix)).toList();
        }

        if (args.length == 2 && args[0].equalsIgnoreCase("scan")) {
            String prefix = args[1].toLowerCase(Locale.ROOT);
            return Bukkit.getWorlds().stream()
                    .filter(FeatureRegeneration::isWorldAllowed)
                    .map(World::getName)
                    .filter(name -> name.toLowerCase(Locale.ROOT).startsWith(prefix))
                    .toList();
        }

        return List.of();
    }
}
