package dev.mukulx.javaskript.api.mannequin;

import dev.mukulx.javaskript.JavaSkriptPlugin;
import dev.mukulx.javaskript.util.ServerUtil;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.Bukkit;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;

/** Which players can see a mannequin: everyone except some, or nobody except some. */
final class MannequinVisibility {

  private final Set<UUID> exceptions = ConcurrentHashMap.newKeySet();
  private volatile boolean hiddenByDefault = false;

  boolean canSee(UUID player) {
    return hiddenByDefault == exceptions.contains(player);
  }

  boolean isException(UUID player) {
    return exceptions.contains(player);
  }

  void show(UUID player) {
    if (hiddenByDefault) {
      exceptions.add(player);
    } else {
      exceptions.remove(player);
    }
  }

  void hide(UUID player) {
    if (hiddenByDefault) {
      exceptions.remove(player);
    } else {
      exceptions.add(player);
    }
  }

  void hideByDefault(boolean hidden) {
    if (hiddenByDefault != hidden) {
      exceptions.clear();
      hiddenByDefault = hidden;
    }
  }

  /** Apply everything to an entity, which starts out visible to all players. */
  void applyTo(JavaSkriptPlugin plugin, Entity entity) {
    entity.setVisibleByDefault(!hiddenByDefault);
    for (UUID id : exceptions) {
      Player player = Bukkit.getPlayer(id);
      if (player != null) {
        applyTo(plugin, entity, player);
      }
    }
  }

  void applyTo(JavaSkriptPlugin plugin, Entity entity, Player player) {
    // Without waiting if possible, or the player would see the entity for a moment
    ServerUtil.runNowForPlayer(
        plugin,
        player,
        () -> {
          if (canSee(player.getUniqueId())) {
            player.showEntity(plugin, entity);
          } else {
            player.hideEntity(plugin, entity);
          }
        });
  }
}
