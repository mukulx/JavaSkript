package dev.mukulx.javaskript.api.hologram;

import dev.mukulx.javaskript.JavaSkriptPlugin;
import dev.mukulx.javaskript.util.ServerUtil;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.world.ChunkLoadEvent;

/**
 * Brings holograms back when their chunk loads again. Their entities are not saved with the world,
 * so the server drops them as soon as the chunk unloads.
 */
public final class HologramChunkListener implements Listener {

  private record ChunkKey(UUID world, int x, int z) {}

  private static final Map<ChunkKey, Set<Hologram>> SPAWNED = new ConcurrentHashMap<>();

  private final JavaSkriptPlugin plugin;

  public HologramChunkListener(JavaSkriptPlugin plugin) {
    this.plugin = plugin;
  }

  static void track(Hologram hologram) {
    ChunkKey key = keyOf(hologram.getLocation());
    if (key != null) {
      SPAWNED.compute(
          key,
          (k, holograms) -> {
            Set<Hologram> set = holograms != null ? holograms : ConcurrentHashMap.newKeySet();
            set.add(hologram);
            return set;
          });
    }
  }

  static void untrack(Hologram hologram) {
    ChunkKey key = keyOf(hologram.getLocation());
    if (key != null) {
      SPAWNED.computeIfPresent(
          key,
          (k, holograms) -> {
            holograms.remove(hologram);
            return holograms.isEmpty() ? null : holograms;
          });
    } else {
      // Its world is gone, and the chunk can no longer be worked out from the location
      SPAWNED.values().forEach(holograms -> holograms.remove(hologram));
    }
  }

  private static ChunkKey keyOf(Location location) {
    if (location == null || !location.isWorldLoaded()) {
      return null;
    }
    return new ChunkKey(
        location.getWorld().getUID(), location.getBlockX() >> 4, location.getBlockZ() >> 4);
  }

  @EventHandler(priority = EventPriority.MONITOR)
  public void onChunkLoad(ChunkLoadEvent event) {
    Set<Hologram> holograms =
        SPAWNED.get(
            new ChunkKey(
                event.getWorld().getUID(), event.getChunk().getX(), event.getChunk().getZ()));
    if (holograms == null) {
      return;
    }
    for (Hologram hologram : holograms) {
      Location location = hologram.getLocation();
      // One tick later, when the chunk is completely available
      Runnable restore =
          () -> {
            if (hologram.isSpawned() && location.isWorldLoaded() && location.isChunkLoaded()) {
              hologram.restore();
            }
          };
      if (ServerUtil.isFolia()) {
        Bukkit.getRegionScheduler().runDelayed(plugin, location, task -> restore.run(), 1L);
      } else {
        Bukkit.getScheduler().runTask(plugin, restore);
      }
    }
  }
}
