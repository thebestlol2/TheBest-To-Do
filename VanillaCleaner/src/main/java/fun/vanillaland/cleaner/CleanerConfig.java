package fun.vanillaland.cleaner;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Registry;
import org.bukkit.Sound;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.logging.Logger;

/**
 * Immutable snapshot of VanillaCleaner configuration loaded from {@code config.yml}.
 */
public final class CleanerConfig {

    private static final MiniMessage MM = MiniMessage.miniMessage();

    public final int defaultLifetimeSeconds;
    public final Map<Material, Integer> itemLifetimes;
    public final Set<String> worldBlacklist;

    public final boolean hologramEnabled;
    public final int showOnlyLastSeconds;
    public final double viewDistanceSquared;
    public final boolean useMmssFormat;
    public final String formatSingle;
    public final String formatStack;

    public final int maxItemsPerChunk;
    public final boolean protectNamedOnOverflow;
    public final Set<Material> protectedMaterials;

    public final boolean particlesEnabled;
    public final Particle particleType;
    public final int particleCount;
    public final double particleRadiusSquared;

    public final boolean soundEnabled;
    public final Sound sound;
    public final float soundVolume;
    public final float soundPitch;
    public final double soundRadiusSquared;

    public final String prefix;
    public final String msgNoPermission;
    public final List<String> msgUsage;
    public final String msgCleared;
    public final String msgClearedWorld;
    public final String msgPurged;
    public final String msgUnknownWorld;
    public final String msgInvalidRadius;
    public final String msgPlayerOnly;
    public final String msgReloaded;
    public final String msgStatsHeader;
    public final String msgStatsSummary;
    public final String msgStatsChunksHeader;
    public final String msgStatsChunkLine;
    public final String msgStatsNoChunks;

    private CleanerConfig(FileConfiguration cfg, Logger logger) {
        this.defaultLifetimeSeconds = Math.max(1, cfg.getInt("settings.default-lifetime-seconds", 180));

        EnumMap<Material, Integer> lifetimes = new EnumMap<>(Material.class);
        ConfigurationSection itemsSec = cfg.getConfigurationSection("settings.item-lifetimes");
        if (itemsSec != null) {
            for (String key : itemsSec.getKeys(false)) {
                Material mat = Material.matchMaterial(key);
                if (mat == null) {
                    logger.warning("Неизвестный материал в settings.item-lifetimes: " + key);
                    continue;
                }
                lifetimes.put(mat, itemsSec.getInt(key));
            }
        }
        this.itemLifetimes = Collections.unmodifiableMap(lifetimes);

        Set<String> blacklist = new HashSet<>();
        for (String worldName : cfg.getStringList("settings.world-blacklist")) {
            if (worldName != null && !worldName.isBlank()) {
                blacklist.add(worldName.toLowerCase(Locale.ROOT));
            }
        }
        this.worldBlacklist = Collections.unmodifiableSet(blacklist);

        this.hologramEnabled = cfg.getBoolean("hologram.enabled", true);
        this.showOnlyLastSeconds = Math.max(0, cfg.getInt("hologram.show-only-last-seconds", 0));
        double viewDist = cfg.getDouble("hologram.view-distance", 28.0);
        this.viewDistanceSquared = viewDist > 0 ? viewDist * viewDist : 0.0;
        String tf = cfg.getString("hologram.time-format", "mmss");
        this.useMmssFormat = !"seconds".equalsIgnoreCase(tf);
        this.formatSingle = cfg.getString("hologram.format-single", "<#FF7171>✖ <#FFFAFA><time>");
        this.formatStack = cfg.getString("hologram.format-stack", "<#FF7171>✖ <#FFFAFA><time> <#A9A9A9>(×<amount>)");

        this.maxItemsPerChunk = Math.max(0, cfg.getInt("optimization.max-items-per-chunk", 64));
        this.protectNamedOnOverflow = cfg.getBoolean("optimization.protect-named-on-overflow", true);

        EnumSet<Material> protectedSet = EnumSet.noneOf(Material.class);
        for (String matName : cfg.getStringList("optimization.protected-materials")) {
            Material mat = Material.matchMaterial(matName);
            if (mat != null) {
                protectedSet.add(mat);
            } else if (matName != null && !matName.isBlank()) {
                logger.warning("Неизвестный материал в optimization.protected-materials: " + matName);
            }
        }
        this.protectedMaterials = Collections.unmodifiableSet(protectedSet);

        this.particlesEnabled = cfg.getBoolean("effects.particles.enabled", true);
        this.particleType = resolveParticle(cfg.getString("effects.particles.type", "CRIT"), logger);
        this.particleCount = Math.max(1, cfg.getInt("effects.particles.count", 8));
        double pRad = cfg.getDouble("effects.particles.radius", 24.0);
        this.particleRadiusSquared = pRad > 0 ? pRad * pRad : 0.0;

        this.soundEnabled = cfg.getBoolean("effects.sound.enabled", true);
        this.sound = resolveSound(cfg.getString("effects.sound.name", "ENTITY_ITEM_PICKUP"), logger);
        this.soundVolume = (float) Math.max(0.0, cfg.getDouble("effects.sound.volume", 0.25));
        this.soundPitch = (float) Math.max(0.1, cfg.getDouble("effects.sound.pitch", 1.35));
        double sRad = cfg.getDouble("effects.sound.radius", 7.0);
        this.soundRadiusSquared = sRad > 0 ? sRad * sRad : 49.0;

        this.prefix = cfg.getString("messages.prefix", "<gradient:#EE4A00:#EE6D30><b>VanillaCleaner</b></gradient> <#A9A9A9>» ");
        this.msgNoPermission = cfg.getString("messages.no-permission", "<#FF7171>✖ Недостаточно прав.");
        this.msgUsage = List.copyOf(cfg.getStringList("messages.usage"));
        this.msgCleared = cfg.getString("messages.cleared", "<#8FE38F>✔ Очищено предметов: <#FFB35C><b><count></b>");
        this.msgClearedWorld = cfg.getString("messages.cleared-world", "<#8FE38F>✔ В мире <#FFB35C><world> <#8FE38F>очищено: <#FFB35C><b><count></b>");
        this.msgPurged = cfg.getString("messages.purged", "<#8FE38F>✔ В радиусе <#FFB35C><radius> <#8FE38F>очищено: <#FFB35C><b><count></b>");
        this.msgUnknownWorld = cfg.getString("messages.unknown-world", "<#FF7171>✖ Мир <#FFFAFA><world> <#FF7171>не найден.");
        this.msgInvalidRadius = cfg.getString("messages.invalid-radius", "<#FF7171>✖ Укажите радиус от 1 до 500.");
        this.msgPlayerOnly = cfg.getString("messages.player-only", "<#FF7171>✖ Только для игроков.");
        this.msgReloaded = cfg.getString("messages.reloaded", "<#8FE38F>✔ Конфигурация перезагружена.");
        this.msgStatsHeader = cfg.getString("messages.stats-header", "<gradient:#EE4A00:#F07A2E>✦ <#FFB35C>Статистика VanillaCleaner");
        this.msgStatsSummary = cfg.getString("messages.stats-summary", " <#A9A9A9>• На полу: <#FFFAFA><tracked>");
        this.msgStatsChunksHeader = cfg.getString("messages.stats-chunks-header", " <#A9A9A9>• Топ чанков:");
        this.msgStatsChunkLine = cfg.getString("messages.stats-chunk-line", "   <#FFB35C><world> <#A9A9A9>(<cx>, <cz>): <#FFFAFA><count> шт.");
        this.msgStatsNoChunks = cfg.getString("messages.stats-no-chunks", "   <#A9A9A9>Активных предметов на полу нет.");
    }

    public static CleanerConfig load(FileConfiguration cfg, Logger logger) {
        return new CleanerConfig(cfg, logger);
    }

    public boolean isBlacklistedWorld(String worldName) {
        return worldName != null && worldBlacklist.contains(worldName.toLowerCase(Locale.ROOT));
    }

    public int lifetimeFor(Material material) {
        return itemLifetimes.getOrDefault(material, defaultLifetimeSeconds);
    }

    public Component parse(String raw, TagResolver... resolvers) {
        return MM.deserialize(raw, resolvers);
    }

    public Component parsePrefixed(String raw, TagResolver... resolvers) {
        return MM.deserialize(prefix + raw, resolvers);
    }

    public String formatTime(int seconds) {
        int safe = Math.max(0, seconds);
        if (!useMmssFormat) {
            return safe + "с";
        }
        int mins = safe / 60;
        int secs = safe % 60;
        if (mins <= 0) {
            return secs + "с";
        }
        return secs < 10 ? (mins + ":0" + secs) : (mins + ":" + secs);
    }

    private static Particle resolveParticle(String name, Logger logger) {
        if (name == null || name.isBlank()) {
            return Particle.CRIT;
        }
        String trimmed = name.trim();
        NamespacedKey key = NamespacedKey.fromString(trimmed.toLowerCase(Locale.ROOT));
        if (key != null) {
            Particle matched = Registry.PARTICLE_TYPE.get(key);
            if (matched != null) {
                return matched;
            }
        }
        try {
            return Particle.valueOf(trimmed.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            logger.warning("Неизвестный партикл '" + name + "', используется CRIT.");
            return Particle.CRIT;
        }
    }

    private static Sound resolveSound(String name, Logger logger) {
        if (name == null || name.isBlank()) {
            return Sound.ENTITY_ITEM_PICKUP;
        }
        String trimmed = name.trim().toLowerCase(Locale.ROOT);
        NamespacedKey direct = NamespacedKey.fromString(trimmed);
        if (direct != null) {
            Sound matched = Registry.SOUNDS.get(direct);
            if (matched != null) {
                return matched;
            }
        }
        NamespacedKey dotted = NamespacedKey.minecraft(trimmed.replace('_', '.'));
        Sound matched = Registry.SOUNDS.get(dotted);
        if (matched != null) {
            return matched;
        }
        logger.warning("Неизвестный звук '" + name + "', используется entity.item.pickup.");
        return Sound.ENTITY_ITEM_PICKUP;
    }
}
