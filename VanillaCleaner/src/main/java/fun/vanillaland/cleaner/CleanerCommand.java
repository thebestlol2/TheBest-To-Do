package fun.vanillaland.cleaner;

import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Command handler and tab completer for {@code /vanillacleaner} ({@code /vc}).
 */
public final class CleanerCommand implements CommandExecutor, TabCompleter {

    private final VanillaCleanerPlugin plugin;

    public CleanerCommand(VanillaCleanerPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        CleanerConfig cfg = plugin.getCleanerConfig();
        if (!sender.hasPermission("vanillacleaner.admin")) {
            send(sender, cfg.parsePrefixed(cfg.msgNoPermission));
            return true;
        }

        if (args.length == 0) {
            sendUsage(sender, cfg);
            return true;
        }

        String sub = args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "clear" -> {
                if (args.length >= 2) {
                    World world = Bukkit.getWorld(args[1]);
                    if (world == null) {
                        send(sender, cfg.parsePrefixed(
                                cfg.msgUnknownWorld,
                                Placeholder.unparsed("world", args[1])
                        ));
                        return true;
                    }
                    int count = plugin.clearAll(world);
                    send(sender, cfg.parsePrefixed(
                            cfg.msgClearedWorld,
                            Placeholder.unparsed("world", world.getName()),
                            Placeholder.unparsed("count", String.valueOf(count))
                    ));
                } else {
                    int count = plugin.clearAll(null);
                    send(sender, cfg.parsePrefixed(
                            cfg.msgCleared,
                            Placeholder.unparsed("count", String.valueOf(count))
                    ));
                }
            }
            case "purge" -> {
                if (!(sender instanceof Player player)) {
                    send(sender, cfg.parsePrefixed(cfg.msgPlayerOnly));
                    return true;
                }
                int radius = 32;
                if (args.length >= 2) {
                    try {
                        radius = Integer.parseInt(args[1]);
                    } catch (NumberFormatException ignored) {
                        radius = -1;
                    }
                }
                if (radius < 1 || radius > 500) {
                    send(sender, cfg.parsePrefixed(cfg.msgInvalidRadius));
                    return true;
                }
                int count = plugin.clearInRadius(player.getLocation(), radius);
                send(sender, cfg.parsePrefixed(
                        cfg.msgPurged,
                        Placeholder.unparsed("radius", String.valueOf(radius)),
                        Placeholder.unparsed("count", String.valueOf(count))
                ));
            }
            case "stats" -> {
                double[] tps = Bukkit.getTPS();
                String tpsStr = tps.length > 0 ? String.format(Locale.US, "%.2f", Math.min(20.0, tps[0])) : "20.00";
                send(sender, cfg.parse(cfg.msgStatsHeader));
                send(sender, cfg.parse(
                        cfg.msgStatsSummary,
                        Placeholder.unparsed("tracked", String.valueOf(plugin.getTrackedCount())),
                        Placeholder.unparsed("cleaned", String.valueOf(plugin.getTotalCleaned())),
                        Placeholder.unparsed("overflow", String.valueOf(plugin.getTotalOverflowCleaned())),
                        Placeholder.unparsed("tps", tpsStr)
                ));
                List<VanillaCleanerPlugin.ChunkLoadInfo> top = plugin.getTopChunks(5);
                send(sender, cfg.parse(cfg.msgStatsChunksHeader));
                if (top.isEmpty()) {
                    send(sender, cfg.parse(cfg.msgStatsNoChunks));
                } else {
                    for (VanillaCleanerPlugin.ChunkLoadInfo info : top) {
                        send(sender, cfg.parse(
                                cfg.msgStatsChunkLine,
                                Placeholder.unparsed("world", info.world()),
                                Placeholder.unparsed("cx", String.valueOf(info.cx())),
                                Placeholder.unparsed("cz", String.valueOf(info.cz())),
                                Placeholder.unparsed("count", String.valueOf(info.count()))
                        ));
                    }
                }
            }
            case "reload" -> {
                plugin.reloadCleaner();
                CleanerConfig fresh = plugin.getCleanerConfig();
                send(sender, fresh.parsePrefixed(fresh.msgReloaded));
            }
            default -> sendUsage(sender, cfg);
        }
        return true;
    }

    private static void send(Audience target, Component component) {
        target.sendMessage(component);
    }

    private static void sendUsage(CommandSender sender, CleanerConfig cfg) {
        for (String line : cfg.msgUsage) {
            send(sender, cfg.parse(line));
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!sender.hasPermission("vanillacleaner.admin")) {
            return List.of();
        }
        if (args.length == 1) {
            String prefix = args[0].toLowerCase(Locale.ROOT);
            List<String> subs = List.of("clear", "purge", "stats", "reload");
            List<String> out = new ArrayList<>();
            for (String s : subs) {
                if (s.startsWith(prefix)) {
                    out.add(s);
                }
            }
            return out;
        }
        if (args.length == 2 && "clear".equalsIgnoreCase(args[0])) {
            String prefix = args[1].toLowerCase(Locale.ROOT);
            List<String> out = new ArrayList<>();
            for (World w : Bukkit.getWorlds()) {
                if (w.getName().toLowerCase(Locale.ROOT).startsWith(prefix)) {
                    out.add(w.getName());
                }
            }
            return out;
        }
        if (args.length == 2 && "purge".equalsIgnoreCase(args[0])) {
            return List.of("16", "32", "64", "128");
        }
        return List.of();
    }
}
