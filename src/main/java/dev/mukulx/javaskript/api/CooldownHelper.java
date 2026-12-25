package dev.mukulx.javaskript.api;

import dev.mukulx.javaskript.JavaSkriptPlugin;
import dev.mukulx.javaskript.util.ServerUtil;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

/**
 * Thread-safe, memory-leak-free cooldown and rate-limiting helper.
 *
 * <p>Supports: - Per-player and global/system cooldowns - Precise millisecond, second, and Duration
 * queries - Normalized progress calculation (0.0 to 1.0) - Animated visual Action Bar progress bars
 * with auto-expiration - Expired keys purged every few minutes as new cooldowns are set
 */
public class CooldownHelper {

  private final JavaSkriptPlugin plugin;
  private final String scriptKey;
  private final Map<UUID, Map<String, CooldownEntry>> playerCooldowns = new ConcurrentHashMap<>();
  private final Map<String, CooldownEntry> globalCooldowns = new ConcurrentHashMap<>();
  private final Map<String, Object> activeTickerTasks = new ConcurrentHashMap<>();
  private static final long PURGE_INTERVAL_MILLIS = TimeUnit.MINUTES.toMillis(5);
  private final AtomicLong lastPurge = new AtomicLong(System.currentTimeMillis());

  public CooldownHelper(JavaSkriptPlugin plugin, String scriptKey) {
    this.plugin = plugin;
    this.scriptKey = scriptKey != null ? scriptKey : "unknown";
  }

  // ==========================================
  // Player Cooldowns
  // ==========================================

  public void set(Player player, String key, Duration duration) {
    if (player == null) return;
    set(player.getUniqueId(), key, duration.toMillis());
  }

  public void set(Player player, String key, long time, TimeUnit unit) {
    if (player == null) return;
    set(player.getUniqueId(), key, unit.toMillis(time));
  }

  public void set(Player player, String key, long millis) {
    if (player == null) return;
    set(player.getUniqueId(), key, millis);
  }

  public void set(UUID uuid, String key, Duration duration) {
    set(uuid, key, duration.toMillis());
  }

  public void set(UUID uuid, String key, long millis) {
    if (uuid == null || key == null || millis <= 0) return;
    long now = System.currentTimeMillis();
    CooldownEntry entry = new CooldownEntry(now, now + millis);
    // Inside compute, so a purge dropping this player's empty map cannot discard the new entry
    playerCooldowns.compute(
        uuid,
        (id, cooldowns) -> {
          Map<String, CooldownEntry> map =
              cooldowns != null ? cooldowns : new ConcurrentHashMap<>();
          map.put(key.toLowerCase(Locale.ROOT), entry);
          return map;
        });
    purgeIfDue(now);
  }

  public boolean isOnCooldown(Player player, String key) {
    if (player == null) return false;
    return isOnCooldown(player.getUniqueId(), key);
  }

  public boolean isOnCooldown(UUID uuid, String key) {
    if (uuid == null || key == null) return false;
    Map<String, CooldownEntry> map = playerCooldowns.get(uuid);
    if (map == null) return false;
    String normalizedKey = key.toLowerCase(Locale.ROOT);
    CooldownEntry entry = map.get(normalizedKey);
    if (entry == null) return false;
    if (entry.isExpired()) {
      removeEntry(uuid, normalizedKey, entry);
      return false;
    }
    return true;
  }

  public long getRemainingMillis(Player player, String key) {
    if (player == null) return 0;
    return getRemainingMillis(player.getUniqueId(), key);
  }

  public long getRemainingMillis(UUID uuid, String key) {
    if (uuid == null || key == null) return 0;
    Map<String, CooldownEntry> map = playerCooldowns.get(uuid);
    if (map == null) return 0;
    String normalizedKey = key.toLowerCase(Locale.ROOT);
    CooldownEntry entry = map.get(normalizedKey);
    if (entry == null) {
      return 0;
    }
    if (entry.isExpired()) {
      removeEntry(uuid, normalizedKey, entry);
      return 0;
    }
    return entry.remainingMillis();
  }

  public long getRemainingSeconds(Player player, String key) {
    return Math.max(0, (getRemainingMillis(player, key) + 999) / 1000);
  }

  public long getRemainingSeconds(UUID uuid, String key) {
    return Math.max(0, (getRemainingMillis(uuid, key) + 999) / 1000);
  }

  public Duration getRemaining(Player player, String key) {
    return Duration.ofMillis(getRemainingMillis(player, key));
  }

  public Duration getRemaining(UUID uuid, String key) {
    return Duration.ofMillis(getRemainingMillis(uuid, key));
  }

  /**
   * Progress of the cooldown from 0.0 (just started) to 1.0 (completed).
   *
   * @return progress value between 0.0 and 1.0
   */
  public double getProgress(Player player, String key) {
    if (player == null) return 1.0;
    return getProgress(player.getUniqueId(), key);
  }

  public double getProgress(UUID uuid, String key) {
    if (uuid == null || key == null) return 1.0;
    Map<String, CooldownEntry> map = playerCooldowns.get(uuid);
    if (map == null) return 1.0;
    CooldownEntry entry = map.get(key.toLowerCase(Locale.ROOT));
    if (entry == null) return 1.0;
    return entry.progress();
  }

  public void reset(Player player, String key) {
    if (player == null) return;
    reset(player.getUniqueId(), key);
  }

  public void reset(UUID uuid, String key) {
    if (uuid == null || key == null) return;
    removeEntry(uuid, key.toLowerCase(Locale.ROOT), null);
  }

  /**
   * Remove a cooldown, and the player's map once it is empty, as one step. With an expected entry,
   * a cooldown set again in the meantime is kept.
   */
  private void removeEntry(UUID uuid, String key, CooldownEntry expected) {
    playerCooldowns.computeIfPresent(
        uuid,
        (id, cooldowns) -> {
          if (expected == null) {
            cooldowns.remove(key);
          } else {
            cooldowns.remove(key, expected);
          }
          return cooldowns.isEmpty() ? null : cooldowns;
        });
  }

  public void resetAll(Player player) {
    if (player == null) return;
    playerCooldowns.remove(player.getUniqueId());
  }

  public void resetAll(UUID uuid) {
    if (uuid == null) return;
    playerCooldowns.remove(uuid);
  }

  // ==========================================
  // Global / System Cooldowns
  // ==========================================

  public void setGlobal(String key, Duration duration) {
    setGlobal(key, duration.toMillis());
  }

  public void setGlobal(String key, long time, TimeUnit unit) {
    setGlobal(key, unit.toMillis(time));
  }

  public void setGlobal(String key, long millis) {
    if (key == null || millis <= 0) return;
    long now = System.currentTimeMillis();
    globalCooldowns.put(key.toLowerCase(Locale.ROOT), new CooldownEntry(now, now + millis));
    purgeIfDue(now);
  }

  public boolean isGlobalOnCooldown(String key) {
    if (key == null) return false;
    String normalized = key.toLowerCase(Locale.ROOT);
    CooldownEntry entry = globalCooldowns.get(normalized);
    if (entry == null) return false;
    if (entry.isExpired()) {
      globalCooldowns.remove(normalized, entry);
      return false;
    }
    return true;
  }

  public long getGlobalRemainingMillis(String key) {
    if (key == null) return 0;
    String normalized = key.toLowerCase(Locale.ROOT);
    CooldownEntry entry = globalCooldowns.get(normalized);
    if (entry == null) {
      return 0;
    }
    if (entry.isExpired()) {
      globalCooldowns.remove(normalized, entry);
      return 0;
    }
    return entry.remainingMillis();
  }

  public long getGlobalRemainingSeconds(String key) {
    return Math.max(0, (getGlobalRemainingMillis(key) + 999) / 1000);
  }

  public void resetGlobal(String key) {
    if (key == null) return;
    globalCooldowns.remove(key.toLowerCase(Locale.ROOT));
  }

  // ==========================================
  // Visual Action Bar Progress Ticker
  // ==========================================

  /**
   * Automatically display an animated action-bar progress bar on the player's screen until the
   * cooldown expires, then shows a brief ready confirmation!
   */
  public void startActionBarTicker(Player player, String key, String displayName) {
    if (player == null || !player.isOnline()) return;
    String tickerKey = player.getUniqueId() + ":" + key.toLowerCase(Locale.ROOT);

    // Cancel existing ticker if running
    cancelTicker(tickerKey);

    Runnable ticker =
        new Runnable() {
          @Override
          public void run() {
            if (!player.isOnline()) {
              cancelTicker(tickerKey);
              return;
            }

            if (!isOnCooldown(player, key)) {
              player.sendActionBar(
                  Component.text("✔ ", NamedTextColor.GREEN)
                      .append(
                          Component.text(displayName, NamedTextColor.GREEN, TextDecoration.BOLD))
                      .append(Component.text(" Ready to use!", NamedTextColor.GREEN)));
              cancelTicker(tickerKey);
              return;
            }

            double progress = getProgress(player, key);
            double remainingSec = getRemainingMillis(player, key) / 1000.0;
            player.sendActionBar(
                Component.text(displayName, NamedTextColor.YELLOW)
                    .append(Component.text(" [", NamedTextColor.DARK_GRAY))
                    .append(renderProgressBar(progress, 15))
                    .append(Component.text("] ", NamedTextColor.DARK_GRAY))
                    .append(
                        Component.text(
                            String.format("%.1fs", remainingSec), NamedTextColor.WHITE)));
          }
        };

    if (ServerUtil.isFolia()) {
      try {
        // Null when the player has already left
        Object task = player.getScheduler().runAtFixedRate(plugin, t -> ticker.run(), null, 1L, 4L);
        if (task != null) {
          activeTickerTasks.put(tickerKey, task);
        }
      } catch (RuntimeException e) {
        plugin
            .getLogger()
            .warning(
                "[" + scriptKey + "] Could not start the cooldown ticker for " + key + ": " + e);
      }
    } else {
      BukkitTask task = Bukkit.getScheduler().runTaskTimer(plugin, ticker, 1L, 4L);
      activeTickerTasks.put(tickerKey, task);
    }
  }

  private void cancelTicker(String tickerKey) {
    Object task = activeTickerTasks.remove(tickerKey);
    if (task instanceof BukkitTask bt) {
      bt.cancel();
    } else if (task != null) {
      try {
        task.getClass().getMethod("cancel").invoke(task);
      } catch (Exception ignored) {
      }
    }
  }

  private Component renderProgressBar(double progress, int totalBars) {
    int filled = (int) Math.round(progress * totalBars);
    filled = Math.max(0, Math.min(totalBars, filled));
    int empty = totalBars - filled;
    return Component.text("■".repeat(filled), NamedTextColor.GREEN)
        .append(Component.text("□".repeat(empty), NamedTextColor.GRAY));
  }

  // ==========================================
  // Cleanup & Lifecycle
  // ==========================================

  /** Remove every expired cooldown, including those of players who never come back. */
  public void purgeExpired() {
    long now = System.currentTimeMillis();
    for (UUID uuid : playerCooldowns.keySet()) {
      playerCooldowns.computeIfPresent(
          uuid,
          (id, cooldowns) -> {
            cooldowns.values().removeIf(e -> now >= e.expireTimeMillis);
            return cooldowns.isEmpty() ? null : cooldowns;
          });
    }
    globalCooldowns.values().removeIf(e -> now >= e.expireTimeMillis);
  }

  private void purgeIfDue(long now) {
    long last = lastPurge.get();
    if (now - last >= PURGE_INTERVAL_MILLIS && lastPurge.compareAndSet(last, now)) {
      purgeExpired();
    }
  }

  /** Clears all cooldowns and cancels all active ticker tasks. Called on script unload. */
  public void cleanup() {
    for (Object task : activeTickerTasks.values()) {
      if (task instanceof BukkitTask bt) {
        bt.cancel();
      } else if (task != null) {
        try {
          task.getClass().getMethod("cancel").invoke(task);
        } catch (Exception ignored) {
        }
      }
    }
    activeTickerTasks.clear();
    playerCooldowns.clear();
    globalCooldowns.clear();
  }

  // ==========================================
  // Internal Record
  // ==========================================

  private static class CooldownEntry {
    final long startTimeMillis;
    final long expireTimeMillis;

    CooldownEntry(long startTimeMillis, long expireTimeMillis) {
      this.startTimeMillis = startTimeMillis;
      this.expireTimeMillis = expireTimeMillis;
    }

    boolean isExpired() {
      return System.currentTimeMillis() >= expireTimeMillis;
    }

    long remainingMillis() {
      return Math.max(0, expireTimeMillis - System.currentTimeMillis());
    }

    double progress() {
      long total = expireTimeMillis - startTimeMillis;
      if (total <= 0) return 1.0;
      long elapsed = System.currentTimeMillis() - startTimeMillis;
      return Math.min(1.0, Math.max(0.0, (double) elapsed / total));
    }
  }
}
