package fun.vanillaland.cleaner;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Optimized ground-item cleaner and hologram countdown plugin for VanillaLand.
 */
public final class VanillaCleanerPlugin extends JavaPlugin {

    private final Map<UUID, TrackedItem> trackedItems = new HashMap<>();
    private NamespacedKey remainingKey;
    private CleanerConfig cleanerConfig;
    private BukkitTask tickTask;

    private long totalCleaned = 0L;
    private long totalOverflowCleaned = 0L;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        this.remainingKey = new NamespacedKey(this, "remaining_seconds");
        this.cleanerConfig = CleanerConfig.load(getConfig(), getLogger());

        getServer().getPluginManager().registerEvents(new ItemListener(this), this);

        PluginCommand cmd = getCommand("vanillacleaner");
        if (cmd != null) {
            CleanerCommand handler = new CleanerCommand(this);
            cmd.setExecutor(handler);
            cmd.setTabCompleter(handler);
        }

        scanLoadedWorlds();
        startTicker();

        getLogger().info("VanillaCleaner v" + getPluginMeta().getVersion()
                + " включён (кд по умолчанию: " + cleanerConfig.defaultLifetimeSeconds + " сек).");
    }

    @Override
    public void onDisable() {
        if (tickTask != null) {
            tickTask.cancel();
            tickTask = null;
        }
        for (TrackedItem tracked : trackedItems.values()) {
            Item item = tracked.getItem();
            if (item.isValid() && !item.isDead()) {
                saveRemainingToPdc(item, tracked.getRemainingSeconds());
                hideHologram(item);
            }
        }
        trackedItems.clear();
    }

    public CleanerConfig getCleanerConfig() {
        return cleanerConfig;
    }

    public void reloadCleaner() {
        reloadConfig();
        this.cleanerConfig = CleanerConfig.load(getConfig(), getLogger());

        for (TrackedItem tracked : trackedItems.values()) {
            Item item = tracked.getItem();
            if (item.isValid() && !item.isDead()) {
                hideHologram(item);
            }
        }
        trackedItems.clear();
        scanLoadedWorlds();
    }

    public int getTrackedCount() {
        return trackedItems.size();
    }

    public long getTotalCleaned() {
        return totalCleaned;
    }

    public long getTotalOverflowCleaned() {
        return totalOverflowCleaned;
    }

    /**
     * Registers a newly spawned or loaded item without ever flashing the vanilla item name.
     */
    public void trackItem(Item item, boolean checkChunkOverflow) {
        if (item == null || item.isDead() || !item.isValid()) {
            return;
        }
        World world = item.getWorld();
        if (cleanerConfig.isBlacklistedWorld(world.getName())) {
            hideHologram(item);
            trackedItems.remove(item.getUniqueId());
            return;
        }

        int lifetime = cleanerConfig.lifetimeFor(item.getItemStack().getType());
        if (lifetime <= 0) {
            hideHologram(item);
            trackedItems.remove(item.getUniqueId());
            return;
        }

        int remaining = readRemainingFromPdc(item);
        if (remaining <= 0) {
            remaining = lifetime;
        } else {
            remaining = Math.min(remaining, lifetime);
        }
        clearRemainingFromPdc(item);

        TrackedItem tracked = new TrackedItem(item, lifetime, remaining);
        trackedItems.put(item.getUniqueId(), tracked);

        // Render or hide immediately on spawn BEFORE any tick occurs so vanilla item name never flashes.
        updateHologram(tracked, item.getItemStack().getAmount());

        if (checkChunkOverflow && cleanerConfig.maxItemsPerChunk > 0) {
            enforceChunkLimit(item.getChunk());
        }
    }

    public void untrackItem(Item item, boolean clearCustomName) {
        if (item == null) {
            return;
        }
        trackedItems.remove(item.getUniqueId());
        if (clearCustomName) {
            hideHologram(item);
        }
    }

    public void handleChunkLoad(Chunk chunk) {
        if (cleanerConfig.isBlacklistedWorld(chunk.getWorld().getName())) {
            return;
        }
        for (Entity entity : chunk.getEntities()) {
            if (entity instanceof Item item) {
                trackItem(item, false);
            }
        }
    }

    public void handleChunkUnload(Chunk chunk) {
        for (Entity entity : chunk.getEntities()) {
            if (entity instanceof Item item) {
                TrackedItem tracked = trackedItems.remove(item.getUniqueId());
                if (tracked != null) {
                    saveRemainingToPdc(item, tracked.getRemainingSeconds());
                    hideHologram(item);
                }
            }
        }
    }

    public void handleItemMerge(Item dying, Item target) {
        TrackedItem dyingTracked = trackedItems.remove(dying.getUniqueId());
        TrackedItem targetTracked = trackedItems.get(target.getUniqueId());
        if (targetTracked == null) {
            trackItem(target, false);
            targetTracked = trackedItems.get(target.getUniqueId());
        }
        if (targetTracked != null) {
            if (dyingTracked != null && dyingTracked.getRemainingSeconds() > targetTracked.getRemainingSeconds()) {
                targetTracked.setRemainingSeconds(dyingTracked.getRemainingSeconds());
            }
            int mergedAmount = Math.min(
                    target.getItemStack().getMaxStackSize(),
                    target.getItemStack().getAmount() + dying.getItemStack().getAmount()
            );
            updateHologram(targetTracked, mergedAmount);
        }
    }

    public TrackedItem getTracked(UUID uuid) {
        return trackedItems.get(uuid);
    }

    public int clearAll(World onlyWorld) {
        int removed = 0;
        for (World world : Bukkit.getWorlds()) {
            if (onlyWorld != null && !world.equals(onlyWorld)) {
                continue;
            }
            if (onlyWorld == null && cleanerConfig.isBlacklistedWorld(world.getName())) {
                continue;
            }
            for (Item item : world.getEntitiesByClass(Item.class)) {
                trackedItems.remove(item.getUniqueId());
                hideHologram(item);
                playClearEffects(item.getLocation());
                item.remove();
                removed++;
            }
        }
        totalCleaned += removed;
        return removed;
    }

    public int clearInRadius(Location center, double radius) {
        World world = center.getWorld();
        if (world == null) {
            return 0;
        }
        double radiusSq = radius * radius;
        int removed = 0;
        for (Item item : world.getEntitiesByClass(Item.class)) {
            if (item.getLocation().distanceSquared(center) <= radiusSq) {
                trackedItems.remove(item.getUniqueId());
                hideHologram(item);
                playClearEffects(item.getLocation());
                item.remove();
                removed++;
            }
        }
        totalCleaned += removed;
        return removed;
    }

    public List<ChunkLoadInfo> getTopChunks(int limit) {
        Map<Long, ChunkAccumulator> counts = new HashMap<>();
        for (TrackedItem tracked : trackedItems.values()) {
            Item item = tracked.getItem();
            if (!item.isValid() || item.isDead()) {
                continue;
            }
            Location loc = item.getLocation();
            int cx = loc.getBlockX() >> 4;
            int cz = loc.getBlockZ() >> 4;
            long key = (((long) cx) << 32) ^ (cz & 0xffffffffL) ^ (((long) loc.getWorld().getUID().hashCode()) << 48);
            ChunkAccumulator acc = counts.get(key);
            if (acc == null) {
                acc = new ChunkAccumulator(loc.getWorld().getName(), cx, cz);
                counts.put(key, acc);
            }
            acc.count++;
        }
        List<ChunkAccumulator> list = new ArrayList<>(counts.values());
        list.sort(Comparator.comparingInt((ChunkAccumulator a) -> a.count).reversed());
        List<ChunkLoadInfo> result = new ArrayList<>(Math.min(limit, list.size()));
        for (int i = 0; i < Math.min(limit, list.size()); i++) {
            ChunkAccumulator a = list.get(i);
            result.add(new ChunkLoadInfo(a.world, a.cx, a.cz, a.count));
        }
        return result;
    }

    private void scanLoadedWorlds() {
        for (World world : Bukkit.getWorlds()) {
            if (cleanerConfig.isBlacklistedWorld(world.getName())) {
                continue;
            }
            for (Chunk chunk : world.getLoadedChunks()) {
                handleChunkLoad(chunk);
            }
        }
    }

    private void startTicker() {
        this.tickTask = getServer().getScheduler().runTaskTimer(this, this::tick, 20L, 20L);
    }

    private void tick() {
        if (trackedItems.isEmpty()) {
            return;
        }
        Iterator<Map.Entry<UUID, TrackedItem>> it = trackedItems.entrySet().iterator();
        while (it.hasNext()) {
            TrackedItem tracked = it.next().getValue();
            Item item = tracked.getItem();

            // Never touch or load unloaded chunks; evict dead or invalid references immediately.
            if (item == null || item.isDead() || !item.isValid()) {
                it.remove();
                continue;
            }

            int remaining = tracked.decrementAndGet();
            if (remaining <= 0) {
                playClearEffects(item.getLocation());
                hideHologram(item);
                item.remove();
                it.remove();
                totalCleaned++;
                continue;
            }

            updateHologram(tracked, item.getItemStack().getAmount());
        }
    }

    private void updateHologram(TrackedItem tracked, int amount) {
        Item item = tracked.getItem();
        int remaining = tracked.getRemainingSeconds();

        boolean shouldShow = cleanerConfig.hologramEnabled
                && (cleanerConfig.showOnlyLastSeconds <= 0 || remaining <= cleanerConfig.showOnlyLastSeconds)
                && hasNearbyPlayer(item.getLocation(), cleanerConfig.viewDistanceSquared);

        if (!tracked.needsRenderUpdate(remaining, amount, shouldShow)) {
            return;
        }

        if (!shouldShow) {
            hideHologram(item);
            tracked.markRendered(remaining, amount, false);
            return;
        }

        String template = amount <= 1 ? cleanerConfig.formatSingle : cleanerConfig.formatStack;
        Component text = cleanerConfig.parse(
                template,
                Placeholder.unparsed("time", cleanerConfig.formatTime(remaining)),
                Placeholder.unparsed("amount", String.valueOf(amount))
        );

        // CRITICAL: Always assign customName BEFORE enabling customNameVisible so vanilla item name never flashes.
        item.customName(text);
        if (!item.isCustomNameVisible()) {
            item.setCustomNameVisible(true);
        }
        tracked.markRendered(remaining, amount, true);
    }

    private void enforceChunkLimit(Chunk chunk) {
        int limit = cleanerConfig.maxItemsPerChunk;
        if (limit <= 0) {
            return;
        }
        List<Item> candidates = new ArrayList<>();
        int totalInChunk = 0;

        for (Entity entity : chunk.getEntities()) {
            if (entity instanceof Item item && item.isValid() && !item.isDead()) {
                totalInChunk++;
                if (!isProtectedOnOverflow(item.getItemStack())) {
                    candidates.add(item);
                }
            }
        }

        int excess = totalInChunk - limit;
        if (excess <= 0 || candidates.isEmpty()) {
            return;
        }

        // Remove oldest unprotected drops first.
        candidates.sort((a, b) -> {
            TrackedItem ta = trackedItems.get(a.getUniqueId());
            TrackedItem tb = trackedItems.get(b.getUniqueId());
            int ra = ta != null ? ta.getRemainingSeconds() : Integer.MAX_VALUE;
            int rb = tb != null ? tb.getRemainingSeconds() : Integer.MAX_VALUE;
            int cmp = Integer.compare(ra, rb);
            return cmp != 0 ? cmp : Integer.compare(b.getTicksLived(), a.getTicksLived());
        });

        int toRemove = Math.min(excess, candidates.size());
        for (int i = 0; i < toRemove; i++) {
            Item victim = candidates.get(i);
            trackedItems.remove(victim.getUniqueId());
            hideHologram(victim);
            victim.remove();
            totalCleaned++;
            totalOverflowCleaned++;
        }
    }

    private boolean isProtectedOnOverflow(ItemStack stack) {
        if (cleanerConfig.protectedMaterials.contains(stack.getType())) {
            return true;
        }
        if (cleanerConfig.protectNamedOnOverflow && stack.hasItemMeta()) {
            ItemMeta meta = stack.getItemMeta();
            return meta != null && meta.hasDisplayName();
        }
        return false;
    }

    private void playClearEffects(Location loc) {
        World world = loc.getWorld();
        if (world == null || world.getPlayers().isEmpty()) {
            return;
        }
        if (cleanerConfig.particlesEnabled && hasNearbyPlayer(loc, cleanerConfig.particleRadiusSquared)) {
            world.spawnParticle(
                    cleanerConfig.particleType,
                    loc.getX(), loc.getY() + 0.18, loc.getZ(),
                    cleanerConfig.particleCount,
                    0.12, 0.12, 0.12, 0.02
            );
        }
        if (cleanerConfig.soundEnabled) {
            double radSq = cleanerConfig.soundRadiusSquared;
            List<Player> players = world.getPlayers();
            for (int i = 0; i < players.size(); i++) {
                Player p = players.get(i);
                if (p.getLocation().distanceSquared(loc) <= radSq) {
                    p.playSound(loc, cleanerConfig.sound, SoundCategory.AMBIENT,
                            cleanerConfig.soundVolume, cleanerConfig.soundPitch);
                }
            }
        }
    }

    private static boolean hasNearbyPlayer(Location loc, double radiusSquared) {
        if (radiusSquared <= 0.0) {
            return true;
        }
        World world = loc.getWorld();
        if (world == null) {
            return false;
        }
        List<Player> players = world.getPlayers();
        for (int i = 0; i < players.size(); i++) {
            if (players.get(i).getLocation().distanceSquared(loc) <= radiusSquared) {
                return true;
            }
        }
        return false;
    }

    private static void hideHologram(Item item) {
        if (item.isCustomNameVisible()) {
            item.setCustomNameVisible(false);
        }
        if (item.customName() != null) {
            item.customName(null);
        }
    }

    private void saveRemainingToPdc(Item item, int remaining) {
        PersistentDataContainer pdc = item.getPersistentDataContainer();
        pdc.set(remainingKey, PersistentDataType.INTEGER, Math.max(1, remaining));
    }

    private int readRemainingFromPdc(Item item) {
        Integer val = item.getPersistentDataContainer().get(remainingKey, PersistentDataType.INTEGER);
        return val != null ? val : -1;
    }

    private void clearRemainingFromPdc(Item item) {
        item.getPersistentDataContainer().remove(remainingKey);
    }

    public record ChunkLoadInfo(String world, int cx, int cz, int count) {
    }

    private static final class ChunkAccumulator {
        final String world;
        final int cx;
        final int cz;
        int count;

        ChunkAccumulator(String world, int cx, int cz) {
            this.world = world;
            this.cx = cx;
            this.cz = cz;
        }
    }
}
