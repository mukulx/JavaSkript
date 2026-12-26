package dev.mukulx.javaskript.api.advancement;

import java.lang.reflect.Field;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;

/** Removes advancements completely, so that one with the same key can be registered again. */
public final class AdvancementRemover {

  private AdvancementRemover() {}

  /**
   * Remove an advancement.
   *
   * @return true if the server had it
   */
  public static synchronized boolean remove(NamespacedKey key) throws ReflectiveOperationException {
    boolean deleted = Bukkit.getUnsafe().removeAdvancement(key);
    return forget(key) || deleted;
  }

  // Bukkit only deletes the file. The loaded advancement stays until the server restarts, and
  // registering its key again is refused; there is no API to unload a single one.
  private static boolean forget(NamespacedKey key) throws ReflectiveOperationException {
    if (Bukkit.getAdvancement(key) == null) {
      return false;
    }
    Object server = call(Bukkit.getServer(), "getServer");
    Object manager = call(server, "getAdvancements");
    Field field = manager.getClass().getField("advancements");
    Map<Object, Object> remaining = new LinkedHashMap<>((Map<?, ?>) field.get(manager));
    Object id = null;
    for (Object loaded : remaining.keySet()) {
      if (loaded.toString().equals(key.toString())) {
        id = loaded;
        break;
      }
    }
    if (id == null) {
      return false;
    }
    remaining.remove(id);
    field.set(manager, Map.copyOf(remaining));

    Object tree = call(manager, "tree");
    // Removing a parent already took its children out of the tree
    if (tree.getClass().getMethod("get", id.getClass()).invoke(tree, id) != null) {
      tree.getClass().getMethod("remove", Set.class).invoke(tree, Set.of(id));
    }
    return true;
  }

  private static Object call(Object target, String method) throws ReflectiveOperationException {
    return target.getClass().getMethod(method).invoke(target);
  }
}
