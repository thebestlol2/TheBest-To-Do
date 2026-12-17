package fun.vanillaland.cleaner;

import org.bukkit.entity.Item;

/**
 * State tracked for a currently loaded dropped item entity.
 */
public final class TrackedItem {

    private final Item item;
    private final int initialLifetime;
    private int remainingSeconds;
    private int lastRenderedSeconds = Integer.MIN_VALUE;
    private int lastRenderedAmount = Integer.MIN_VALUE;
    private boolean lastVisible = false;

    public TrackedItem(Item item, int initialLifetime, int remainingSeconds) {
        this.item = item;
        this.initialLifetime = Math.max(1, initialLifetime);
        this.remainingSeconds = Math.max(0, remainingSeconds);
    }

    public Item getItem() {
        return item;
    }

    public int getInitialLifetime() {
        return initialLifetime;
    }

    public int getRemainingSeconds() {
        return remainingSeconds;
    }

    public void setRemainingSeconds(int remainingSeconds) {
        this.remainingSeconds = Math.max(0, remainingSeconds);
    }

    public int decrementAndGet() {
        if (remainingSeconds > 0) {
            remainingSeconds--;
        }
        return remainingSeconds;
    }

    public boolean needsRenderUpdate(int seconds, int amount, boolean visible) {
        if (!visible) {
            return lastVisible;
        }
        return !lastVisible || lastRenderedSeconds != seconds || lastRenderedAmount != amount;
    }

    public void markRendered(int seconds, int amount, boolean visible) {
        this.lastRenderedSeconds = seconds;
        this.lastRenderedAmount = amount;
        this.lastVisible = visible;
    }
}
