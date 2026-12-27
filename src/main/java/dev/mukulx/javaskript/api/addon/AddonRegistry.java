package dev.mukulx.javaskript.api.addon;

import dev.mukulx.javaskript.JavaSkriptPlugin;
import dev.mukulx.javaskript.script.ScriptInstance;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Level;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.server.PluginDisableEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Keeps the addons of other plugins and what they inject into script fields. Everything has an
 * owner and goes away with it: injectors with their addon, addons with their plugin.
 */
public class AddonRegistry implements Listener {

  /** An enabled or waiting addon and what must be undone when it goes. */
  record Registration(JavaSkriptAddon addon, Plugin plugin, Deque<Runnable> cleanups) {}

  private record Injector(
      Registration addon, Plugin plugin, Class<?> type, String name, FieldInjector<?> provider) {}

  private final JavaSkriptPlugin plugin;
  private final Map<String, Registration> enabled = new LinkedHashMap<>(); // guarded by this
  private final Map<String, Registration> waiting = new LinkedHashMap<>(); // guarded by this
  private final List<Injector> injectors = new CopyOnWriteArrayList<>();
  private Registration enabling; // guarded by this

  public AddonRegistry(JavaSkriptPlugin plugin) {
    this.plugin = plugin;
  }

  /**
   * Register an addon and enable it, or let it wait for the addons it depends on. An addon that
   * fails to enable is not registered. A second addon with a name already in use is refused.
   *
   * @param addon The addon to register
   */
  public synchronized void registerAddon(JavaSkriptAddon addon) {
    if (addon == null || addon.getName() == null) return;
    String key = key(addon.getName());
    Registration existing = enabled.getOrDefault(key, waiting.get(key));
    if (existing != null) {
      if (existing.addon() == addon) return;
      if (existing.plugin() == null || existing.plugin().isEnabled()) {
        plugin
            .getLogger()
            .severe(
                "[Addon] "
                    + addon.getName()
                    + " was not registered: another addon already has that name");
        return;
      }
      unregisterAddon(existing.addon());
    }
    if (!runsOnThisVersion(addon)) {
      return;
    }
    waiting.put(key, new Registration(addon, ownerOf(addon), new ArrayDeque<>()));
    enableReady();
    if (waiting.containsKey(key)) {
      plugin
          .getLogger()
          .info(
              "[Addon] "
                  + addon.getName()
                  + " is waiting for "
                  + String.join(", ", missing(addon)));
    }
  }

  /**
   * Unregister an addon. Addons that depend on it are disabled first and wait for it to return.
   *
   * @param addon The addon to unregister
   */
  public synchronized void unregisterAddon(JavaSkriptAddon addon) {
    if (addon == null || addon.getName() == null) return;
    String key = key(addon.getName());
    if (holds(waiting, key, addon)) {
      waiting.remove(key);
    } else if (holds(enabled, key, addon)) {
      Registration registration = enabled.remove(key);
      for (Registration other : List.copyOf(enabled.values())) {
        String otherKey = key(other.addon().getName());
        if (enabled.containsKey(otherKey) && dependsOn(other.addon(), key)) {
          unregisterAddon(other.addon());
          waiting.put(
              otherKey, new Registration(other.addon(), other.plugin(), new ArrayDeque<>()));
        }
      }
      disable(registration);
    }
  }

  /** Every enabled addon. */
  public synchronized Collection<JavaSkriptAddon> getAddons() {
    return enabled.values().stream().map(Registration::addon).toList();
  }

  /** Addons that wait for another addon, with the names of the ones they still need. */
  public synchronized Map<JavaSkriptAddon, List<String>> getWaitingAddons() {
    Map<JavaSkriptAddon, List<String>> result = new LinkedHashMap<>();
    waiting.values().forEach(r -> result.put(r.addon(), missing(r.addon())));
    return result;
  }

  /**
   * Register a field injector by class type.
   *
   * @param type The class type to match
   * @param injector The provider
   */
  public <T> void registerInjector(Class<T> type, FieldInjector<T> injector) {
    if (type != null && injector != null) {
      addInjector(currentlyEnabling(), type, null, injector);
    }
  }

  /**
   * Register a field injector by field name (case-insensitive).
   *
   * @param fieldName The name of the field to match
   * @param injector The provider
   */
  public void registerInjector(String fieldName, FieldInjector<?> injector) {
    if (fieldName != null && injector != null) {
      addInjector(currentlyEnabling(), null, fieldName, injector);
    }
  }

  /**
   * Register a universal fallback injector that inspects all fields.
   *
   * @param injector The provider
   */
  public void registerUniversalInjector(FieldInjector<?> injector) {
    if (injector != null) {
      addInjector(currentlyEnabling(), null, null, injector);
    }
  }

  /** Remove an injector registered without an addon. */
  public void unregisterInjector(FieldInjector<?> injector) {
    injectors.removeIf(i -> i.provider() == injector);
  }

  void addInjector(Registration addon, Class<?> type, String name, FieldInjector<?> provider) {
    if (provider == null) {
      throw new IllegalArgumentException("An injector is required");
    }
    String field = name != null ? name.toLowerCase(Locale.ROOT) : null;
    Plugin owner = addon != null ? addon.plugin() : ownerOf(provider);
    Injector injector = new Injector(addon, owner, type, field, provider);
    if (type != null || field != null) {
      for (Injector other : injectors) {
        if (other.type() == type && Objects.equals(other.name(), field)) {
          plugin
              .getLogger()
              .warning(
                  "[Addon] "
                      + describe(other)
                      + " and "
                      + describe(injector)
                      + " both fill in "
                      + (type != null ? type.getName() : "fields named " + name)
                      + "; the last one is used");
          break;
        }
      }
    }
    // The newest is asked first
    injectors.addFirst(injector);
  }

  /**
   * Resolve a custom injection for a script field.
   *
   * @param instance The script instance
   * @param fieldType The declared field type
   * @param fieldName The declared field name
   * @return Injected object, or null if no injector matches
   */
  public Object resolveInjection(ScriptInstance instance, Class<?> fieldType, String fieldName) {
    String name = fieldName.toLowerCase(Locale.ROOT);
    List<Injector> matching = new ArrayList<>();
    injectors.stream().filter(i -> i.type() == fieldType).forEach(matching::add);
    injectors.stream()
        .filter(
            i -> i.type() != null && i.type() != fieldType && i.type().isAssignableFrom(fieldType))
        .forEach(matching::add);
    injectors.stream().filter(i -> name.equals(i.name())).forEach(matching::add);
    injectors.stream().filter(i -> i.type() == null && i.name() == null).forEach(matching::add);

    for (Injector injector : matching) {
      try {
        Object value = injector.provider().provide(instance, fieldType, fieldName);
        if (value == null) {
          continue;
        }
        if (fieldType.isInstance(value)) {
          return value;
        }
        plugin
            .getLogger()
            .warning(
                "[Addon] "
                    + describe(injector)
                    + " gave a "
                    + value.getClass().getName()
                    + " for the field '"
                    + fieldName
                    + "', which is a "
                    + fieldType.getName());
      } catch (Exception | LinkageError e) {
        plugin
            .getLogger()
            .log(
                Level.WARNING,
                "[Addon] " + describe(injector) + " failed for the field '" + fieldName + "'",
                e);
      }
    }
    return null;
  }

  /** A disabled plugin takes its addons and injectors with it. */
  @EventHandler
  public void onPluginDisable(PluginDisableEvent event) {
    if (event.getPlugin() != plugin) {
      removeAllOf(event.getPlugin());
    }
  }

  synchronized void removeAllOf(Plugin owner) {
    List<Registration> all = new ArrayList<>(enabled.values());
    all.addAll(waiting.values());
    for (Registration registration : all) {
      if (registration.plugin() == owner) {
        unregisterAddon(registration.addon());
      }
    }
    // An addon of the same plugin may have started to wait for another one just now
    waiting.values().removeIf(r -> r.plugin() == owner);
    injectors.removeIf(i -> i.plugin() == owner);
  }

  /** Shutdown and unregister all addons. */
  public synchronized void shutdown() {
    waiting.clear();
    List<Registration> all = new ArrayList<>(enabled.values());
    enabled.clear();
    // Dependents were enabled last, so they go first
    all.reversed().forEach(this::disable);
    injectors.clear();
  }

  private void enableReady() {
    boolean progress = true;
    while (progress) {
      progress = false;
      for (Map.Entry<String, Registration> entry : List.copyOf(waiting.entrySet())) {
        if (missing(entry.getValue().addon()).isEmpty()) {
          waiting.remove(entry.getKey());
          progress |= enable(entry.getKey(), entry.getValue());
        }
      }
    }
  }

  private boolean enable(String key, Registration registration) {
    JavaSkriptAddon addon = registration.addon();
    Registration outer = enabling;
    enabling = registration;
    try {
      addon.onEnable(new AddonContext(this, registration, plugin.getAPI(), plugin.getLogger()));
      enabled.put(key, registration);
      plugin
          .getLogger()
          .info("[Addon] Registered addon: " + addon.getName() + " v" + addon.getVersion());
      return true;
    } catch (Exception | LinkageError e) {
      plugin
          .getLogger()
          .log(Level.SEVERE, "[Addon] " + addon.getName() + " failed and is not enabled", e);
      cleanUp(registration);
      return false;
    } finally {
      enabling = outer;
    }
  }

  private void disable(Registration registration) {
    try {
      registration.addon().onDisable(plugin.getAPI());
    } catch (Exception | LinkageError e) {
      logCleanup(registration, e);
    }
    cleanUp(registration);
  }

  private void cleanUp(Registration registration) {
    while (!registration.cleanups().isEmpty()) {
      try {
        registration.cleanups().pop().run();
      } catch (Exception | LinkageError e) {
        logCleanup(registration, e);
      }
    }
    injectors.removeIf(i -> i.addon() == registration);
  }

  private void logCleanup(Registration registration, Throwable error) {
    plugin
        .getLogger()
        .log(
            Level.WARNING,
            "[Addon] " + registration.addon().getName() + " failed while it was disabled",
            error);
  }

  private boolean runsOnThisVersion(JavaSkriptAddon addon) {
    String minimum = addon.getMinimumVersion();
    if (minimum == null || minimum.isBlank()) {
      return true;
    }
    String version = plugin.getPluginMeta().getVersion();
    if (compareVersions(version, minimum) >= 0) {
      return true;
    }
    plugin
        .getLogger()
        .severe(
            "[Addon] "
                + addon.getName()
                + " needs JavaSkript "
                + minimum
                + " or newer; this is "
                + version);
    return false;
  }

  static int compareVersions(String a, String b) {
    String[] left = a.split("[.\\-+]");
    String[] right = b.split("[.\\-+]");
    for (int i = 0; i < 3; i++) {
      int order = Integer.compare(number(left, i), number(right, i));
      if (order != 0) {
        return order;
      }
    }
    return 0;
  }

  private static int number(String[] parts, int index) {
    try {
      return index < parts.length ? Integer.parseInt(parts[index]) : 0;
    } catch (NumberFormatException e) {
      return 0;
    }
  }

  private List<String> missing(JavaSkriptAddon addon) {
    return addon.getDependencies().stream().filter(d -> !enabled.containsKey(key(d))).toList();
  }

  private synchronized Registration currentlyEnabling() {
    return enabling;
  }

  private static boolean dependsOn(JavaSkriptAddon addon, String key) {
    return addon.getDependencies().stream().anyMatch(d -> key(d).equals(key));
  }

  private static boolean holds(
      Map<String, Registration> registrations, String key, JavaSkriptAddon addon) {
    return registrations.containsKey(key) && registrations.get(key).addon() == addon;
  }

  private static String describe(Injector injector) {
    if (injector.addon() != null) {
      return injector.addon().addon().getName();
    }
    return injector.plugin() != null ? injector.plugin().getName() : "An injector";
  }

  private static String key(String name) {
    return name.toLowerCase(Locale.ROOT);
  }

  /** The plugin whose jar an object's class comes from, or null, e.g. for a script's. */
  private static Plugin ownerOf(Object object) {
    try {
      return JavaPlugin.getProvidingPlugin(object.getClass());
    } catch (IllegalArgumentException | IllegalStateException e) {
      return null;
    }
  }
}
