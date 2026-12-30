package dev.mukulx.javaskript.api.hologram;

import dev.mukulx.javaskript.JavaSkriptPlugin;
import dev.mukulx.javaskript.util.ServerUtil;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.plugin.IllegalPluginAccessException;

/** Handles entities that may be in another region of Folia, or on their way to one. */
final class HologramEntities {

  private HologramEntities() {}

  /** Whether the entity can be used right now, on this thread. */
  static boolean isHere(Entity entity) {
    return entity != null && isOwned(entity) && entity.isValid();
  }

  /** Not on Folia if it is in another region, or on its way to one. */
  private static boolean isOwned(Entity entity) {
    return !ServerUtil.isFolia() || Bukkit.isOwnedByCurrentRegion(entity);
  }

  /** Whether it is anywhere, so no new one is needed. */
  static boolean exists(Entity entity) {
    return tryRun(entity, here -> {});
  }

  /** Run now if the entity is here, else once it has arrived. Never for one that is gone. */
  static <E extends Entity> void run(E entity, Consumer<E> action) {
    tryRun(entity, action);
  }

  /**
   * @return false if the entity is gone, or its chunk is about to unload
   */
  static <E extends Entity> boolean tryRun(E entity, Consumer<E> action) {
    if (entity == null) {
      return false;
    }
    if (isOwned(entity)) {
      if (entity.isValid()) {
        action.accept(entity);
        return true;
      }
      return false;
    }
    return onItsThread(entity, () -> tryRun(entity, action));
  }

  private static boolean onItsThread(Entity entity, Runnable action) {
    JavaSkriptPlugin plugin = JavaSkriptPlugin.getInstance();
    try {
      return entity.getScheduler().run(plugin, task -> action.run(), null) != null;
    } catch (IllegalPluginAccessException e) {
      plugin.debug("Leaving a hologram to the server shutdown: " + e.getMessage());
      return false;
    }
  }

  /** Folia only supports async teleports; on Paper this completes at once for loaded chunks. */
  static void teleport(Entity entity, Location location) {
    run(entity, here -> here.teleportAsync(location));
  }

  /** Also one that is not valid: it would come back if its chunk does not unload after all. */
  static void remove(Entity entity) {
    if (entity == null) {
      return;
    }
    if (isOwned(entity)) {
      entity.remove();
    } else {
      onItsThread(entity, () -> remove(entity));
    }
  }
}
