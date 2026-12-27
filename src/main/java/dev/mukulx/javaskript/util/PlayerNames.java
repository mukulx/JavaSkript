package dev.mukulx.javaskript.util;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

/**
 * Names of players who may be offline. The server reads the file of an offline player each time it
 * is asked for the name, too slow for a placeholder or a tab completion.
 */
public final class PlayerNames {

  private static final long LIFETIME = TimeUnit.MINUTES.toNanos(5);
  private static final int MOST = 4096;
  private static final Map<UUID, Known> KNOWN = new ConcurrentHashMap<>();

  private record Known(String name, long since) {}

  private PlayerNames() {}

  /** The last known name of a player, or null if they never joined. */
  public static String get(UUID uuid) {
    Player online = Bukkit.getPlayer(uuid);
    if (online != null) {
      KNOWN.remove(uuid); // they may have joined with a new name
      return online.getName();
    }
    long now = System.nanoTime();
    Known known = KNOWN.get(uuid);
    if (known == null || now - known.since > LIFETIME) {
      if (KNOWN.size() >= MOST) {
        KNOWN.clear();
      }
      known = new Known(Bukkit.getOfflinePlayer(uuid).getName(), now);
      KNOWN.put(uuid, known);
    }
    return known.name;
  }
}
